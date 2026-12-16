-- =============================================================================
-- Tamircim - Yedinci migration
-- Amaç:
--   1. public.service_categories: hizmet kategorileri (8 varsayılan kategori)
--   2. public.business_categories: işletme <-> kategori çoktan çoğa ilişkisi
--   3. Türkçe uyumlu arama normalizasyonu ve güvenli arama RPC'si
--   4. İşletme sahibinin kendi kategorilerini atomik güncellemesi
--   5. RLS, sütun yetkileri, foreign key kuralları ve arama indeksleri
--
-- Bağımlılıklar (değiştirilmez):
--   - public.businesses, public.is_business_member(uuid)       (migration 4)
--   - public.is_business_owner(uuid), public.is_admin()        (migration 1/4)
--
-- Tasarım notları:
--   - Kategoriler yalnızca bu migration ile eklenir; istemci kategori
--     tablosuna yazamaz.
--   - İşletme-kategori yazma işlemi yalnızca işletme sahibine açıktır. RLS
--     politikaları ve atomik RPC birlikte koruma sağlar.
--   - Anonim kullanıcı yalnızca yayındaki işletmelerin kategorilerini görür.
--   - Arama, Türkçe I/İ ve ı/i farklarını ortadan kaldıran normalize edilmiş
--     metin üzerinden yapılır; büyük/küçük harf ve aksan farkı sorun olmaz.
-- =============================================================================

begin;

-- -----------------------------------------------------------------------------
-- 1. Arama normalizasyonu ve trigram indeksi
--    I/İ -> i, ı -> i, ç/ğ/ö/ş/ü aksanları ASCII karşılıklarına katlanır.
-- -----------------------------------------------------------------------------
create extension if not exists pg_trgm with schema extensions;

-- Opclass'ın bulunduğu şemayı çözebilmek için migration boyunca geçerli yol.
set local search_path = public, extensions;

create or replace function public.normalize_search_text(p_text text)
returns text
language sql
immutable
parallel safe
set search_path = ''
as $$
    select lower(
        translate(
            coalesce(p_text, ''),
            'ÇĞİÖŞÜIçğıöşü',
            'cgiosuicgiosu'
        )
    );
$$;

comment on function public.normalize_search_text(text) is
    'Türkçe I/İ ve ı/i farklarını, ayrıca yaygın Türkçe aksanları arama için normalize eder.';

revoke all on function public.normalize_search_text(text) from public;
grant execute on function public.normalize_search_text(text) to anon, authenticated;

-- -----------------------------------------------------------------------------
-- 2. service_categories
-- -----------------------------------------------------------------------------
create table if not exists public.service_categories (
    id          uuid primary key default gen_random_uuid(),
    slug        text not null unique,
    name        text not null unique,
    sort_order  integer not null default 0,
    created_at  timestamptz not null default now(),

    constraint service_categories_slug_format
        check (slug ~ '^[a-z0-9-]+$'),
    constraint service_categories_name_length
        check (char_length(btrim(name)) between 2 and 80),
    constraint service_categories_sort_order_check
        check (sort_order >= 0)
);

comment on table public.service_categories is
    'Hizmet kategorileri. Herkese açık okunur; yalnızca migration/admin tarafından yönetilir.';

insert into public.service_categories (slug, name, sort_order)
values
    ('kaporta', 'Kaporta', 10),
    ('boya', 'Boya', 20),
    ('mekanik', 'Mekanik', 30),
    ('elektrik-elektronik', 'Elektrik/Elektronik', 40),
    ('lastik', 'Lastik', 50),
    ('oto-cam', 'Oto Cam', 60),
    ('klima', 'Klima', 70),
    ('bakim', 'Bakım', 80)
on conflict (slug) do update
    set name = excluded.name,
        sort_order = excluded.sort_order;

-- -----------------------------------------------------------------------------
-- 3. business_categories
--    Bileşik birincil anahtar aynı kategoriyi aynı işletmeye iki kez eklemeyi
--    veritabanı seviyesinde engeller.
-- -----------------------------------------------------------------------------
create table if not exists public.business_categories (
    business_id uuid not null references public.businesses (id) on delete cascade,
    category_id uuid not null references public.service_categories (id) on delete restrict,
    created_at  timestamptz not null default now(),

    constraint business_categories_pkey primary key (business_id, category_id)
);

