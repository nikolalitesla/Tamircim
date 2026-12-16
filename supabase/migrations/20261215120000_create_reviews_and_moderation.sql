-- =============================================================================
-- Tamircim - Onuncu migration
-- Amaç:
--   1. public.reviews: işletme ve usta değerlendirmeleri (tek tablo, hedefler
--      birbirinden bağımsız; her satır yalnızca bir hedefe bağlıdır)
--   2. RLS, sütun bazlı yetkiler, kimlik/moderasyon koruma trigger'ı
--   3. Herkese açık değerlendirme ve puan özeti görünümleri
--   4. Yönetici moderasyon RPC'leri (listeleme, gizleme, yeniden yayımlama)
--
-- Bağımlılıklar (değiştirilmez):
--   - public.profiles, public.is_admin(), public.set_updated_at()  (migration 1)
--   - public.businesses                                           (migration 4)
--   - public.mechanic_profiles                                    (migration 5)
--
-- Tasarım notları:
--   - İşletme ve usta puanları aynı tabloda fakat farklı hedef kolonları ve
--     ayrı toplam görünümleriyle bağımsız hesaplanır.
--   - Usta hedefi business_members'a değil profiles'a bağlıdır; usta işletme
--     değiştirdiğinde geçmiş değerlendirmeleri korunur.
--   - Kullanıcı yazma işlemleri doğrudan tablo üzerinden RLS + kolon yetkisi
--     ile yapılır (gereksiz SECURITY DEFINER RPC oluşturulmaz).
--   - Yönetici moderasyonu mevcut is_admin() kontrolünü kullanan SECURITY
--     DEFINER RPC'lerle yapılır; gizli alanlar istemciye yazma yetkisi olarak
--     verilmez.
--   - Gizlenen değerlendirmeler public_reviews ve puan görünümlerine dahil
--     edilmez; yazar kendi kaydını görmeye devam eder.
--   - Yayından kaldırılmış işletmelerin değerlendirmeleri herkese açık
--     listelere ve ortalamalara dahil edilmez. Usta değerlendirmeleri mevcut
--     herkese açık mechanic_profiles kaydı varsa görünür kalır.
--   - Kullanıcı kendi işletmesine veya kendi usta profiline değerlendirme
--     bırakamaz; gizlenmiş tartışmaları düzenleyemez ancak görebilir/silebilir.
-- =============================================================================

begin;

-- -----------------------------------------------------------------------------
-- 1. reviews
-- -----------------------------------------------------------------------------
create table if not exists public.reviews (
    id                  uuid primary key default gen_random_uuid(),
    author_id           uuid not null references public.profiles (id) on delete cascade,
    author_display_name text not null,
    business_id         uuid references public.businesses (id) on delete cascade,
    mechanic_id         uuid references public.profiles (id) on delete cascade,
    rating              smallint not null,
    comment             text not null,
    is_hidden           boolean not null default false,
    hidden_reason       text,
    moderated_by        uuid references public.profiles (id) on delete set null,
    moderated_at        timestamptz,
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now(),

    constraint reviews_rating_check
        check (rating between 1 and 5),
    constraint reviews_comment_length
        check (char_length(btrim(comment)) between 1 and 1000),
    constraint reviews_hidden_reason_length
        check (hidden_reason is null or char_length(hidden_reason) <= 500),
    constraint reviews_single_target
        check ((business_id is not null) <> (mechanic_id is not null))
);

comment on table public.reviews is
    'İşletme ve usta değerlendirmeleri. Her satır tek bir işletme veya usta hedefine bağlıdır.';
comment on column public.reviews.author_display_name is
    'Yorum sahibinin güvenli görünen adı (ad + soyad baş harfi); yazma sırasında sunucu tarafında doldurulur.';
comment on column public.reviews.is_hidden is
    'Yönetici moderasyonuyla gizlendi mi? Gizli kayıtlar herkese açık listelere ve ortalamalara dahil edilmez.';

-- Bir kullanıcı aynı işletmeye veya ustaya yalnızca bir değerlendirme bırakabilir.
-- Kısmi benzersiz indeksler, hedef kolonlarından biri boş olan satırları ayırır.
create unique index if not exists reviews_author_business_unique
    on public.reviews (author_id, business_id)
    where business_id is not null;

