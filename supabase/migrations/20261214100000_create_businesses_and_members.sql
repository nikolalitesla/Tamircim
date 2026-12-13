-- =============================================================================
-- Tamircim - Dördüncü migration
-- Amaç:
--   - Onaylanmış işletmeleri tutan public.businesses tablosu
--   - İşletme <-> kullanıcı üyeliği (owner / mechanic) tutan public.business_members
--   - Mekanik davetleri (public.business_member_invitations) ve güvenli RPC'ler
--   - Başvuru onayında businesses + owner üyeliğinin atomik oluşturulması
--   - RLS, sütun yetkileri, indeksler ve koruma trigger'ları
--
-- Bağımlılıklar (değiştirilmez):
--   - public.profiles, public.user_roles, public.user_role        (migration 1)
--   - public.is_admin(), public.set_updated_at()                  (migration 1)
--   - public.business_applications + approve RPC                  (migration 3)
--   - public.prevent_admin_role_self_grant()                      (migration 1/2)
--
-- Tasarım notları:
--   - İşletme sahipliği ikinci bir kolonda tutulmaz; tek kaynak
--     business_members.role = 'owner' satırıdır. Böylece çelişkili veri oluşamaz.
--   - businesses kaydı istemci tarafından OLUŞTURULAMAZ/SİLİNEMEZ; yalnızca
--     onay RPC'si (SECURITY DEFINER) oluşturur. Yayın durumunu yalnızca admin
--     değiştirebilir.
--   - Anonim kullanıcı işletmenin iletişim bilgilerini (phone/email) göremez;
--     giriş yapmış kullanıcı görebilir. Bu, satır değil SÜTUN yetkisiyle sağlanır.
-- =============================================================================

begin;

-- -----------------------------------------------------------------------------
-- 1. businesses
-- -----------------------------------------------------------------------------
create table if not exists public.businesses (
    id              uuid primary key default gen_random_uuid(),
    application_id  uuid unique references public.business_applications (id) on delete set null,
    name            text not null,
    description     text,
    phone           text,
    email           text,
    address         text not null,
    city            text not null,
    district        text,
    latitude        double precision,
    longitude       double precision,
    status          text not null default 'published',
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),

    constraint businesses_status_check
        check (status in ('published', 'suspended')),
    constraint businesses_name_length
        check (char_length(btrim(name)) between 2 and 160),
    constraint businesses_description_length
        check (description is null or char_length(description) <= 4000),
    constraint businesses_phone_length
        check (phone is null or char_length(phone) between 7 and 32),
    constraint businesses_email_length
        check (
            email is null
            or (char_length(email) between 5 and 254 and position('@' in email) > 1)
        ),
    constraint businesses_address_length
        check (char_length(btrim(address)) between 5 and 300),
    constraint businesses_city_length
        check (char_length(btrim(city)) between 2 and 80),
    constraint businesses_district_length
        check (district is null or char_length(btrim(district)) between 2 and 80),
    constraint businesses_latitude_check
        check (latitude is null or latitude between -90 and 90),
    constraint businesses_longitude_check
        check (longitude is null or longitude between -180 and 180)
);

comment on table public.businesses is
    'Onaylanmış işletmeler. Yalnızca onay RPC''si oluşturur; istemci silemez.';
comment on column public.businesses.application_id is
    'İşletmeyi oluşturan onaylı başvuru (izlenebilirlik).';
comment on column public.businesses.status is
    'published: keşifte görünür. suspended: admin tarafından askıya alınmış.';

create index if not exists businesses_city_status_idx
    on public.businesses (city, status);

create index if not exists businesses_status_created_idx
    on public.businesses (status, created_at desc);

create index if not exists businesses_name_lower_idx
    on public.businesses (lower(name));

drop trigger if exists businesses_set_updated_at on public.businesses;
create trigger businesses_set_updated_at
    before update on public.businesses
    for each row
    execute function public.set_updated_at();

-- -----------------------------------------------------------------------------
-- 2. business_members ve davetler
--    Bir kullanıcı birden fazla işletmeye üye olabilir; aynı işletmede tek üyelik.
-- -----------------------------------------------------------------------------
create table if not exists public.business_members (
    id          uuid primary key default gen_random_uuid(),
    business_id uuid not null references public.businesses (id) on delete cascade,
    user_id     uuid not null references public.profiles (id) on delete cascade,
    role        text not null,
    created_at  timestamptz not null default now(),

    constraint business_members_role_check
        check (role in ('owner', 'mechanic')),
    constraint business_members_business_user_unique
        unique (business_id, user_id)
);

