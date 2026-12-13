-- =============================================================================
-- Tamircim - Üçüncü migration
-- Amaç: İşletme başvurularının güvenli biçimde oluşturulması, takip edilmesi,
--       admin tarafından onaylanması / reddedilmesi.
--
-- Bağımlılıklar (değiştirilmez):
--   - public.profiles, public.user_roles, public.user_role (migration 1)
--   - public.is_admin()               -> RLS ve RPC yetki kontrolü (migration 1)
--   - public.set_updated_at()         -> updated_at trigger'ı (migration 1)
--   - public.prevent_admin_role_self_grant() -> admin rolü koruması (migration 1/2)
--
-- Notlar:
--   - status alanı, ileride yeni durumlar (under_review vb.) eklenebilsin diye
--     CHECK kısıtı ile text olarak tutulur (enum yerine).
--   - admin_note / reviewed_by / reviewed_at sütunları istemciye SELECT/INSERT/
--     UPDATE yetkisi olarak verilmez. RLS satır bazlı çalıştığı için admin notu
--     yalnızca sütun yetkisiyle gizlenebilir; admin bu alanları
--     public.admin_list_business_applications() RPC'si üzerinden okur.
-- =============================================================================

begin;

-- -----------------------------------------------------------------------------
-- 1. Tablo
-- -----------------------------------------------------------------------------
create table if not exists public.business_applications (
    id              uuid primary key default gen_random_uuid(),
    applicant_id    uuid not null references public.profiles (id) on delete cascade,
    business_name   text not null,
    description     text,
    phone           text,
    email           text,
    address         text not null,
    city            text not null,
    district        text,
    status          text not null default 'pending',
    admin_note      text,
    reviewed_by     uuid references public.profiles (id) on delete set null,
    reviewed_at     timestamptz,
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),

    constraint business_applications_status_check
        check (status in ('pending', 'approved', 'rejected')),

    -- Uzunluk / veri kalitesi kontrolleri (istemci verisine güvenilmez)
    constraint business_applications_business_name_length
        check (char_length(btrim(business_name)) between 2 and 160),
    constraint business_applications_description_length
        check (description is null or char_length(description) <= 2000),
    constraint business_applications_phone_length
        check (phone is null or char_length(phone) between 7 and 32),
    constraint business_applications_email_length
        check (
            email is null
            or (char_length(email) between 5 and 254 and position('@' in email) > 1)
        ),
    constraint business_applications_address_length
        check (char_length(btrim(address)) between 5 and 300),
    constraint business_applications_city_length
        check (char_length(btrim(city)) between 2 and 80),
    constraint business_applications_district_length
        check (district is null or char_length(btrim(district)) between 2 and 80),
    constraint business_applications_admin_note_length
        check (admin_note is null or char_length(admin_note) <= 2000),

    -- Durum / inceleme tutarlılığı:
    --   pending   -> reviewed_at boş
    --   approved / rejected -> reviewed_at dolu
    constraint business_applications_review_consistency
        check (
            (status = 'pending' and reviewed_at is null)
            or (status in ('approved', 'rejected') and reviewed_at is not null)
        )
);

comment on table public.business_applications is
    'İşletme başvuruları. Durum ve admin alanları istemciden değiştirilemez.';
comment on column public.business_applications.admin_note is
    'Yalnızca yönetici tarafından okunur; istemciye SELECT yetkisi verilmez.';

-- Aynı kullanıcının aynı anda yalnızca bir bekleyen başvurusu olabilir.
create unique index if not exists business_applications_one_pending_per_applicant
    on public.business_applications (applicant_id)
    where status = 'pending';

create index if not exists business_applications_applicant_created_idx
    on public.business_applications (applicant_id, created_at desc);

create index if not exists business_applications_status_created_idx
    on public.business_applications (status, created_at desc);