create unique index if not exists reviews_author_mechanic_unique
    on public.reviews (author_id, mechanic_id)
    where mechanic_id is not null;

create index if not exists reviews_business_visible_idx
    on public.reviews (business_id, created_at desc)
    where is_hidden = false and business_id is not null;

create index if not exists reviews_mechanic_visible_idx
    on public.reviews (mechanic_id, created_at desc)
    where is_hidden = false and mechanic_id is not null;

create index if not exists reviews_moderation_idx
    on public.reviews (is_hidden, created_at desc);

drop trigger if exists reviews_set_updated_at on public.reviews;
create trigger reviews_set_updated_at
    before update on public.reviews
    for each row
    execute function public.set_updated_at();

-- -----------------------------------------------------------------------------
-- 2. Kimlik ve moderasyon alanlarını koruyan trigger
--    SECURITY INVOKER: current_user istemci (anon/authenticated) iken yalnızca
--    sahip olduğu değerlendirmenin puan/yorumunu değiştirebilir. Moderasyon
--    RPC'leri SECURITY DEFINER ile çalıştığı için gerekli alanları güncelleyebilir.
--    author_display_name her INSERT'te sunucuda profil adından türetilir.
-- -----------------------------------------------------------------------------
create or replace function public.reviews_guard_write()
returns trigger
language plpgsql
set search_path = ''
as $$
declare
    v_full_name    text;
    v_name_parts   text[];
    v_display_name text;
begin
    if tg_op = 'INSERT' then
        if current_user in ('anon', 'authenticated')
           and new.author_id is distinct from auth.uid()
        then
            raise exception 'Yalnızca kendi adınıza değerlendirme bırakabilirsiniz.'
                using errcode = '42501';
        end if;

        if new.is_hidden is distinct from false
           or new.hidden_reason is not null
           or new.moderated_by is not null
           or new.moderated_at is not null
        then
            raise exception 'Moderasyon alanları yalnızca yöneticiler tarafından değiştirilebilir.'
                using errcode = '42501';
        end if;

        if current_user in ('anon', 'authenticated') then
            if new.business_id is not null
               and public.is_business_owner(new.business_id)
            then
                raise exception 'Kendi işletmenize değerlendirme bırakamazsınız.'
                    using errcode = '42501';
            end if;

            if new.mechanic_id is not null
               and new.mechanic_id is not distinct from auth.uid()
            then
                raise exception 'Kendi usta profilinize değerlendirme bırakamazsınız.'
                    using errcode = '42501';
            end if;
        end if;

        select p.full_name
          into v_full_name
          from public.profiles p
         where p.id = new.author_id;

        v_full_name := nullif(btrim(coalesce(v_full_name, '')), '');
        if v_full_name is null then
            v_display_name := 'Tamircim Kullanıcısı';
        else
            v_name_parts := regexp_split_to_array(v_full_name, '\s+');
            if array_length(v_name_parts, 1) >= 2 then
                v_display_name := v_name_parts[1] || ' ' ||
                    left(v_name_parts[array_length(v_name_parts, 1)], 1) || '.';
            else
                v_display_name := v_name_parts[1];
            end if;
        end if;

        new.author_display_name := v_display_name;
        new.is_hidden := false;
        new.hidden_reason := null;
        new.moderated_by := null;
        new.moderated_at := null;
        return new;
    end if;

    if current_user in ('anon', 'authenticated') then
        if old.is_hidden then
            raise exception 'Gizlenmiş değerlendirmeler yönetici yeniden yayımlayana kadar düzenlenemez.'
                using errcode = '42501';
        end if;

        if new.id is distinct from old.id
           or new.author_id is distinct from old.author_id
           or new.author_display_name is distinct from old.author_display_name
           or new.business_id is distinct from old.business_id
           or new.mechanic_id is distinct from old.mechanic_id
           or new.is_hidden is distinct from old.is_hidden
           or new.hidden_reason is distinct from old.hidden_reason
           or new.moderated_by is distinct from old.moderated_by
           or new.moderated_at is distinct from old.moderated_at
           or new.created_at is distinct from old.created_at
        then
            raise exception 'Değerlendirmenin sahibi, hedefi ve moderasyon durumu değiştirilemez.'
                using errcode = '42501';
        end if;
    end if;

    return new;
