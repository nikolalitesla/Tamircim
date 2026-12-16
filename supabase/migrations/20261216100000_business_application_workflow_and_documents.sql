-- =============================================================================
-- Tamircim - On birinci migration
-- Amaç:
--   - İşletme başvurusu durum makinesini genişletmek:
--       pending -> under_review -> additional_documents_required -> pending
--       pending/under_review -> approved / rejected
--       additional_documents_required -> rejected
--   - Aynı kullanıcının aynı anda yalnızca bir açık başvurusu olmasını
--     (pending, under_review, additional_documents_required) engellemek.
--   - Onaylanmış başvurusu olan kullanıcının yeni başvuru açmasını engellemek.
--   - Başvuru sahibinin ek belge yükleyip yeniden incelemeye göndermesini,
--     ret ve ek belge açıklamalarını görebilmesini sağlamak.
--   - Doğrulama belgeleri için private Storage bucket'ı, metadata tablosu,
--     RLS politikaları ve güvenli yönetici RPC'lerini oluşturmak.
--
-- Bağımlılıklar (değiştirilmez):
--   - public.profiles, public.user_roles, public.user_role          (migration 1)
--   - public.is_admin(), public.set_updated_at()                    (migration 1)
--   - public.business_applications + RLS + guard trigger            (migration 3)
--   - public.businesses, public.business_members                    (migration 4)
--
-- Notlar:
--   - Eski kayıtlar korunur: pending (reviewed_at boş) ve approved/rejected
--     (reviewed_at dolu) kayıtları yeni CHECK kısıtlarıyla uyumludur.
--   - admin_note / reviewed_by / reviewed_at / documents_requested_at
--     sütunları istemciye doğrudan SELECT/INSERT/UPDATE yetkisi olarak
--     verilmez. Başvuru sahibi kendisine yönelik açıklamayı yalnızca güvenli
--     view/RPC üzerinden okur; yönetici tüm alanları admin RPC'leriyle okur.
--   - Storage bucket'ı private'tır. Belge URL'leri veritabanında saklanmaz;
--     yönetici panelinde kısa süreli imzalı URL üretilir.
-- =============================================================================

begin;

-- -----------------------------------------------------------------------------
-- 1. business_applications şemasını genişlet
-- -----------------------------------------------------------------------------
alter table public.business_applications
    add column if not exists documents_requested_at timestamptz;

comment on column public.business_applications.documents_requested_at is
    'Ek belge talebinin yapıldığı zaman; yalnızca yönetici RPC''leriyle yönetilir.';

alter table public.business_applications
    drop constraint if exists business_applications_status_check;
alter table public.business_applications
    add constraint business_applications_status_check
        check (
            status in (
                'pending',
                'under_review',
                'additional_documents_required',
                'approved',
                'rejected'
            )
        );

alter table public.business_applications
    drop constraint if exists business_applications_review_consistency;
alter table public.business_applications
    add constraint business_applications_review_consistency
        check (
            (
                status in ('pending', 'under_review')
                and reviewed_at is null
                and documents_requested_at is null
            )
            or (
                status = 'additional_documents_required'
                and reviewed_at is null
                and documents_requested_at is not null
            )
            or (
                status in ('approved', 'rejected')
                and reviewed_at is not null
                and documents_requested_at is null
            )
        );

-- Aynı kullanıcının aynı anda birden fazla açık başvurusu olamaz.
-- (pending, under_review, additional_documents_required)
drop index if exists public.business_applications_one_pending_per_applicant;
create unique index if not exists business_applications_one_open_per_applicant
    on public.business_applications (applicant_id)
    where status in ('pending', 'under_review', 'additional_documents_required');