-- -----------------------------------------------------------------------------
-- 2. updated_at otomatik güncelleme (ilk migration'daki fonksiyon kullanılır)
-- -----------------------------------------------------------------------------
drop trigger if exists business_applications_set_updated_at on public.business_applications;
create trigger business_applications_set_updated_at
    before update on public.business_applications
    for each row
    execute function public.set_updated_at();

-- -----------------------------------------------------------------------------
-- 3. Admin alanları ve durum değişikliklerini koruyan tetikleyici
--    RLS satır bazlı çalışır; sütun bazlı koruma için ek savunma katmanıdır.
--    - Admin (public.is_admin()) veya doğrudan yönetim oturumu (postgres) geçer.
--    - Diğer oturumlar applicant_id, status, admin_note, reviewed_by,
--      reviewed_at ve created_at alanlarını değiştiremez.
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
        then
            raise exception 'Başvuru durumunu ve inceleme alanlarını yalnızca yönetici belirleyebilir.'
                using errcode = '42501';
        end if;

        return new;
    end if;

    -- UPDATE: korumalı alanlar değişmemeli
    if new.applicant_id is distinct from old.applicant_id
       or new.status is distinct from old.status
       or new.admin_note is distinct from old.admin_note
       or new.reviewed_by is distinct from old.reviewed_by
       or new.reviewed_at is distinct from old.reviewed_at
       or new.created_at is distinct from old.created_at
    then
        raise exception 'Başvuru durumunu ve inceleme alanlarını yalnızca yönetici değiştirebilir.'
            using errcode = '42501';
    end if;

    return new;
end;
$$;

drop trigger if exists business_applications_guard_admin_fields on public.business_applications;
create trigger business_applications_guard_admin_fields
    before insert or update on public.business_applications
    for each row
    execute function public.business_applications_guard_admin_fields();

-- -----------------------------------------------------------------------------
-- 4. Row Level Security
-- -----------------------------------------------------------------------------
alter table public.business_applications enable row level security;

-- Kullanıcı yalnızca kendi başvurularını okur.
drop policy if exists business_applications_select_own on public.business_applications;
create policy business_applications_select_own
    on public.business_applications
    for select
    to authenticated
    using (applicant_id = (select auth.uid()));

-- Admin tüm başvuruları okur (sütun yetkileri gereği admin notunu RPC ile alır).
drop policy if exists business_applications_select_admin on public.business_applications;
create policy business_applications_select_admin
    on public.business_applications
    for select
    to authenticated
    using (public.is_admin());

-- Kullanıcı yalnızca kendi adına ve varsayılan "pending" durumunda başvuru açar.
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
    );

-- Kullanıcı yalnızca kendi bekleyen başvurusunun içerik alanlarını güncelleyebilir.
-- Durum / admin alanları WITH CHECK'te zorlanır ve sütun yetkisiyle de kapalıdır.
drop policy if exists business_applications_update_own_pending on public.business_applications;
create policy business_applications_update_own_pending
    on public.business_applications
    for update
    to authenticated
    using (applicant_id = (select auth.uid()) and status = 'pending')
    with check (
        applicant_id = (select auth.uid())
        and status = 'pending'
        and admin_note is null
        and reviewed_by is null
        and reviewed_at is null
    );

-- DELETE politikası yok: istemci başvuru silemez.

-- -----------------------------------------------------------------------------
-- 5. Yetkiler (en az yetki / sütun bazlı)
--    Supabase'in varsayılan geniş yetkileri açıkça daraltılır.
--    admin_note, reviewed_by, reviewed_at istemciye hiçbir şekilde verilmez.
-- -----------------------------------------------------------------------------
revoke all on table public.business_applications from anon, authenticated;

grant select (
    id, applicant_id, business_name, description, phone, email,
    address, city, district, status, created_at, updated_at
) on table public.business_applications to authenticated;

grant insert (
    applicant_id, business_name, description, phone, email, address, city, district
) on table public.business_applications to authenticated;

grant update (
    business_name, description, phone, email, address, city, district
) on table public.business_applications to authenticated;

-- İstemcilerin "select *" ile güvenli okuma yapabilmesi için view.
-- security_invoker = true -> alt tablodaki RLS aynen uygulanır.
-- admin_note, reviewed_by, reviewed_at bu görünümde YOKTUR.
-- (PostgreSQL 15+ gerektirir; Supabase bu sürümü kullanır.)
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
    ba.updated_at
from public.business_applications ba;