end;
$$;

drop trigger if exists reviews_guard_write on public.reviews;
create trigger reviews_guard_write
    before insert or update on public.reviews
    for each row
    execute function public.reviews_guard_write();

-- -----------------------------------------------------------------------------
-- 3. Row Level Security
-- -----------------------------------------------------------------------------
alter table public.reviews enable row level security;

-- Herkese açık listeleme yalnızca gizlenmemiş ve hedefi hâlâ görünür olan
-- değerlendirmeleri görür: işletme yayında olmalı, usta profilinin mevcut
-- herkese açık mechanic_profiles kaydı bulunmalıdır.
drop policy if exists reviews_select_public on public.reviews;
create policy reviews_select_public
    on public.reviews
    for select
    to anon, authenticated
    using (
        is_hidden = false
        and (
            (
                business_id is not null
                and exists (
                    select 1
                    from public.businesses b
                    where b.id = reviews.business_id
                      and b.status = 'published'
                )
            )
            or (
                mechanic_id is not null
                and exists (
                    select 1
                    from public.mechanic_profiles mp
                    where mp.user_id = reviews.mechanic_id
                )
            )
        )
    );

-- Yazar kendi gizli değerlendirmesini görebilir (düzenleme/silme için).
drop policy if exists reviews_select_own on public.reviews;
create policy reviews_select_own
    on public.reviews
    for select
    to authenticated
    using (author_id = (select auth.uid()));

-- Kullanıcı yalnızca kendi adına, yayındaki bir işletme veya mevcut bir usta
-- profili için değerlendirme ekleyebilir. Kendi işletmesine (is_business_owner)
-- veya kendi usta profiline değerlendirme bırakamaz.
drop policy if exists reviews_insert_own on public.reviews;
create policy reviews_insert_own
    on public.reviews
    for insert
    to authenticated
    with check (
        author_id = (select auth.uid())
        and is_hidden = false
        and (
            (
                business_id is not null
                and mechanic_id is null
                and not public.is_business_owner(business_id)
                and exists (
                    select 1
                    from public.businesses b
                    where b.id = reviews.business_id
                      and b.status = 'published'
                )
            )
            or (
                mechanic_id is not null
                and business_id is null
                and mechanic_id is distinct from (select auth.uid())
                and exists (
                    select 1
                    from public.mechanic_profiles mp
                    where mp.user_id = reviews.mechanic_id
                )
            )
        )
    );

-- Yazar yalnızca yayındaki (gizlenmemiş) kendi değerlendirmesini düzenleyebilir.
-- Gizlenmiş kayıt satır filtresine takılmaz; trigger açık hata verir ve
-- WITH CHECK gizli durumun istemciden kaldırılmasını ikinci katman olarak engeller.
-- Kolon yetkileri yalnızca rating ve comment alanlarını kapsar; moderasyon
-- alanları değiştirilemez.
drop policy if exists reviews_update_own on public.reviews;
create policy reviews_update_own
    on public.reviews
    for update
    to authenticated
    using (author_id = (select auth.uid()))
    with check (
        author_id = (select auth.uid())
        and is_hidden = false
    );

-- Yazar kendi değerlendirmesini silebilir. İşletme sahibi/usta için ayrı
-- bir yazma politikası yoktur; hedef sahibi başkalarının yorumunu değiştiremez.
drop policy if exists reviews_delete_own on public.reviews;
create policy reviews_delete_own
    on public.reviews
    for delete
    to authenticated
    using (author_id = (select auth.uid()));

-- -----------------------------------------------------------------------------
-- 4. Yetkiler (sütun bazlı)
--    - anon yalnızca herkese açık görünümler üzerinden okuyabilir; author_id
--      kolonuna doğrudan erişemez.
--    - authenticated kendi satırını okuyup puan/yorum yazabilir, silebilir.
--    - Moderasyon kolonları hiçbir istemci rolüne yazma yetkisi olarak verilmez.
-- -----------------------------------------------------------------------------
revoke all on table public.reviews from anon, authenticated;

