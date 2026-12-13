-- =============================================================================
-- Tamircim - İlk migration
-- Kapsam: profiles, user_roles, yeni kullanıcı trigger'ı, RLS ve yetkiler
-- Bu dosya yalnızca profil ve rol altyapısını kurar; başka tablo oluşturmaz.
-- =============================================================================

begin;

-- -----------------------------------------------------------------------------
-- 1. Rol tipi
-- -----------------------------------------------------------------------------
do $$
begin
    if not exists (
        select 1
        from pg_type t
        join pg_namespace n on n.oid = t.typnamespace
        where t.typname = 'user_role'
          and n.nspname = 'public'
    ) then
        create type public.user_role as enum (
            'vehicle_owner',
            'business_owner',
            'mechanic',
            'admin'
        );
    end if;
end;
$$;

-- -----------------------------------------------------------------------------
-- 2. profiles
--    auth.users ile 1-1 ilişkili, kullanıcıya ait temel bilgiler.
--    Rol bilgisi bilinçli olarak burada tutulmaz (yetki ayrımı için user_roles).
-- -----------------------------------------------------------------------------
create table if not exists public.profiles (
    id          uuid primary key references auth.users (id) on delete cascade,
    full_name   text,
    phone       text,
    avatar_url  text,
    is_deleted  boolean not null default false,
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now(),

    constraint profiles_full_name_length check (
        full_name is null or char_length(full_name) between 1 and 120
    ),
    constraint profiles_phone_length check (
        phone is null or char_length(phone) between 7 and 32
    ),
    constraint profiles_avatar_url_length check (
        avatar_url is null or char_length(avatar_url) <= 2048
    )
);

comment on table public.profiles is
    'Kullanıcı profili. Rol bilgisi içermez, auth.users ile birebir ilişkilidir.';
comment on column public.profiles.is_deleted is
    'Hesap silme talebi sonrası anonimleştirilmiş kayıt işareti. Yalnızca sunucu tarafı değiştirebilir.';

-- updated_at alanını sunucu tarafında güncelle
create or replace function public.set_updated_at()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
    new.updated_at := now();
    return new;
end;
$$;

drop trigger if exists profiles_set_updated_at on public.profiles;
create trigger profiles_set_updated_at
    before update on public.profiles
    for each row
    execute function public.set_updated_at();

-- -----------------------------------------------------------------------------
-- 3. user_roles
--    Bir kullanıcı birden fazla role sahip olabilir; aynı rol iki kez atanamaz.
-- -----------------------------------------------------------------------------
create table if not exists public.user_roles (
    id          bigint generated always as identity primary key,
    user_id     uuid not null references public.profiles (id) on delete cascade,
    role        public.user_role not null,
    created_at  timestamptz not null default now(),

    constraint user_roles_user_role_unique unique (user_id, role)
);

create index if not exists user_roles_user_id_idx on public.user_roles (user_id);

comment on table public.user_roles is
    'Kullanıcı rolleri. Yalnızca güvenli sunucu işlemleri (service_role / SQL) ile yönetilir.';

-- -----------------------------------------------------------------------------
-- 4. Admin kontrolü için yardımcı fonksiyon
--    Parametresizdir: yalnızca çağıran kullanıcının (auth.uid()) admin olup
--    olmadığını kontrol eder. Başka kullanıcıların UUID'si ile sorgulanamaz.
--    SECURITY DEFINER: RLS'i atlayarak rol tablosunu okur, böylece sonsuz
--    döngü (recursive policy) oluşmaz. search_path sabittir.
-- -----------------------------------------------------------------------------
create or replace function public.is_admin()
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
    select exists (
        select 1
        from public.user_roles ur
        where ur.user_id = auth.uid()
          and ur.role = 'admin'::public.user_role
    );
$$;

comment on function public.is_admin() is
    'Çağıran kullanıcının (auth.uid()) admin rolü olup olmadığını döndürür. RLS politikalarında kullanılır.';

-- -----------------------------------------------------------------------------
-- 5. Yeni kullanıcı kaydında otomatik profil oluşturma
--    Sadece Auth tarafından tetiklenir; istemci bu fonksiyonu çağıramaz.
--    Rol ataması YAPILMAZ (en az yetki ilkesi).
-- -----------------------------------------------------------------------------
create or replace function public.handle_new_user()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
    insert into public.profiles (id, full_name, phone, avatar_url)
    values (
        new.id,
        nullif(left(trim(coalesce(new.raw_user_meta_data ->> 'full_name', '')), 120), ''),
        nullif(left(trim(coalesce(new.phone, new.raw_user_meta_data ->> 'phone', '')), 32), ''),
        nullif(left(trim(coalesce(new.raw_user_meta_data ->> 'avatar_url', '')), 2048), '')
    )
    on conflict (id) do nothing;

    return new;
end;
$$;

comment on function public.handle_new_user() is
    'auth.users insert sonrası profiles kaydı oluşturur. Rol atamaz.';

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
    after insert on auth.users
    for each row
    execute function public.handle_new_user();