comment on table public.business_members is
    'İşletme üyelikleri. owner satırı yalnızca onay RPC''si ile oluşturulur.';
comment on column public.business_members.role is
    'owner: işletme yönetimi. mechanic: yalnızca yetkilendirilen işlemler.';

create index if not exists business_members_user_id_idx
    on public.business_members (user_id);

create index if not exists business_members_business_role_idx
    on public.business_members (business_id, role);

-- Bir işletmenin yalnızca tek sahibi olabilir.
create unique index if not exists business_members_one_owner_per_business
    on public.business_members (business_id)
    where role = 'owner';

-- -----------------------------------------------------------------------------
-- 2.1 business_member_invitations
--     Mekanik davetleri. Durum yalnızca aşağıdaki güvenli RPC'lerle değişir;
--     istemcinin doğrudan INSERT/UPDATE/DELETE yetkisi yoktur.
-- -----------------------------------------------------------------------------
create table if not exists public.business_member_invitations (
    id              uuid primary key default gen_random_uuid(),
    business_id     uuid not null references public.businesses (id) on delete cascade,
    invited_user_id uuid not null references public.profiles (id) on delete cascade,
    invited_by      uuid not null references public.profiles (id) on delete cascade,
    status          text not null default 'pending',
    created_at      timestamptz not null default now(),
    responded_at    timestamptz,

    constraint business_member_invitations_status_check
        check (status in ('pending', 'accepted', 'rejected', 'cancelled')),
    constraint business_member_invitations_not_self
        check (invited_user_id <> invited_by),
    constraint business_member_invitations_response_consistency
        check (
            (status = 'pending' and responded_at is null)
            or (status in ('accepted', 'rejected', 'cancelled') and responded_at is not null)
        )
);

comment on table public.business_member_invitations is
    'Mekanik davetleri. Durum yalnızca güvenli RPC işlemleriyle değiştirilir.';

-- Aynı işletmeden aynı kullanıcıya aynı anda yalnızca bir bekleyen davet.
create unique index if not exists business_member_invitations_one_pending
    on public.business_member_invitations (business_id, invited_user_id)
    where status = 'pending';

create index if not exists business_member_invitations_invited_user_idx
    on public.business_member_invitations (invited_user_id, status);

create index if not exists business_member_invitations_business_idx
    on public.business_member_invitations (business_id, status);