-- -----------------------------------------------------------------------------
-- 2. Başvuru durum ve admin alanlarını koruyan tetikleyici
--    - Admin (public.is_admin()) veya doğrudan yönetim oturumu (postgres) geçer.
--    - Başvuru sahibi yalnızca kendi başvurusunda ve yalnızca
--      additional_documents_required -> pending geçişini yapabilir; bu geçiş
--      için talep sonrasında aynı başvuruya kendisi tarafından yüklenmiş en az
--      bir belge bulunması zorunludur. Geçiş doğrulaması tetikleyici içinde
--      yapılır; özel oturum ayarına (GUC) güvenilmez.
--    - Diğer tüm kullanıcı kaynaklı durum/inceleme alanı değişiklikleri engellenir.
--    - INSERT'te onaylanmış başvurusu olan kullanıcı yeni başvuru açamaz.
-- -----------------------------------------------------------------------------
create or replace function public.business_applications_guard_admin_fields()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
    -- Yetkili yönetici veya güvenilir doğrudan veritabanı oturumu.
    if public.is_admin() or session_user = 'postgres' then
        return new;
    end if;

    if tg_op = 'INSERT' then
        if new.status is distinct from 'pending'
           or new.admin_note is not null
           or new.reviewed_by is not null
           or new.reviewed_at is not null
           or new.documents_requested_at is not null
        then
            raise exception 'Başvuru durumunu ve inceleme alanlarını yalnızca yönetici belirleyebilir.'
                using errcode = '42501';
        end if;

        if exists (
            select 1
            from public.business_applications ba
            where ba.applicant_id = new.applicant_id
              and ba.status = 'approved'
        ) then
            raise exception 'Onaylanmış işletme başvurusu bulunan kullanıcı yeni başvuru oluşturamaz.'
                using errcode = 'P0003';
        end if;

        return new;
    end if;

    -- UPDATE: başvuru sahibinin kendi ek belge talebini yeniden incelemeye
    -- göndermesi (additional_documents_required -> pending). Yalnızca:
    --   - başvuru sahibi kendi başvurusu olmalı,
    --   - talep zamanı (documents_requested_at) dolu olmalı,
    --   - talep sonrasında aynı başvuruya sahibi tarafından yüklenmiş belge olmalı,
    --   - inceleme/admin alanları güvenli başlangıç durumuna temizlenmeli.
    if old.status = 'additional_documents_required'
       and new.status = 'pending'
       and old.applicant_id = auth.uid()
       and new.applicant_id = old.applicant_id
       and old.documents_requested_at is not null
       and new.admin_note is null
       and new.reviewed_by is null
       and new.reviewed_at is null
       and new.documents_requested_at is null
       and new.created_at is not distinct from old.created_at
       and exists (
           select 1
           from public.business_application_documents d
           where d.application_id = old.id
             and d.uploaded_by = auth.uid()
             and d.created_at >= old.documents_requested_at
             and exists (
                 select 1
                 from storage.objects so
                 where so.bucket_id = 'business-application-documents'
                   and so.name = d.storage_path
             )
       )
    then
        return new;
    end if;

    -- Diğer UPDATE'lerde korumalı alanlar değişmemeli; içerik alanı
    -- güncellemeleri (business_name, adres vb.) aynen devam eder.
    if new.applicant_id is distinct from old.applicant_id
       or new.status is distinct from old.status
       or new.admin_note is distinct from old.admin_note
       or new.reviewed_by is distinct from old.reviewed_by
       or new.reviewed_at is distinct from old.reviewed_at
       or new.documents_requested_at is distinct from old.documents_requested_at
       or new.created_at is distinct from old.created_at
    then
        raise exception 'Başvuru durumunu ve inceleme alanlarını yalnızca yönetici değiştirebilir.'
            using errcode = '42501';
    end if;

    return new;
end;
$$;

-- -----------------------------------------------------------------------------
-- 3. RLS güncellemeleri (business_applications)
--    Kullanıcı yalnızca kendi açık başvurusunun içerik alanlarını
--    güncelleyebilir. Durum/admin alanları sütun yetkisi ve tetikleyiciyle
--    korunmaya devam eder.
-- -----------------------------------------------------------------------------
drop policy if exists business_applications_insert_own on public.business_applications;
create policy business_applications_insert_own
    on public.business_applications
    for insert
    to authenticated
    with check (
        applicant_id = (select auth.uid())
        and status = 'pending'
        and admin_note is null
        and reviewed_by is null
        and reviewed_at is null
        and documents_requested_at is null
    );