-- -----------------------------------------------------------------------------
-- 6. Admin rolünün istemciden atanmasını engelleyen koruma tetikleyicisi
--
--    İzin verilen tek durumlar:
--      a) JWT rolü "service_role"  -> güvenilir sunucu (server-side) işlemi
--      b) JWT rolü boş + session_user = 'postgres'
--         -> doğrudan veritabanı yönetim oturumu (Dashboard SQL Editor,
--            yönetici bağlantısı). Supabase SQL Editor sorguları "postgres"
--            rolü üzerinden çalışır; bu değer varsayım değil, doğrulanmıştır.
--
--    Reddedilen durumlar:
--      - JWT rolü "anon" veya "authenticated" (istemci istekleri)
--      - JWT rolü boş ama session_user "postgres" değil (ör. authenticator)
--      - Tanınmayan başka her JWT rolü
--
--    Not: "supabase_admin" gibi ek roller bilinçli olarak izin listesine
--    eklenmemiştir; gereksiz geniş yetki verilmez.
-- -----------------------------------------------------------------------------
create or replace function public.prevent_admin_role_self_grant()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_jwt_role text;
begin
    -- Yalnızca admin rolünün eklenmesi/değiştirilmesi korunur.
    if new.role is distinct from 'admin'::public.user_role then
        return new;
    end if;

    -- Mevcut bir admin kaydında rol değişmiyorsa (ör. başka kolon güncellemesi)
    -- bu koruma devreye girmez.
    if tg_op = 'UPDATE' then
        if old.role is not distinct from new.role then
            return new;
        end if;
    end if;

    -- JWT rolü: PostgREST sürümüne göre tekil GUC ya da JSON claims içinde gelir.
    -- Okuma biçimi Supabase'in kendi auth.role() fonksiyonuyla aynıdır; bu
    -- GUC'lar yalnızca doğrulanmış JWT'den PostgREST tarafından yazılır.
    --
    -- JSON claims boş veya NULL ise rol NULL kalır. Yalnızca geçersiz JSON
    -- metninden kaynaklanan "invalid_text_representation" hatası güvenli
    -- biçimde NULL kabul edilir; diğer PostgreSQL hataları gizlenmeden iletilir.
    -- Sonuçta rol belirlenemezse aşağıdaki session_user kontrolü uygulanır.
    v_jwt_role := nullif(btrim(current_setting('request.jwt.claim.role', true)), '');
    if v_jwt_role is null then
        begin
            v_jwt_role := nullif(
                btrim(nullif(current_setting('request.jwt.claims', true), '')::jsonb ->> 'role'),
                ''
            );
        exception
            when invalid_text_representation then
                v_jwt_role := null;
        end;
    end if;

    -- 1) Güvenilir sunucu işlemi (service_role anahtarı ile).
    if v_jwt_role = 'service_role' then
        return new;
    end if;

    -- 2) İstemci oturumları admin rolü atayamaz.
    if v_jwt_role in ('anon', 'authenticated') then
        raise exception 'Admin rolü istemci oturumlarıyla atanamaz.'
            using errcode = '42501';
    end if;

    -- 3) JWT rolü boşsa yalnızca doğrudan yönetim oturumu kabul edilir.
    if v_jwt_role is null then
        if session_user = 'postgres' then
            return new;
        end if;

        raise exception 'Admin rolü yalnızca güvenli sunucu veya doğrudan veritabanı yönetim oturumlarıyla atanabilir.'
            using errcode = '42501';
    end if;

    -- 4) Tanınmayan JWT rolleri reddedilir.
    raise exception 'Admin rolü bu oturum türüyle atanamaz.'
        using errcode = '42501';
end;
$$;

drop trigger if exists user_roles_prevent_admin_self_grant on public.user_roles;
create trigger user_roles_prevent_admin_self_grant
    before insert or update on public.user_roles
    for each row
    execute function public.prevent_admin_role_self_grant();

-- -----------------------------------------------------------------------------
-- 7. Row Level Security
-- -----------------------------------------------------------------------------
alter table public.profiles enable row level security;
alter table public.user_roles enable row level security;

-- profiles: kullanıcı yalnızca kendi kaydını okur ve düzenler.
drop policy if exists profiles_select_own on public.profiles;
create policy profiles_select_own
    on public.profiles
    for select
    to authenticated
    using (id = (select auth.uid()));

drop policy if exists profiles_update_own on public.profiles;
create policy profiles_update_own
    on public.profiles
    for update
    to authenticated
    using (id = (select auth.uid()))
    with check (id = (select auth.uid()));

-- Yanlışlıkla açık kalmış eski politikaları temizle.
drop policy if exists profiles_insert_own on public.profiles;
drop policy if exists profiles_delete_own on public.profiles;

-- user_roles: kullanıcı yalnızca kendi rollerini okuyabilir.
-- INSERT / UPDATE / DELETE için hiçbir politika yok -> varsayılan olarak reddedilir.
drop policy if exists user_roles_select_own on public.user_roles;
create policy user_roles_select_own
    on public.user_roles
    for select
    to authenticated
    using (user_id = (select auth.uid()) or public.is_admin());

-- -----------------------------------------------------------------------------
-- 8. Yetkiler (en az yetki)
--    Supabase varsayılan olarak public şemasındaki tablolara geniş yetki verir;
--    bu yüzden açıkça daraltıyoruz.
-- -----------------------------------------------------------------------------
revoke all on table public.profiles from anon, authenticated;
revoke all on table public.user_roles from anon, authenticated;
revoke all on sequence public.user_roles_id_seq from anon, authenticated;

-- profiles: kendi satırını okuyabilir ve yalnızca güvenli kolonları güncelleyebilir.
-- is_deleted, created_at, updated_at istemciden değiştirilemez.
grant select on table public.profiles to authenticated;
grant update (full_name, phone, avatar_url) on table public.profiles to authenticated;

-- user_roles: yalnızca okuma. Ekleme/güncelleme/silme yalnızca service_role / SQL.
grant select on table public.user_roles to authenticated;

-- Fonksiyon yetkileri
revoke all on function public.is_admin() from public, anon;
grant execute on function public.is_admin() to authenticated;

-- trigger fonksiyonları istemci tarafından çağrılmamalıdır.
revoke all on function public.handle_new_user() from public, anon, authenticated;
revoke all on function public.prevent_admin_role_self_grant() from public, anon, authenticated;
revoke all on function public.set_updated_at() from public, anon, authenticated;

commit;