comment on table public.business_categories is
    'İşletme-kategori ilişkisi. Yazma yalnızca işletme sahibine açıktır.';

create index if not exists business_categories_category_id_idx
    on public.business_categories (category_id);

-- İşletme adı + şehir üzerinde büyük/küçük harf ve Türkçe karakterden
-- bağımsız, içerik araması yapılabilmesi için trigram indeksi.
create index if not exists businesses_search_trgm_idx
    on public.businesses
    using gin ((public.normalize_search_text(name || ' ' || city)) gin_trgm_ops);

-- -----------------------------------------------------------------------------
-- 4. Row Level Security
-- -----------------------------------------------------------------------------
alter table public.service_categories enable row level security;

drop policy if exists service_categories_select_public on public.service_categories;
create policy service_categories_select_public
    on public.service_categories
    for select
    to anon, authenticated
    using (true);

alter table public.business_categories enable row level security;

-- Yayındaki işletmelerin kategorileri herkese açıktır.
drop policy if exists business_categories_select_published on public.business_categories;
create policy business_categories_select_published
    on public.business_categories
    for select
    to anon, authenticated
    using (
        exists (
            select 1
            from public.businesses b
            where b.id = business_categories.business_id
              and b.status = 'published'
        )
    );

-- İşletme üyeleri askıya alınmış işletmelerinin kategorilerini de görebilir.
drop policy if exists business_categories_select_member on public.business_categories;
create policy business_categories_select_member
    on public.business_categories
    for select
    to authenticated
    using (
        public.is_business_member(business_id)
        or public.is_admin()
    );

-- Yalnızca işletme sahibi kendi işletmesinin kategorilerini değiştirebilir.
drop policy if exists business_categories_insert_owner on public.business_categories;
create policy business_categories_insert_owner
    on public.business_categories
    for insert
    to authenticated
    with check (public.is_business_owner(business_id));

drop policy if exists business_categories_delete_owner on public.business_categories;
create policy business_categories_delete_owner
    on public.business_categories
    for delete
    to authenticated
    using (public.is_business_owner(business_id));

-- -----------------------------------------------------------------------------
-- 5. Yetkiler (sütun bazlı)
-- -----------------------------------------------------------------------------
revoke all on table public.service_categories from anon, authenticated;
grant select (id, slug, name, sort_order, created_at)
    on table public.service_categories to anon, authenticated;

revoke all on table public.business_categories from anon, authenticated;
grant select (business_id, category_id, created_at)
    on table public.business_categories to anon, authenticated;
grant insert (business_id, category_id)
    on table public.business_categories to authenticated;
grant delete on table public.business_categories to authenticated;

-- -----------------------------------------------------------------------------
-- 6. Güvenli arama RPC'si
--    SECURITY INVOKER: RLS ve sütun yetkileri çağıran kullanıcı için geçerlidir.
--    Anonim kullanıcı yalnızca yayındaki işletmeleri ve herkese açık alanları
--    döndürür. Kategori filtresi seçilen kategorilerden en az birine sahip
--    işletmeleri getirir (OR).
-- -----------------------------------------------------------------------------
create or replace function public.search_public_businesses(
    p_query text default null,
    p_category_ids uuid[] default null
)
returns table (
    id uuid,
    name text,
    description text,
    address text,
    city text,
    district text,
    latitude double precision,
    longitude double precision,
    status text,
    created_at timestamptz,
    updated_at timestamptz,
    category_ids uuid[],
    category_names text[]
)
language sql
stable
security invoker
set search_path = ''
as $$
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
        b.updated_at,
        coalesce(c.category_ids, '{}'::uuid[]) as category_ids,
        coalesce(c.category_names, '{}'::text[]) as category_names
    from public.businesses b
    left join lateral (
        select
            array_agg(bc.category_id order by sc.sort_order, sc.name) as category_ids,
            array_agg(sc.name order by sc.sort_order, sc.name) as category_names
        from public.business_categories bc
        join public.service_categories sc on sc.id = bc.category_id
        where bc.business_id = b.id
    ) c on true
    where b.status = 'published'
      and (
          p_query is null
          or btrim(p_query) = ''
          or public.normalize_search_text(b.name || ' ' || b.city)
              like '%' || public.normalize_search_text(p_query) || '%'
      )
      and (
          coalesce(cardinality(p_category_ids), 0) = 0
          or exists (
              select 1
              from public.business_categories bc_filter
              where bc_filter.business_id = b.id
                and bc_filter.category_id = any (p_category_ids)
          )
      )
    order by b.name asc;
