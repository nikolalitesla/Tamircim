-- =============================================================================
-- Tamircim - Beşinci migration
-- Amaç:
--   1. public.mechanic_profiles: ustanın bağımsız profesyonel profili
--      (bir kullanıcı için tek profil).
--   2. RLS, sütun yetkileri, indeksler ve kimlik koruması.
--   3. respond_business_invitation RPC'sinin güncellenmesi: davet kabul
--      edildiğinde business_members üyeliğine ek olarak user_roles tablosuna
--      'mechanic' rolü de atomik olarak eklenir.
--
-- Bağımlılıklar (değiştirilmez):
--   - public.profiles, public.user_roles, public.user_role            (migration 1)
--   - public.is_admin(), public.set_updated_at()                      (migration 1)
--   - public.prevent_admin_role_self_grant()                          (migration 1/2)
--   - public.business_member_invitations, business_members,
--     public.respond_business_invitation                              (migration 4)
--
-- Tasarım notları:
--   - mechanic_profiles yalnızca PROFESYONEL (herkese açık) veri içerir:
--     bio, deneyim yılı, uzmanlıklar. Telefon/e-posta gibi kişisel veriler
--     public.profiles tablosunda kalır ve orada yalnızca sahibine açıktır.
--   - Bu nedenle profesyonel profil keşif amacıyla herkese okunabilir;
--     yazma yalnızca profil sahibine aittir.
--   - user_id birincil anahtardır: aynı kullanıcı ikinci bir profil açamaz.
-- =============================================================================

begin;

-- -----------------------------------------------------------------------------
-- 1. mechanic_profiles
-- -----------------------------------------------------------------------------
create table if not exists public.mechanic_profiles (
    user_id         uuid primary key references public.profiles (id) on delete cascade,
    bio             text,
    experience_years integer,
    specialties     text[] not null default '{}'::text[],
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),

    constraint mechanic_profiles_bio_length
        check (bio is null or char_length(bio) <= 2000),
    constraint mechanic_profiles_experience_years_check
        check (experience_years is null or (experience_years between 0 and 80)),
    constraint mechanic_profiles_specialties_size
        check (coalesce(array_length(specialties, 1), 0) <= 10)
);

comment on table public.mechanic_profiles is
    'Ustanın bağımsız profesyonel profili. Herkese açık profesyonel veriler; kişisel iletişim bilgisi içermez.';
comment on column public.mechanic_profiles.specialties is
    'Uzmanlık alanları (en fazla 10 etiket). Kategori tablosu eklendiğinde referansa dönüştürülebilir.';

-- Uzmanlık aramaları için GIN indeksi.
create index if not exists mechanic_profiles_specialties_gin
    on public.mechanic_profiles using gin (specialties);

create index if not exists mechanic_profiles_created_at_idx
    on public.mechanic_profiles (created_at desc);

drop trigger if exists mechanic_profiles_set_updated_at on public.mechanic_profiles;
create trigger mechanic_profiles_set_updated_at
    before update on public.mechanic_profiles
    for each row
    execute function public.set_updated_at();

-- -----------------------------------------------------------------------------
-- 2. Kimlik alanlarını koruyan trigger
--    user_id ve created_at istemciden değiştirilemez; insert'te user_id
--    yalnızca çağıran kullanıcı olabilir (RLS'e ek savunma).
-- -----------------------------------------------------------------------------
create or replace function public.mechanic_profiles_guard_identity()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
    if public.is_admin() or session_user = 'postgres' then
        return new;
    end if;

    if tg_op = 'INSERT' then
        if new.user_id is distinct from auth.uid() then
            raise exception 'Yalnızca kendi adınıza mekanik profili oluşturabilirsiniz.'
                using errcode = '42501';
        end if;
        return new;
    end if;

    if new.user_id is distinct from old.user_id
       or new.created_at is distinct from old.created_at
    then
        raise exception 'Mekanik profilinin sahibi ve oluşturma tarihi değiştirilemez.'
            using errcode = '42501';
    end if;

    return new;
end;
$$;

drop trigger if exists mechanic_profiles_guard_identity on public.mechanic_profiles;
create trigger mechanic_profiles_guard_identity
    before insert or update on public.mechanic_profiles
    for each row
    execute function public.mechanic_profiles_guard_identity();

-- -----------------------------------------------------------------------------
-- 3. Row Level Security
-- -----------------------------------------------------------------------------
alter table public.mechanic_profiles enable row level security;

-- Profesyonel profil herkese açıktır (keşif için). Özel veri içermez.
drop policy if exists mechanic_profiles_select_public on public.mechanic_profiles;
create policy mechanic_profiles_select_public
    on public.mechanic_profiles
    for select
    to anon, authenticated
    using (true);

-- Kullanıcı yalnızca kendi profilini oluşturabilir.
drop policy if exists mechanic_profiles_insert_own on public.mechanic_profiles;
create policy mechanic_profiles_insert_own
    on public.mechanic_profiles
    for insert
    to authenticated
    with check (user_id = (select auth.uid()));

-- Kullanıcı yalnızca kendi profilini düzenleyebilir.
drop policy if exists mechanic_profiles_update_own on public.mechanic_profiles;
create policy mechanic_profiles_update_own
    on public.mechanic_profiles
    for update
    to authenticated
    using (user_id = (select auth.uid()))
    with check (user_id = (select auth.uid()));

-- DELETE politikası yok: istemci profili silemez.

-- -----------------------------------------------------------------------------
-- 4. Yetkiler (sütun bazlı)
-- -----------------------------------------------------------------------------
revoke all on table public.mechanic_profiles from anon, authenticated;

-- Herkes profesyonel alanları okuyabilir.
grant select (user_id, bio, experience_years, specialties, created_at, updated_at)
    on table public.mechanic_profiles to anon, authenticated;

-- Sahibi kendi profilini oluşturur / günceller. user_id, created_at, updated_at
-- istemciye yazma yetkisi olarak verilmez (updated_at trigger ile yönetilir).
grant insert (user_id, bio, experience_years, specialties)
    on table public.mechanic_profiles to authenticated;

grant update (bio, experience_years, specialties)
    on table public.mechanic_profiles to authenticated;

-- Trigger fonksiyonu istemciden çağrılamaz.
revoke all on function public.mechanic_profiles_guard_identity()
    from public, anon, authenticated;

-- -----------------------------------------------------------------------------
-- 5. Davet kabulünde 'mechanic' rolü
--    Mevcut davranış, yetki kontrolleri ve advisory lock korunur.
--    Ek olarak user_roles tablosuna 'mechanic' rolü eklenir.
--    İmza aynı kaldığı için mevcut EXECUTE yetkileri korunur.
-- -----------------------------------------------------------------------------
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

    -- Davet ve kabul işlemleri aynı anahtar üzerinde sıraya alınır.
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

        -- Kullanıcıya mechanic rolü eklenir (idempotent).
        -- prevent_admin_role_self_grant() trigger'ı 'mechanic' için erken çıkar;
        -- admin rolü bu akışla atanamaz.
        insert into public.user_roles (user_id, role)
        values (v_invited_user_id, 'mechanic'::public.user_role)
        on conflict (user_id, role) do nothing;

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
    'Davet edilen kullanıcının daveti kabul/red etmesini sağlar; kabulde mechanic üyeliği ve mechanic rolü atomik oluşturulur.';

commit;