drop policy if exists business_applications_update_own_pending on public.business_applications;
drop policy if exists business_applications_update_own_editable on public.business_applications;
create policy business_applications_update_own_editable
    on public.business_applications
    for update
    to authenticated
    using (
        applicant_id = (select auth.uid())
        and status in ('pending', 'additional_documents_required')
    )
    with check (
        applicant_id = (select auth.uid())
        and status in ('pending', 'additional_documents_required')
        and reviewed_at is null
    );

-- -----------------------------------------------------------------------------
-- 4. Başvuru sahibinin açıklamayı güvenli biçimde görmesi
--    admin_note doğrudan istemciye açılmaz; yalnızca kendi başvurusu için
--    ek belge talebi veya ret durumunda güvenli fonksiyonla döner.
-- -----------------------------------------------------------------------------
create or replace function public.business_application_owner_note(p_application_id uuid)
returns text
language sql
stable
security definer
set search_path = ''
as $$
    select case
        when ba.status in ('additional_documents_required', 'rejected')
            then ba.admin_note
        else null
    end
    from public.business_applications ba
    where ba.id = p_application_id
      and ba.applicant_id = (select auth.uid());
$$;

comment on function public.business_application_owner_note(uuid) is
    'Başvuru sahibinin kendi ek belge talebi/ret açıklamasını güvenli biçimde okuması için.';

-- Mevcut güvenli görünüme açıklama kolonu eklenir (sona eklenir).
create or replace view public.my_business_applications
with (security_invoker = true)
as
select
    ba.id,
    ba.applicant_id,
    ba.business_name,
    ba.description,
    ba.phone,
    ba.email,
    ba.address,
    ba.city,
    ba.district,
    ba.status,
    ba.created_at,
    ba.updated_at,
    public.business_application_owner_note(ba.id) as review_note
from public.business_applications ba;

revoke all on table public.my_business_applications from anon, authenticated;
grant select on table public.my_business_applications to authenticated;

-- -----------------------------------------------------------------------------
-- 5. business_application_documents
--    Belge metadata'sı burada, dosyanın kendisi private Storage bucket'ındadır.
--    storage_path istemciye genel olarak döndürülmez; yönetici RPC'siyle
--    kısa süreli imzalı URL üretmek için okunur.
-- -----------------------------------------------------------------------------
create table if not exists public.business_application_documents (
    id              uuid primary key default gen_random_uuid(),
    application_id  uuid not null references public.business_applications (id) on delete cascade,
    uploaded_by     uuid not null references public.profiles (id) on delete cascade,
    storage_path    text not null unique,
    file_name       text not null,
    mime_type       text not null,
    file_size       bigint not null,
    created_at      timestamptz not null default now(),

    constraint business_application_documents_file_name_length
        check (char_length(btrim(file_name)) between 1 and 255),
    constraint business_application_documents_mime_type_check
        check (mime_type in ('application/pdf', 'image/jpeg', 'image/png')),
    constraint business_application_documents_file_size_check
        check (file_size between 1 and 10485760),
    constraint business_application_documents_storage_path_check
        check (
            char_length(storage_path) between 1 and 512
            and storage_path !~ '(^|/)\.\.(/|$)'
            and storage_path ~ '^[0-9a-fA-F-]{36}/[0-9a-fA-F-]{36}/[A-Za-z0-9._-]+$'
        )
);

comment on table public.business_application_documents is
    'İşletme başvurularına ait doğrulama belgeleri. Dosyalar private Storage bucket''ındadır.';
comment on column public.business_application_documents.storage_path is
    'Storage içindeki kullanıcı/başvuru bazlı gizli yol; herkese açık URL değildir.';