$$;

comment on function public.search_public_businesses(text, uuid[]) is
    'Yayındaki işletmeleri isim/şehir araması ve kategori filtresiyle döndürür.';

revoke all on function public.search_public_businesses(text, uuid[]) from public;
grant execute on function public.search_public_businesses(text, uuid[]) to anon, authenticated;

-- -----------------------------------------------------------------------------
-- 7. İşletme kategorilerini atomik değiştirme RPC'si
--    SECURITY INVOKER: RLS insert/delete politikaları ve sütun yetkileri
--    çağıran kullanıcı için uygulanır. Ek olarak sahiplik açıkça kontrol edilir.
-- -----------------------------------------------------------------------------
create or replace function public.set_business_categories(
    p_business_id uuid,
    p_category_ids uuid[] default '{}'::uuid[]
)
returns void
language plpgsql
security invoker
set search_path = ''
as $$
declare
    v_category_ids uuid[];
begin
    if auth.uid() is null then
        raise exception 'Bu işlem için giriş yapmalısınız.'
            using errcode = '42501';
    end if;

    if p_business_id is null then
        raise exception 'İşletme kimliği zorunludur.'
            using errcode = '22023';
    end if;

    if not public.is_business_owner(p_business_id) then
        raise exception 'Kategorileri yalnızca işletme sahibi değiştirebilir.'
            using errcode = '42501';
    end if;

    v_category_ids := coalesce(
        (
            select array_agg(distinct u.category_id order by u.category_id)
            from unnest(coalesce(p_category_ids, '{}'::uuid[])) as u(category_id)
            where u.category_id is not null
        ),
        '{}'::uuid[]
    );

    if cardinality(v_category_ids) > 0 then
        if (
            select count(*)
            from public.service_categories sc
            where sc.id = any (v_category_ids)
        ) <> cardinality(v_category_ids) then
            raise exception 'Geçersiz kategori seçimi.'
                using errcode = '22023';
        end if;
    end if;

    delete from public.business_categories
    where business_id = p_business_id;

    if cardinality(v_category_ids) > 0 then
        insert into public.business_categories (business_id, category_id)
        select p_business_id, u.category_id
        from unnest(v_category_ids) as u(category_id);
    end if;
end;
$$;

comment on function public.set_business_categories(uuid, uuid[]) is
    'İşletme sahibinin kendi işletmesinin kategori listesini atomik olarak değiştirir.';

revoke all on function public.set_business_categories(uuid, uuid[]) from public, anon;
grant execute on function public.set_business_categories(uuid, uuid[]) to authenticated;

-- -----------------------------------------------------------------------------
-- 8. public_businesses görünümüne kategori bilgisi ekleme
--    security_invoker korunur; kategori görünürlüğü business_categories RLS'ine
--    tabidir. Telefon/e-posta bilgisi bu görünümde yer almaz.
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
    b.updated_at,
    coalesce(c.category_ids, '{}'::uuid[]) as category_ids,
    coalesce(c.category_names, '{}'::text[]) as category_names
from public.businesses b
left join lateral (
    select
        array_agg(bc.category_id order by sc.sort_order, sc.name) as category_ids,
        array_agg(sc.name order by sc.sort_order, sc.name) as category_names
    from public.business_categories bc
    join public.service_categories sc on sc.id = bc.category_id
    where bc.business_id = b.id
) c on true
where b.status = 'published';

comment on view public.public_businesses is
    'Anonim keşif için işletme verisi; iletişim bilgileri ve iç alanlar yoktur. Kategori bilgisi içerir.';

revoke all on table public.public_businesses from anon, authenticated;
grant select on table public.public_businesses to anon, authenticated;

commit;