grant select (
    id, author_display_name, business_id, mechanic_id,
    rating, comment, is_hidden, created_at, updated_at
) on table public.reviews to anon;

grant select (
    id, author_id, author_display_name, business_id, mechanic_id,
    rating, comment, is_hidden, created_at, updated_at
) on table public.reviews to authenticated;

grant insert (author_id, business_id, mechanic_id, rating, comment)
    on table public.reviews to authenticated;

grant update (rating, comment)
    on table public.reviews to authenticated;

grant delete on table public.reviews to authenticated;

-- Trigger fonksiyonu istemciden çağrılamaz.
revoke all on function public.reviews_guard_write()
    from public, anon, authenticated;

-- -----------------------------------------------------------------------------
-- 5. Herkese açık değerlendirme görünümü
--    security_invoker = true -> alt tablonun RLS'i uygulanır. Gizli kayıtlar
--    görünüm tanımında da dışarıda bırakılır.
-- -----------------------------------------------------------------------------
create or replace view public.public_reviews
with (security_invoker = true)
as
select
    r.id,
    r.author_display_name,
    case when r.business_id is not null then 'business' else 'mechanic' end as target_type,
    coalesce(r.business_id, r.mechanic_id) as target_id,
    r.rating,
    r.comment,
    r.created_at,
    r.updated_at
from public.reviews r
left join public.businesses b
    on b.id = r.business_id
left join public.mechanic_profiles mp
    on mp.user_id = r.mechanic_id
where r.is_hidden = false
  and (
      (r.business_id is not null and b.status = 'published')
      or (r.mechanic_id is not null and mp.user_id is not null)
  );

comment on view public.public_reviews is
    'Herkese açık değerlendirme listesi; gizli kayıtlar, özel kullanıcı bilgileri ve yayında olmayan işletmelerin değerlendirmeleri yoktur.';

revoke all on table public.public_reviews from anon, authenticated;
grant select on table public.public_reviews to anon, authenticated;

-- -----------------------------------------------------------------------------
-- 6. Puan özeti görünümleri
--    İşletme ve usta puanları birbirinden bağımsız ve yalnızca görünür
--    değerlendirmeler üzerinden hesaplanır. İşletme puanında yalnızca yayındaki
--    işletmeler, usta puanında yalnızca mevcut herkese açık profili olan ustalar
--    hesaba katılır; böylece public_reviews ile filtreler tutarlı kalır.
-- -----------------------------------------------------------------------------
create or replace view public.business_ratings
with (security_invoker = true)
as
select
    r.business_id,
    round(avg(r.rating)::numeric, 2) as average_rating,
    count(*)::bigint as review_count
from public.reviews r
join public.businesses b
    on b.id = r.business_id
where r.business_id is not null
  and r.is_hidden = false
  and b.status = 'published'
group by r.business_id;

comment on view public.business_ratings is
    'Yayındaki işletme başına görünür değerlendirme ortalaması ve sayısı.';

revoke all on table public.business_ratings from anon, authenticated;
grant select on table public.business_ratings to anon, authenticated;

create or replace view public.mechanic_ratings
with (security_invoker = true)
as
select
    r.mechanic_id,
    round(avg(r.rating)::numeric, 2) as average_rating,
    count(*)::bigint as review_count
from public.reviews r
join public.mechanic_profiles mp
    on mp.user_id = r.mechanic_id
where r.mechanic_id is not null
  and r.is_hidden = false
group by r.mechanic_id;

comment on view public.mechanic_ratings is
    'Herkese açık profili bulunan usta başına görünür değerlendirme ortalaması ve sayısı.';

revoke all on table public.mechanic_ratings from anon, authenticated;
grant select on table public.mechanic_ratings to anon, authenticated;