-- -----------------------------------------------------------------------------
-- 3. Yetki yardımcı fonksiyonları
--    SECURITY DEFINER: RLS'i atlar, sabit boş search_path, şema nitelikli.
--    Parametre yalnızca işletme kimliğidir; kullanıcı kimliği her zaman
--    auth.uid() olduğu için başka kullanıcı adına kontrol yapılamaz.
-- -----------------------------------------------------------------------------
create or replace function public.is_business_member(p_business_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
    select exists (
        select 1
        from public.business_members bm
        where bm.business_id = p_business_id
          and bm.user_id = auth.uid()
    );
$$;

comment on function public.is_business_member(uuid) is
    'Çağıran kullanıcının verilen işletmenin üyesi olup olmadığını döndürür.';

create or replace function public.is_business_owner(p_business_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
    select exists (
        select 1
        from public.business_members bm
        where bm.business_id = p_business_id
          and bm.user_id = auth.uid()
          and bm.role = 'owner'
    );
$$;

comment on function public.is_business_owner(uuid) is
    'Çağıran kullanıcının verilen işletmenin sahibi (owner) olup olmadığını döndürür.';

-- -----------------------------------------------------------------------------
-- 4. Koruma trigger'ları
-- -----------------------------------------------------------------------------
-- businesses: yayın durumu, başvuru bağlantısı ve oluşturma tarihi istemciden
-- değiştirilemez (sütun yetkisi + trigger ile çift katman).
create or replace function public.businesses_guard_admin_fields()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
    if public.is_admin() or session_user = 'postgres' then
        return new;
    end if;

    if new.status is distinct from old.status
       or new.application_id is distinct from old.application_id
       or new.created_at is distinct from old.created_at
    then
        raise exception 'İşletmenin durumunu ve başvuru bağlantısını yalnızca yönetici değiştirebilir.'
            using errcode = '42501';
    end if;

    return new;
end;
$$;

drop trigger if exists businesses_guard_admin_fields on public.businesses;
create trigger businesses_guard_admin_fields
    before update on public.businesses
    for each row
    execute function public.businesses_guard_admin_fields();

-- business_members: owner üyeliği istemci tarafından eklenemez, değiştirilemez
-- veya silinemez. Böylece işletme sahipsiz kalamaz, sahiplik devri yapılamaz.
create or replace function public.business_members_guard_owner()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
    -- Yönetici veya güvenilir doğrudan veritabanı oturumu.
    if public.is_admin() or session_user = 'postgres' then
        if tg_op = 'DELETE' then
            return old;
        end if;
        return new;
    end if;

    if tg_op = 'INSERT' then
        if new.role = 'owner' then
            raise exception 'İşletme sahipliği yalnızca başvuru onayı ile oluşturulur.'
                using errcode = '42501';
        end if;
        return new;
    end if;

    if tg_op = 'UPDATE' then
        if old.role = 'owner' or new.role = 'owner' then
            raise exception 'İşletme sahipliği değiştirilemez.'
                using errcode = '42501';
        end if;
        return new;
    end if;

    -- DELETE
    if old.role = 'owner' then
        raise exception 'İşletme sahibi üyelikten çıkarılamaz.'
            using errcode = '42501';
    end if;

    return old;
end;
$$;

drop trigger if exists business_members_guard_owner on public.business_members;
create trigger business_members_guard_owner
    before insert or update or delete on public.business_members
    for each row
    execute function public.business_members_guard_owner();

-- -----------------------------------------------------------------------------
-- 5. Row Level Security - businesses
-- -----------------------------------------------------------------------------
alter table public.businesses enable row level security;

-- Herkes (anonim dahil) yalnızca yayındaki işletmeleri görür.
drop policy if exists businesses_select_published on public.businesses;
create policy businesses_select_published
    on public.businesses
    for select
    to anon, authenticated
    using (status = 'published');

-- Üyeler kendi işletmelerini (askıya alınmış olsa bile), admin tümünü görür.
drop policy if exists businesses_select_member on public.businesses;
create policy businesses_select_member
    on public.businesses
    for select
    to authenticated
    using (public.is_business_member(id) or public.is_admin());

-- Yalnızca işletme sahibi günceller; sütun yetkisi + trigger ile durum korunur.
drop policy if exists businesses_update_owner on public.businesses;
create policy businesses_update_owner
    on public.businesses
    for update
    to authenticated
    using (public.is_business_owner(id))
    with check (public.is_business_owner(id));

-- INSERT / DELETE politikası yok: işletme yalnızca onay RPC'si ile oluşur.

-- -----------------------------------------------------------------------------
-- 6. Row Level Security - business_members
-- -----------------------------------------------------------------------------
alter table public.business_members enable row level security;

-- Kullanıcı kendi üyeliğini; üyeler kendi işletmelerinin ekibini görür.
drop policy if exists business_members_select on public.business_members;
create policy business_members_select
    on public.business_members
    for select
    to authenticated
    using (
        user_id = (select auth.uid())
        or public.is_business_member(business_id)
        or public.is_admin()
    );

-- Doğrudan mechanic ekleme kaldırıldı: üyelik yalnızca davet kabul RPC'si
-- (public.respond_business_invitation) ile oluşturulur.
drop policy if exists business_members_insert_owner on public.business_members;

-- Mechanic kendi üyeliğinden ayrılabilir; işletme sahibi mechanic'i çıkarabilir.
-- owner üyeliği silinemez (politika + trigger).
drop policy if exists business_members_delete on public.business_members;
create policy business_members_delete
    on public.business_members
    for delete
    to authenticated
    using (
        role = 'mechanic'
        and (
            user_id = (select auth.uid())
            or public.is_business_owner(business_id)
        )
    );

-- UPDATE politikası ve yetkisi yok: üyelik rolü istemciden değiştirilemez.

-- -----------------------------------------------------------------------------
-- 6.1 Row Level Security - business_member_invitations
--     Davet edilen kullanıcı kendi davetlerini, işletme sahibi kendi
--     işletmesinin davetlerini, admin tümünü görür.
--     INSERT/UPDATE/DELETE politikası yok: yalnızca RPC'ler değiştirebilir.
-- -----------------------------------------------------------------------------
alter table public.business_member_invitations enable row level security;

drop policy if exists business_member_invitations_select on public.business_member_invitations;
create policy business_member_invitations_select
    on public.business_member_invitations
    for select
    to authenticated
    using (
        invited_user_id = (select auth.uid())
        or public.is_business_owner(business_id)
        or public.is_admin()
    );

-- -----------------------------------------------------------------------------
-- 7. Yetkiler (sütun bazlı)
-- -----------------------------------------------------------------------------
revoke all on table public.businesses from anon, authenticated;
revoke all on table public.business_members from anon, authenticated;

-- Anonim: iletişim bilgisi (phone/email) ve iç alanlar hariç keşif verisi.
grant select (
    id, name, description, address, city, district,
    latitude, longitude, status, created_at, updated_at
) on table public.businesses to anon;

-- Giriş yapmış kullanıcı: iletişim bilgileri dahil.
grant select (
    id, name, description, phone, email, address, city, district,
    latitude, longitude, status, created_at, updated_at
) on table public.businesses to authenticated;

-- İşletme sahibinin yönetebileceği alanlar. status / application_id / tarihler hariç.
grant update (
    name, description, phone, email, address, city, district, latitude, longitude
) on table public.businesses to authenticated;

-- Üyelikler: okuma + ayrılma/çıkarma. INSERT yetkisi YOKTUR; yeni üyelik
-- yalnızca davet kabul RPC'si (SECURITY DEFINER) tarafından oluşturulur.
grant select (id, business_id, user_id, role, created_at)
    on table public.business_members to authenticated;
grant delete on table public.business_members to authenticated;

-- Davetler: yalnızca okuma. Tüm yazma işlemleri RPC üzerinden yapılır.
revoke all on table public.business_member_invitations from anon, authenticated;
grant select (id, business_id, invited_user_id, invited_by, status, created_at, responded_at)
    on table public.business_member_invitations to authenticated;

-- -----------------------------------------------------------------------------
-- 8. Anonim keşif için güvenli görünüm ("select *" ile kullanılabilir)
--    security_invoker = true -> alt tablonun RLS'i uygulanır.
--    phone / email / application_id bu görünümde YOKTUR.
-- -----------------------------------------------------------------------------
create or replace view public.public_businesses
with (security_invoker = true)
as
select
    b.id,
    b.name,
    b.description,
    b.address,
    b.city,
    b.district,
    b.latitude,
    b.longitude,
    b.status,
    b.created_at,
    b.updated_at
from public.businesses b;

comment on view public.public_businesses is
    'Anonim keşif için işletme verisi; iletişim bilgileri ve iç alanlar yoktur.';

revoke all on table public.public_businesses from anon, authenticated;
grant select on table public.public_businesses to anon, authenticated;

-- -----------------------------------------------------------------------------
-- 9. Başvuru onayı: businesses + owner üyeliği + business_owner rolü atomik
--    Aynı imza korunur (RETURNS void) -> mevcut GRANT'lar geçerli kalır.
--    Admin kontrolü, satır kilidi ve durum kontrolü aynen korunur.
-- -----------------------------------------------------------------------------
create or replace function public.approve_business_application(p_application_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_app              public.business_applications%rowtype;
    v_business_id      uuid;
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

    if v_app.status <> 'pending' then
        raise exception 'Yalnızca bekleyen başvurular onaylanabilir.' using errcode = '22000';
    end if;

    update public.business_applications
       set status      = 'approved',
           reviewed_by = auth.uid(),
           reviewed_at = now()
     where id = p_application_id;

    -- İşletme kaydı (tekrar onay denemelerine karşı idempotent).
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

-- -----------------------------------------------------------------------------
-- 10. Davet RPC'leri (mekanik davet akışı)
--     - Davet gönderme: yalnızca işletme sahibi
--     - Yanıtlama: yalnızca davet edilen kullanıcı
--     - İptal: işletme sahibi
--     Durum değişiklikleri yalnızca bu fonksiyonlarla yapılır.
--     Eşzamanlılık: aynı (işletme, kullanıcı) çifti için advisory lock ile
--     davet/kabul yarışı serileştirilir.
-- -----------------------------------------------------------------------------

-- Davet gönderme
create or replace function public.invite_business_mechanic(
    p_business_id uuid,
    p_invited_user_id uuid
)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_invitation_id uuid;
begin
    if p_business_id is null or p_invited_user_id is null then
        raise exception 'İşletme ve kullanıcı kimliği zorunludur.' using errcode = '22023';
    end if;

    -- Çağıran kimliği auth.uid() üzerinden doğrulanır.
    if not public.is_business_owner(p_business_id) then
        raise exception 'Bu işlem yalnızca işletme sahibi tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    -- Davet ve kabul işlemleri aynı anahtar üzerinde sıraya alınır.
    perform pg_advisory_xact_lock(
        hashtextextended(p_business_id::text || ':' || p_invited_user_id::text, 0::bigint)
    );

    -- Kayıtlı ve silinmemiş kullanıcı olmalı.
    if not exists (
        select 1
        from public.profiles p
        where p.id = p_invited_user_id
          and p.is_deleted = false
    ) then
        raise exception 'Davet edilecek kullanıcı bulunamadı.' using errcode = 'P0002';
    end if;

    -- Halihazırda üye olan kullanıcıya davet gönderilemez.
    if exists (
        select 1
        from public.business_members bm
        where bm.business_id = p_business_id
          and bm.user_id = p_invited_user_id
    ) then
        raise exception 'Bu kullanıcı zaten işletme üyesi.' using errcode = '22000';
    end if;

    -- Bekleyen davet varsa ikinci kayıt oluşturulmaz.
    insert into public.business_member_invitations (
        business_id, invited_user_id, invited_by
    )
    values (p_business_id, p_invited_user_id, auth.uid())
    on conflict (business_id, invited_user_id) where status = 'pending' do nothing
    returning id into v_invitation_id;

    if v_invitation_id is null then
        raise exception 'Bu kullanıcıya bekleyen bir davet zaten var.' using errcode = '22000';
    end if;

    return v_invitation_id;
end;
$$;

comment on function public.invite_business_mechanic(uuid, uuid) is
    'İşletme sahibinin kayıtlı bir kullanıcıya mekanik daveti göndermesini sağlar.';

-- Daveti kabul / red
create or replace function public.respond_business_invitation(
    p_invitation_id uuid,
    p_accept boolean
)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_business_id     uuid;
    v_invited_user_id uuid;
    v_status          text;
begin
    if p_accept is null then
        raise exception 'Kabul/red bilgisi zorunludur.' using errcode = '22023';
    end if;

    select bi.business_id, bi.invited_user_id
      into v_business_id, v_invited_user_id
      from public.business_member_invitations bi
     where bi.id = p_invitation_id;

    if not found then
        raise exception 'Davet bulunamadı.' using errcode = 'P0002';
    end if;

    -- Yalnızca davet edilen kullanıcı yanıtlayabilir.
    if v_invited_user_id is distinct from auth.uid() then
        raise exception 'Yalnızca davet edilen kullanıcı bu daveti yanıtlayabilir.'
            using errcode = '42501';
    end if;

    perform pg_advisory_xact_lock(
        hashtextextended(v_business_id::text || ':' || v_invited_user_id::text, 0::bigint)
    );

    -- Kilit sonrası güncel durum okunur (çift yanıt / yarış engeli).
    select bi.status
      into v_status
      from public.business_member_invitations bi
     where bi.id = p_invitation_id
       for update;

    if not found then
        raise exception 'Davet bulunamadı.' using errcode = 'P0002';
    end if;

    if v_status is distinct from 'pending' then
        raise exception 'Yalnızca bekleyen davetler yanıtlanabilir.' using errcode = '22000';
    end if;

    update public.business_member_invitations
       set status = case when p_accept then 'accepted' else 'rejected' end,
           responded_at = now()
     where id = p_invitation_id;

    if p_accept then
        -- Üyelik yalnızca burada oluşturulur (istemcinin INSERT yetkisi yok).
        insert into public.business_members (business_id, user_id, role)
        values (v_business_id, v_invited_user_id, 'mechanic')
        on conflict (business_id, user_id) do nothing;

        -- Eşzamanlı oluşmuş diğer bekleyen davetler kapatılır.
        update public.business_member_invitations
           set status = 'cancelled',
               responded_at = now()
         where business_id = v_business_id
           and invited_user_id = v_invited_user_id
           and status = 'pending'
           and id <> p_invitation_id;
    end if;
end;
$$;

comment on function public.respond_business_invitation(uuid, boolean) is
    'Davet edilen kullanıcının daveti kabul/red etmesini sağlar; kabulde mechanic üyeliği oluşturur.';

-- Daveti iptal etme (işletme sahibi)
create or replace function public.cancel_business_invitation(p_invitation_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_business_id uuid;
    v_status      text;
begin
    select bi.business_id
      into v_business_id
      from public.business_member_invitations bi
     where bi.id = p_invitation_id;

    if not found then
        raise exception 'Davet bulunamadı.' using errcode = 'P0002';
    end if;

    -- Başka işletmenin davetleri yönetilemez; sahiplik auth.uid() ile doğrulanır.
    if not public.is_business_owner(v_business_id) then
        raise exception 'Bu işlem yalnızca işletme sahibi tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    select bi.status
      into v_status
      from public.business_member_invitations bi
     where bi.id = p_invitation_id
       for update;

    if not found then
        raise exception 'Davet bulunamadı.' using errcode = 'P0002';
    end if;

    if v_status is distinct from 'pending' then
        raise exception 'Yalnızca bekleyen davetler iptal edilebilir.' using errcode = '22000';
    end if;

    update public.business_member_invitations
       set status = 'cancelled',
           responded_at = now()
     where id = p_invitation_id;
end;
$$;

comment on function public.cancel_business_invitation(uuid) is
    'İşletme sahibinin bekleyen mekanik davetini iptal etmesini sağlar.';

-- -----------------------------------------------------------------------------
-- 11. Admin RPC: işletme durumunu değiştirme
--     Gerekçe: status sütunu istemciye UPDATE yetkisi olarak verilmediği ve
--     koruma trigger'ı yalnızca admin'e izin verdiği için, durum değişikliği
--     güvenli bir sunucu işlemi olarak bu RPC üzerinden yapılır.
--     Yalnızca published / suspended kabul edilir.
-- -----------------------------------------------------------------------------
create or replace function public.admin_set_business_status(
    p_business_id uuid,
    p_status text
)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
    if not public.is_admin() then
        raise exception 'Bu işlem yalnızca yöneticiler tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    if p_status is null or p_status not in ('published', 'suspended') then
        raise exception 'Geçersiz işletme durumu; yalnızca published veya suspended kabul edilir.'
            using errcode = '22023';
    end if;

    update public.businesses
       set status = p_status
     where id = p_business_id;

    if not found then
        raise exception 'İşletme bulunamadı.' using errcode = 'P0002';
    end if;
end;
$$;

comment on function public.admin_set_business_status(uuid, text) is
    'Admin tarafından işletme durumunu published/suspended olarak değiştirir.';

-- -----------------------------------------------------------------------------
-- 12. Fonksiyon yetkileri
-- -----------------------------------------------------------------------------
revoke all on function public.is_business_member(uuid) from public, anon;
grant execute on function public.is_business_member(uuid) to authenticated;

revoke all on function public.is_business_owner(uuid) from public, anon;
grant execute on function public.is_business_owner(uuid) to authenticated;

-- Trigger fonksiyonları istemciden çağrılamaz.
revoke all on function public.businesses_guard_admin_fields()
    from public, anon, authenticated;
revoke all on function public.business_members_guard_owner()
    from public, anon, authenticated;

revoke all on function public.admin_set_business_status(uuid, text) from public, anon;
grant execute on function public.admin_set_business_status(uuid, text) to authenticated;

-- Davet RPC'leri
revoke all on function public.invite_business_mechanic(uuid, uuid) from public, anon;
grant execute on function public.invite_business_mechanic(uuid, uuid) to authenticated;

revoke all on function public.respond_business_invitation(uuid, boolean) from public, anon;
grant execute on function public.respond_business_invitation(uuid, boolean) to authenticated;

revoke all on function public.cancel_business_invitation(uuid) from public, anon;
grant execute on function public.cancel_business_invitation(uuid) to authenticated;

commit;