create index if not exists business_application_documents_application_idx
    on public.business_application_documents (application_id, created_at);
create index if not exists business_application_documents_uploaded_by_idx
    on public.business_application_documents (uploaded_by);

alter table public.business_application_documents enable row level security;

-- Sahip yalnızca kendi başvurularının belgelerini görür.
drop policy if exists business_application_documents_select_own
    on public.business_application_documents;
create policy business_application_documents_select_own
    on public.business_application_documents
    for select
    to authenticated
    using (
        exists (
            select 1
            from public.business_applications ba
            where ba.id = business_application_documents.application_id
              and ba.applicant_id = (select auth.uid())
        )
    );

-- Yönetici tüm başvuru belgelerini görebilir (storage_path yalnızca RPC ile).
drop policy if exists business_application_documents_select_admin
    on public.business_application_documents;
create policy business_application_documents_select_admin
    on public.business_application_documents
    for select
    to authenticated
    using (public.is_admin());

-- Sahip yalnızca kendi açık başvurusuna, kendi yoluyla belge ekleyebilir.
drop policy if exists business_application_documents_insert_own
    on public.business_application_documents;
create policy business_application_documents_insert_own
    on public.business_application_documents
    for insert
    to authenticated
    with check (
        uploaded_by = (select auth.uid())
        and exists (
            select 1
            from public.business_applications ba
            where ba.id = business_application_documents.application_id
              and ba.applicant_id = (select auth.uid())
              and ba.status in ('pending', 'additional_documents_required')
        )
        and storage_path ~ (
            '^' || (select auth.uid())::text || '/' || application_id::text || '/[A-Za-z0-9._-]+$'
        )
    );

revoke all on table public.business_application_documents from anon, authenticated;
grant select (id, application_id, uploaded_by, file_name, mime_type, file_size, created_at)
    on table public.business_application_documents to authenticated;
grant insert (application_id, uploaded_by, storage_path, file_name, mime_type, file_size)
    on table public.business_application_documents to authenticated;

-- Güvenli belge listesi görünümü (storage_path ve uploaded_by yok).
create or replace view public.my_business_application_documents
with (security_invoker = true)
as
select
    d.id,
    d.application_id,
    d.file_name,
    d.mime_type,
    d.file_size,
    d.created_at
from public.business_application_documents d;

comment on view public.my_business_application_documents is
    'Kullanıcının kendi başvuru belgelerinin güvenli metadata görünümü.';

revoke all on table public.my_business_application_documents from anon, authenticated;
grant select on table public.my_business_application_documents to authenticated;

-- -----------------------------------------------------------------------------
-- 6. Private Storage bucket'ı ve politikaları
-- -----------------------------------------------------------------------------
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
    'business-application-documents',
    'business-application-documents',
    false,
    10485760,
    array['application/pdf', 'image/jpeg', 'image/png']
)
on conflict (id) do update
set public = false,
    file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

-- Sahip kendi klasöründeki başvuruya ait dosyaları okuyabilir.
drop policy if exists business_application_documents_objects_select_owner
    on storage.objects;
create policy business_application_documents_objects_select_owner
    on storage.objects
    for select
    to authenticated
    using (
        bucket_id = 'business-application-documents'
        and array_length(storage.foldername(name), 1) = 2
        and coalesce((storage.foldername(name))[1], '') = (select auth.uid())::text
        and exists (
            select 1
            from public.business_applications ba
            where ba.id::text = (storage.foldername(name))[2]
              and ba.applicant_id = (select auth.uid())
        )
    );

-- Yönetici tüm belge nesnelerini okuyabilir (imzalı URL üretimi için).
drop policy if exists business_application_documents_objects_select_admin
    on storage.objects;
create policy business_application_documents_objects_select_admin
    on storage.objects
    for select
    to authenticated
    using (
        bucket_id = 'business-application-documents'
        and public.is_admin()
    );