-- -----------------------------------------------------------------------------
-- 7. Yönetici moderasyon RPC'leri
--    Mevcut is_admin() kontrolü kullanılır; admin listesi gizli kayıtları,
--    moderasyon nedenini ve hedef/yazar bilgilerini döndürebilir.
-- -----------------------------------------------------------------------------
create or replace function public.admin_list_reviews(
    p_target_type text default null,
    p_status text default null
)
returns table (
    id                  uuid,
    author_id           uuid,
    author_display_name text,
    target_type         text,
    target_id           uuid,
    target_name         text,
    rating              smallint,
    comment             text,
    is_hidden           boolean,
    hidden_reason       text,
    moderated_by        uuid,
    moderated_at        timestamptz,
    created_at          timestamptz,
    updated_at          timestamptz
)
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
    v_target_type text := nullif(btrim(coalesce(p_target_type, '')), '');
    v_status      text := nullif(btrim(coalesce(p_status, '')), '');
begin
    if not public.is_admin() then
        raise exception 'Bu işlem yalnızca yöneticiler tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    if v_target_type is not null
       and v_target_type not in ('all', 'business', 'mechanic')
    then
        raise exception 'Geçersiz hedef türü.' using errcode = '22023';
    end if;

    if v_status is not null
       and v_status not in ('all', 'visible', 'hidden')
    then
        raise exception 'Geçersiz durum filtresi.' using errcode = '22023';
    end if;

    return query
    select
        r.id,
        r.author_id,
        r.author_display_name,
        case when r.business_id is not null then 'business' else 'mechanic' end,
        coalesce(r.business_id, r.mechanic_id),
        case when r.business_id is not null then b.name else p.full_name end,
        r.rating,
        r.comment,
        r.is_hidden,
        r.hidden_reason,
        r.moderated_by,
        r.moderated_at,
        r.created_at,
        r.updated_at
    from public.reviews r
    left join public.businesses b on b.id = r.business_id
    left join public.profiles p on p.id = r.mechanic_id
    where (
            v_target_type is null
            or v_target_type = 'all'
            or (v_target_type = 'business' and r.business_id is not null)
            or (v_target_type = 'mechanic' and r.mechanic_id is not null)
        )
      and (
            v_status is null
            or v_status = 'all'
            or (v_status = 'visible' and r.is_hidden = false)
            or (v_status = 'hidden' and r.is_hidden = true)
        )
    order by r.created_at desc, r.id desc;
end;
$$;

comment on function public.admin_list_reviews(text, text) is
    'Yöneticinin değerlendirmeleri hedef türü ve gizlilik durumuna göre listelemesini sağlar.';

create or replace function public.admin_set_review_visibility(
    p_review_id uuid,
    p_hidden boolean,
    p_reason text default null
)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_id     uuid;
    v_reason text := nullif(btrim(coalesce(p_reason, '')), '');
begin
    if not public.is_admin() then
        raise exception 'Bu işlem yalnızca yöneticiler tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    if p_review_id is null or p_hidden is null then
        raise exception 'Değerlendirme ve durum bilgisi zorunludur.' using errcode = '22023';
    end if;

    if v_reason is not null and char_length(v_reason) > 500 then
        raise exception 'Moderasyon nedeni en fazla 500 karakter olabilir.'
            using errcode = '22023';
    end if;

    select r.id
      into v_id
      from public.reviews r
     where r.id = p_review_id
       for update;

    if not found then
        raise exception 'Değerlendirme bulunamadı.' using errcode = 'P0002';
    end if;

    update public.reviews r
       set is_hidden = p_hidden,
           hidden_reason = case when p_hidden then v_reason else null end,
           moderated_by = auth.uid(),
           moderated_at = now()
     where r.id = p_review_id;
end;
$$;

comment on function public.admin_set_review_visibility(uuid, boolean, text) is
    'Yöneticinin bir değerlendirmeyi gizlemesini veya yeniden yayımlamasını sağlar.';

-- -----------------------------------------------------------------------------
-- 8. Fonksiyon yetkileri
-- -----------------------------------------------------------------------------
revoke all on function public.admin_list_reviews(text, text) from public, anon;
grant execute on function public.admin_list_reviews(text, text) to authenticated;

revoke all on function public.admin_set_review_visibility(uuid, boolean, text) from public, anon;
grant execute on function public.admin_set_review_visibility(uuid, boolean, text) to authenticated;

commit;