comment on view public.my_business_applications is
    'Kullanıcının kendi başvurularını admin alanları olmadan okuduğu güvenli görünüm.';

revoke all on table public.my_business_applications from anon, authenticated;
grant select on table public.my_business_applications to authenticated;

-- -----------------------------------------------------------------------------
-- 6. Admin RPC: onaylama
--    - Yalnızca admin.
--    - Başvuru durumu "approved" yapılır.
--    - Başvuru sahibine business_owner rolü eklenir.
--    - Tek fonksiyon = tek transaction; hata olursa ikisi de geri alınır.
-- -----------------------------------------------------------------------------
create or replace function public.approve_business_application(p_application_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_applicant_id uuid;
    v_status       text;
begin
    if not public.is_admin() then
        raise exception 'Bu işlem yalnızca yöneticiler tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    select ba.applicant_id, ba.status
      into v_applicant_id, v_status
      from public.business_applications ba
     where ba.id = p_application_id
       for update;

    if not found then
        raise exception 'Başvuru bulunamadı.' using errcode = 'P0002';
    end if;

    if v_status <> 'pending' then
        raise exception 'Yalnızca bekleyen başvurular onaylanabilir.' using errcode = '22000';
    end if;

    update public.business_applications
       set status      = 'approved',
           reviewed_by = auth.uid(),
           reviewed_at = now()
     where id = p_application_id;

    -- ON CONFLICT: rol zaten varsa hata vermez (ikinci kez eklenmez).
    -- user_roles üzerindeki prevent_admin_role_self_grant() trigger'ı korunur;
    -- burada sabit olarak yalnızca business_owner atanır.
    insert into public.user_roles (user_id, role)
    values (v_applicant_id, 'business_owner'::public.user_role)
    on conflict (user_id, role) do nothing;
end;
$$;

comment on function public.approve_business_application(uuid) is
    'Admin tarafından başvuruyu onaylar ve başvuru sahibine business_owner rolü atar (tek transaction).';

-- -----------------------------------------------------------------------------
-- 7. Admin RPC: reddetme
--    - Yalnızca admin; admin notu opsiyonel (en fazla 2000 karakter).
-- -----------------------------------------------------------------------------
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
begin
    if not public.is_admin() then
        raise exception 'Bu işlem yalnızca yöneticiler tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    if p_admin_note is not null
       and char_length(btrim(p_admin_note)) > 2000
    then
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

    if v_status <> 'pending' then
        raise exception 'Yalnızca bekleyen başvurular reddedilebilir.' using errcode = '22000';
    end if;

    update public.business_applications
       set status      = 'rejected',
           admin_note  = nullif(btrim(p_admin_note), ''),
           reviewed_by = auth.uid(),
           reviewed_at = now()
     where id = p_application_id;
end;
$$;

comment on function public.reject_business_application(uuid, text) is
    'Admin tarafından başvuruyu reddeder; opsiyonel admin notu ekler.';

-- -----------------------------------------------------------------------------
-- 8. Admin okuma RPC
--    admin_note / reviewed_by / reviewed_at sütunları istemciye GRANT edilmediği
--    için admin bu alanları yalnızca bu fonksiyonla okuyabilir.
-- -----------------------------------------------------------------------------
create or replace function public.admin_list_business_applications()
returns setof public.business_applications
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

    return query
        select ba.*
          from public.business_applications ba
         order by ba.created_at desc;
end;
$$;

comment on function public.admin_list_business_applications() is
    'Admin için tüm işletme başvurularını admin notu dahil döndürür.';

-- -----------------------------------------------------------------------------
-- 9. Fonksiyon yetkileri
-- -----------------------------------------------------------------------------
revoke all on function public.approve_business_application(uuid) from public, anon;
grant execute on function public.approve_business_application(uuid) to authenticated;

revoke all on function public.reject_business_application(uuid, text) from public, anon;
grant execute on function public.reject_business_application(uuid, text) to authenticated;

revoke all on function public.admin_list_business_applications() from public, anon;
grant execute on function public.admin_list_business_applications() to authenticated;

-- Trigger fonksiyonu istemci tarafından çağrılamaz.
revoke all on function public.business_applications_guard_admin_fields()
    from public, anon, authenticated;

commit;