-- Sahip yalnızca kendi açık başvurusu için kullanıcı/başvuru klasörüne yükleyebilir.
drop policy if exists business_application_documents_objects_insert_owner
    on storage.objects;
create policy business_application_documents_objects_insert_owner
    on storage.objects
    for insert
    to authenticated
    with check (
        bucket_id = 'business-application-documents'
        and array_length(storage.foldername(name), 1) = 2
        and coalesce((storage.foldername(name))[1], '') = (select auth.uid())::text
        and exists (
            select 1
            from public.business_applications ba
            where ba.id::text = (storage.foldername(name))[2]
              and ba.applicant_id = (select auth.uid())
              and ba.status in ('pending', 'additional_documents_required')
        )
    );

-- -----------------------------------------------------------------------------
-- 7. Admin RPC'leri
-- -----------------------------------------------------------------------------

-- 7.1 İncelemeye alma: pending -> under_review
create or replace function public.admin_start_business_application_review(p_application_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_status text;
begin
    if not public.is_admin() then
        raise exception 'Bu işlem yalnızca yöneticiler tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    select ba.status
      into v_status
      from public.business_applications ba
     where ba.id = p_application_id
       for update;

    if not found then
        raise exception 'Başvuru bulunamadı.' using errcode = 'P0002';
    end if;

    if v_status <> 'pending' then
        raise exception 'Yalnızca bekleyen başvurular incelemeye alınabilir.'
            using errcode = '22000';
    end if;

    update public.business_applications
       set status      = 'under_review',
           reviewed_by = auth.uid(),
           reviewed_at = null,
           documents_requested_at = null
     where id = p_application_id;
end;
$$;

comment on function public.admin_start_business_application_review(uuid) is
    'Admin tarafından bekleyen başvuruyu incelemeye alır (pending -> under_review).';

-- 7.2 Ek belge isteme: pending/under_review -> additional_documents_required
create or replace function public.admin_request_business_application_documents(
    p_application_id uuid,
    p_note text
)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_status text;
    v_note   text;
begin
    if not public.is_admin() then
        raise exception 'Bu işlem yalnızca yöneticiler tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    v_note := nullif(btrim(coalesce(p_note, '')), '');
    if v_note is null then
        raise exception 'Ek belge talebi için açıklama zorunludur.'
            using errcode = '22023';
    end if;
    if char_length(v_note) > 2000 then
        raise exception 'Admin notu en fazla 2000 karakter olabilir.'
            using errcode = '22001';
    end if;

    select ba.status
      into v_status
      from public.business_applications ba
     where ba.id = p_application_id
       for update;

    if not found then
        raise exception 'Başvuru bulunamadı.' using errcode = 'P0002';
    end if;

    if v_status not in ('pending', 'under_review') then
        raise exception 'Ek belge yalnızca bekleyen veya incelenen başvurular için istenebilir.'
            using errcode = '22000';
    end if;

    update public.business_applications
       set status                 = 'additional_documents_required',
           admin_note             = v_note,
           reviewed_by            = auth.uid(),
           reviewed_at            = null,
           documents_requested_at = now()
     where id = p_application_id;
end;
$$;

comment on function public.admin_request_business_application_documents(uuid, text) is
    'Admin tarafından başvuru sahibinden açıklamalı ek belge ister.';

-- 7.3 Onaylama: pending/under_review -> approved
--     business + owner üyeliği + business_owner rolü atomik oluşturulur.
create or replace function public.approve_business_application(p_application_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_app         public.business_applications%rowtype;
    v_business_id uuid;
begin
    if not public.is_admin() then
        raise exception 'Bu işlem yalnızca yöneticiler tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    select ba.*
      into v_app
      from public.business_applications ba
     where ba.id = p_application_id
       for update;

    if not found then
        raise exception 'Başvuru bulunamadı.' using errcode = 'P0002';
    end if;

    if v_app.status not in ('pending', 'under_review') then
        raise exception 'Yalnızca bekleyen veya incelenen başvurular onaylanabilir.'
            using errcode = '22000';
    end if;

    if exists (
        select 1
        from public.business_applications ba
        where ba.applicant_id = v_app.applicant_id
          and ba.id <> v_app.id
          and ba.status = 'approved'
    ) then
        raise exception 'Bu kullanıcının zaten onaylanmış bir işletme başvurusu var.'
            using errcode = 'P0003';
    end if;

    update public.business_applications
       set status      = 'approved',
           reviewed_by = auth.uid(),
           reviewed_at = now(),
           documents_requested_at = null
     where id = p_application_id;

    -- İşletme kaydı (tekrar onay denemelerine karşı idempotent).
    v_business_id := null;
    insert into public.businesses (
        application_id, name, description, phone, email,
        address, city, district, status
    )
    values (
        v_app.id, v_app.business_name, v_app.description, v_app.phone, v_app.email,
        v_app.address, v_app.city, v_app.district, 'published'
    )
    on conflict (application_id) do nothing
    returning id into v_business_id;

    if v_business_id is null then
        select b.id
          into v_business_id
          from public.businesses b
         where b.application_id = v_app.id;
    end if;

    if v_business_id is null then
        raise exception 'İşletme kaydı oluşturulamadı.' using errcode = 'P0001';
    end if;

    -- Sahiplik üyeliği (tek kaynak).
    insert into public.business_members (business_id, user_id, role)
    values (v_business_id, v_app.applicant_id, 'owner')
    on conflict (business_id, user_id) do nothing;

    -- Mevcut davranış korunur: kullanıcıya business_owner rolü.
    insert into public.user_roles (user_id, role)
    values (v_app.applicant_id, 'business_owner'::public.user_role)
    on conflict (user_id, role) do nothing;
end;
$$;

comment on function public.approve_business_application(uuid) is
    'Başvuruyu onaylar; işletme kaydı, owner üyeliği ve business_owner rolünü tek transaction içinde oluşturur.';

-- 7.4 Reddetme: pending/under_review/additional_documents_required -> rejected
create or replace function public.reject_business_application(
    p_application_id uuid,
    p_admin_note text default null
)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_status text;
    v_note   text;
begin
    if not public.is_admin() then
        raise exception 'Bu işlem yalnızca yöneticiler tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    v_note := nullif(btrim(coalesce(p_admin_note, '')), '');
    if v_note is not null and char_length(v_note) > 2000 then
        raise exception 'Admin notu en fazla 2000 karakter olabilir.' using errcode = '22001';
    end if;

    select ba.status
      into v_status
      from public.business_applications ba
     where ba.id = p_application_id
       for update;

    if not found then
        raise exception 'Başvuru bulunamadı.' using errcode = 'P0002';
    end if;

    if v_status not in ('pending', 'under_review', 'additional_documents_required') then
        raise exception 'Bu durumdaki başvuru reddedilemez.' using errcode = '22000';
    end if;

    update public.business_applications
       set status      = 'rejected',
           admin_note  = v_note,
           reviewed_by = auth.uid(),
           reviewed_at = now(),
           documents_requested_at = null
     where id = p_application_id;
end;
$$;

comment on function public.reject_business_application(uuid, text) is
    'Admin tarafından başvuruyu reddeder; opsiyonel admin notu ekler.';

-- 7.5 Admin belge listesi (storage_path dahil, yalnızca admin)
create or replace function public.admin_list_business_application_documents(p_application_id uuid)
returns table (
    id uuid,
    application_id uuid,
    file_name text,
    mime_type text,
    file_size bigint,
    storage_path text,
    uploaded_by uuid,
    created_at timestamptz
)
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
    if not public.is_admin() then
        raise exception 'Bu işlem yalnızca yöneticiler tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    if not exists (
        select 1
        from public.business_applications ba
        where ba.id = p_application_id
    ) then
        raise exception 'Başvuru bulunamadı.' using errcode = 'P0002';
    end if;

    return query
        select
            d.id,
            d.application_id,
            d.file_name,
            d.mime_type,
            d.file_size,
            d.storage_path,
            d.uploaded_by,
            d.created_at
        from public.business_application_documents d
        where d.application_id = p_application_id
        order by d.created_at asc, d.id asc;
end;
$$;

comment on function public.admin_list_business_application_documents(uuid) is
    'Admin için başvuru belgelerini gizli Storage yoluyla birlikte döndürür.';

-- -----------------------------------------------------------------------------
-- 8. Başvuru sahibi RPC'si: belge yükledikten sonra yeniden incelemeye gönder
--    Yalnızca additional_documents_required -> pending geçişine izin verir.
-- -----------------------------------------------------------------------------
create or replace function public.resubmit_business_application(p_application_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_app public.business_applications%rowtype;
begin
    if auth.uid() is null then
        raise exception 'Bu işlem için giriş yapmalısınız.' using errcode = '42501';
    end if;

    select ba.*
      into v_app
      from public.business_applications ba
     where ba.id = p_application_id
       for update;

    if not found then
        raise exception 'Başvuru bulunamadı.' using errcode = 'P0002';
    end if;

    if v_app.applicant_id <> auth.uid() then
        raise exception 'Bu başvuru size ait değil.' using errcode = '42501';
    end if;

    if v_app.status <> 'additional_documents_required' then
        raise exception 'Yalnızca ek belge istenen başvurular yeniden incelemeye gönderilebilir.'
            using errcode = '22000';
    end if;

    if v_app.documents_requested_at is null or not exists (
        select 1
        from public.business_application_documents d
        where d.application_id = v_app.id
          and d.uploaded_by = auth.uid()
          and d.created_at >= v_app.documents_requested_at
          and exists (
              select 1
              from storage.objects so
              where so.bucket_id = 'business-application-documents'
                and so.name = d.storage_path
          )
    ) then
        raise exception 'Yeniden incelemeye göndermek için en az bir yeni belge yüklemelisiniz.'
            using errcode = '22023';
    end if;

    -- Guard trigger, aşağıdaki UPDATE'i yalnızca yukarıdaki sahiplik, durum,
    -- talep zamanı ve belge koşulları sağlandığı için kabul eder.
    update public.business_applications
       set status                 = 'pending',
           admin_note             = null,
           reviewed_by            = null,
           reviewed_at            = null,
           documents_requested_at = null
     where id = p_application_id;
end;
$$;

comment on function public.resubmit_business_application(uuid) is
    'Başvuru sahibinin ek belge yükledikten sonra başvuruyu yeniden incelemeye göndermesini sağlar.';

-- -----------------------------------------------------------------------------
-- 9. Fonksiyon yetkileri
-- -----------------------------------------------------------------------------
revoke all on function public.business_application_owner_note(uuid) from public, anon;
grant execute on function public.business_application_owner_note(uuid) to authenticated;

revoke all on function public.admin_start_business_application_review(uuid) from public, anon;
grant execute on function public.admin_start_business_application_review(uuid) to authenticated;

revoke all on function public.admin_request_business_application_documents(uuid, text) from public, anon;
grant execute on function public.admin_request_business_application_documents(uuid, text) to authenticated;

revoke all on function public.approve_business_application(uuid) from public, anon;
grant execute on function public.approve_business_application(uuid) to authenticated;

revoke all on function public.reject_business_application(uuid, text) from public, anon;
grant execute on function public.reject_business_application(uuid, text) to authenticated;

revoke all on function public.admin_list_business_application_documents(uuid) from public, anon;
grant execute on function public.admin_list_business_application_documents(uuid) to authenticated;

revoke all on function public.resubmit_business_application(uuid) from public, anon;
grant execute on function public.resubmit_business_application(uuid) to authenticated;

revoke all on function public.business_applications_guard_admin_fields()
    from public, anon, authenticated;

commit;
