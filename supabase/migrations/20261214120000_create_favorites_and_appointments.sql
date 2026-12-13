-- =============================================================================
-- Tamircim - Altıncı migration
-- Amaç:
--   1. public.business_favorites: kullanıcı <-> işletme favorileri
--   2. public.appointments: randevu talepleri ve durum akışı
--   3. RLS, sütun yetkileri, trigger koruması ve güvenli RPC'ler
--
-- Bağımlılıklar (değiştirilmez):
--   - public.profiles                                        (migration 1)
--   - public.user_role, public.user_roles, public.is_admin()  (migration 1)
--   - public.set_updated_at()                                (migration 1)
--   - public.businesses, public.business_members             (migration 4)
--   - public.is_business_owner(uuid)                         (migration 4)
--
-- Tasarım notları:
--   - Favori ve randevu kayıtları istemci tarafından doğrudan oluşturulup
--     değiştirilemez; yazma işlemleri SECURITY DEFINER RPC'lerle yapılır.
--   - Randevu durumu istemciye sütun yetkisi olarak VERİLMEZ; ayrıca trigger
--     istemci rollerinden (anon / authenticated) gelen yazmaları reddeder.
--     Böylece hem yetki hem trigger katmanı vardır.
--   - Randevu akışı:
--       pending  -> approved      (işletme sahibi)
--       pending  -> rejected      (işletme sahibi)
--       pending  -> cancelled     (randevu sahibi / müşteri)
--       approved -> completed     (işletme sahibi)
--   - Bu migration kapsamında hizmet, mekanik ataması ve araç bilgisi alanları
--     eklenmemiştir; ileride ayrı migration ile genişletilebilir.
-- =============================================================================

begin;

-- -----------------------------------------------------------------------------
-- 1. business_favorites
--    Bileşik birincil anahtar, aynı kullanıcının aynı işletmeyi ikinci kez
--    favorilemesini veritabanı seviyesinde engeller.
-- -----------------------------------------------------------------------------
create table if not exists public.business_favorites (
    user_id     uuid not null references public.profiles (id) on delete cascade,
    business_id uuid not null references public.businesses (id) on delete cascade,
    created_at  timestamptz not null default now(),

    constraint business_favorites_pkey primary key (user_id, business_id)
);

comment on table public.business_favorites is
    'Kullanıcıların favori işletmeleri. Aynı işletme bir kullanıcı tarafından yalnızca bir kez favorilenebilir.';

-- İşletme silindiğinde cascade taraması ve "işletmeyi favorileyenler" sorguları için.
create index if not exists business_favorites_business_id_idx
    on public.business_favorites (business_id);

-- -----------------------------------------------------------------------------
-- 2. appointments
-- -----------------------------------------------------------------------------
create table if not exists public.appointments (
    id            uuid primary key default gen_random_uuid(),
    business_id   uuid not null references public.businesses (id) on delete cascade,
    customer_id   uuid not null references public.profiles (id) on delete cascade,
    requested_at  timestamptz not null,
    customer_note text,
    status        text not null default 'pending',
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),

    constraint appointments_status_check
        check (status in ('pending', 'approved', 'rejected', 'cancelled', 'completed')),
    constraint appointments_customer_note_length
        check (customer_note is null or char_length(customer_note) <= 1000)
);

comment on table public.appointments is
    'Randevu talepleri. Kayıt ve durum değişiklikleri yalnızca güvenli RPC''lerle yapılır.';
comment on column public.appointments.requested_at is
    'Müşterinin talep ettiği randevu tarihi ve saati.';
comment on column public.appointments.status is
    'pending: onay bekliyor. approved: onaylandı. rejected: reddedildi. cancelled: iptal edildi. completed: tamamlandı.';
comment on column public.appointments.customer_note is
    'Müşterinin randevu talebine eklediği açıklama (en fazla 1000 karakter).';

-- Müşterinin kendi randevuları (en yeni talep önce).
create index if not exists appointments_customer_idx
    on public.appointments (customer_id, requested_at desc);

-- İşletme panosu: duruma göre randevu listesi.
create index if not exists appointments_business_status_idx
    on public.appointments (business_id, status, requested_at);

drop trigger if exists appointments_set_updated_at on public.appointments;
create trigger appointments_set_updated_at
    before update on public.appointments
    for each row
    execute function public.set_updated_at();

-- -----------------------------------------------------------------------------
-- 3. Yazma koruması trigger'ı
--    SECURITY INVOKER (bilinçli): trigger, çağıranın o anki rolüyle çalışır.
--    Güvenli RPC'ler SECURITY DEFINER olduğu için güncelleme sırasında
--    current_user fonksiyon sahibi (postgres) olur ve izin verilir. İstemci
--    (PostgREST) ise current_user = 'authenticated' / 'anon' ile çalışır ve
--    reddedilir. Böylece durum yalnızca izin verilen RPC'lerle değişebilir.
-- -----------------------------------------------------------------------------
create or replace function public.appointments_guard_write()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
    if current_user in ('anon', 'authenticated') then
        raise exception 'Randevular yalnızca güvenli RPC işlemleriyle oluşturulabilir veya değiştirilebilir.'
            using errcode = '42501';
    end if;

    if tg_op = 'UPDATE' then
        if new.id is distinct from old.id
           or new.business_id is distinct from old.business_id
           or new.customer_id is distinct from old.customer_id
           or new.created_at is distinct from old.created_at
        then
            raise exception 'Randevunun kimliği, işletmesi, müşterisi ve oluşturma tarihi değiştirilemez.'
                using errcode = '42501';
        end if;
    end if;

    return new;
end;
$$;

drop trigger if exists appointments_guard_write on public.appointments;
create trigger appointments_guard_write
    before insert or update on public.appointments
    for each row
    execute function public.appointments_guard_write();

-- -----------------------------------------------------------------------------
-- 4. Row Level Security - business_favorites
-- -----------------------------------------------------------------------------
alter table public.business_favorites enable row level security;

drop policy if exists business_favorites_select_own on public.business_favorites;
create policy business_favorites_select_own
    on public.business_favorites
    for select
    to authenticated
    using (user_id = (select auth.uid()));

drop policy if exists business_favorites_insert_own on public.business_favorites;
create policy business_favorites_insert_own
    on public.business_favorites
    for insert
    to authenticated
    with check (
        user_id = (select auth.uid())
        and exists (
            select 1
            from public.businesses b
            where b.id = business_favorites.business_id
              and b.status = 'published'
        )
    );

drop policy if exists business_favorites_delete_own on public.business_favorites;
create policy business_favorites_delete_own
    on public.business_favorites
    for delete
    to authenticated
    using (user_id = (select auth.uid()));

-- UPDATE politikası yok: favori satırı yalnızca eklenir veya silinir.

-- -----------------------------------------------------------------------------
-- 5. Row Level Security - appointments
--    Müşteri kendi randevularını, işletme sahibi kendi işletmesinin
--    randevularını görür. INSERT/UPDATE/DELETE politikası yoktur; tüm
--    yazmalar aşağıdaki RPC'ler üzerinden yapılır.
-- -----------------------------------------------------------------------------
alter table public.appointments enable row level security;

drop policy if exists appointments_select_participant on public.appointments;
create policy appointments_select_participant
    on public.appointments
    for select
    to authenticated
    using (
        customer_id = (select auth.uid())
        or public.is_business_owner(business_id)
    );

-- -----------------------------------------------------------------------------
-- 6. Yetkiler (sütun bazlı)
-- -----------------------------------------------------------------------------
revoke all on table public.business_favorites from anon, authenticated;
revoke all on table public.appointments from anon, authenticated;

-- Favoriler: giriş yapan kullanıcı kendi satırlarını okur, ekler, siler.
grant select (user_id, business_id, created_at)
    on table public.business_favorites to authenticated;
grant insert (user_id, business_id)
    on table public.business_favorites to authenticated;
grant delete on table public.business_favorites to authenticated;

-- Randevular: yalnızca okuma. status dahil hiçbir sütunda yazma yetkisi yok.
grant select (
    id, business_id, customer_id, requested_at,
    customer_note, status, created_at, updated_at
) on table public.appointments to authenticated;

-- -----------------------------------------------------------------------------
-- 7. RPC'ler
--    Hepsi SECURITY DEFINER + search_path = '' ve şema nitelikli.
--    Kimlik doğrulaması daima auth.uid() üzerinden yapılır.
-- -----------------------------------------------------------------------------

-- 7.1 Randevu talebi oluşturma (müşteri)
create or replace function public.create_appointment(
    p_business_id uuid,
    p_requested_at timestamptz,
    p_customer_note text default null
)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_customer_id     uuid := auth.uid();
    v_business_status text;
    v_note            text;
    v_appointment_id  uuid;
begin
    if v_customer_id is null then
        raise exception 'Randevu talebi için oturum açmanız gerekir.' using errcode = '42501';
    end if;

    if p_business_id is null or p_requested_at is null then
        raise exception 'İşletme ve randevu tarihi zorunludur.' using errcode = '22023';
    end if;

    v_note := nullif(btrim(p_customer_note), '');

    if v_note is not null and char_length(v_note) > 1000 then
        raise exception 'Açıklama en fazla 1000 karakter olabilir.' using errcode = '22023';
    end if;

    if p_requested_at <= now() then
        raise exception 'Randevu tarihi gelecekte olmalıdır.' using errcode = '22023';
    end if;

    select b.status
      into v_business_status
      from public.businesses b
     where b.id = p_business_id;

    if not found then
        raise exception 'İşletme bulunamadı.' using errcode = 'P0002';
    end if;

    if v_business_status <> 'published' then
        raise exception 'Bu işletme şu anda randevu kabul etmiyor.' using errcode = '22000';
    end if;

    insert into public.appointments (business_id, customer_id, requested_at, customer_note)
    values (p_business_id, v_customer_id, p_requested_at, v_note)
    returning id into v_appointment_id;

    return v_appointment_id;
end;
$$;

comment on function public.create_appointment(uuid, timestamptz, text) is
    'Giriş yapan kullanıcı adına bekleyen randevu talebi oluşturur.';

-- 7.2 Randevuyu onaylama (işletme sahibi)
create or replace function public.approve_appointment(p_appointment_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_business_id uuid;
    v_status      text;
begin
    select a.business_id
      into v_business_id
      from public.appointments a
     where a.id = p_appointment_id;

    if not found then
        raise exception 'Randevu bulunamadı.' using errcode = 'P0002';
    end if;

    -- Yetki daima auth.uid() üzerinden: yalnızca ilgili işletmenin sahibi.
    if not public.is_business_owner(v_business_id) then
        raise exception 'Bu işlem yalnızca ilgili işletme sahibi tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    select a.status
      into v_status
      from public.appointments a
     where a.id = p_appointment_id
       for update;

    if not found then
        raise exception 'Randevu bulunamadı.' using errcode = 'P0002';
    end if;

    if v_status <> 'pending' then
        raise exception 'Yalnızca bekleyen randevular onaylanabilir.' using errcode = '22000';
    end if;

    update public.appointments
       set status = 'approved'
     where id = p_appointment_id;
end;
$$;

comment on function public.approve_appointment(uuid) is
    'İşletme sahibinin bekleyen randevuyu onaylamasını sağlar.';

-- 7.3 Randevuyu reddetme (işletme sahibi)
create or replace function public.reject_appointment(p_appointment_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_business_id uuid;
    v_status      text;
begin
    select a.business_id
      into v_business_id
      from public.appointments a
     where a.id = p_appointment_id;

    if not found then
        raise exception 'Randevu bulunamadı.' using errcode = 'P0002';
    end if;

    if not public.is_business_owner(v_business_id) then
        raise exception 'Bu işlem yalnızca ilgili işletme sahibi tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    select a.status
      into v_status
      from public.appointments a
     where a.id = p_appointment_id
       for update;

    if not found then
        raise exception 'Randevu bulunamadı.' using errcode = 'P0002';
    end if;

    if v_status <> 'pending' then
        raise exception 'Yalnızca bekleyen randevular reddedilebilir.' using errcode = '22000';
    end if;

    update public.appointments
       set status = 'rejected'
     where id = p_appointment_id;
end;
$$;

comment on function public.reject_appointment(uuid) is
    'İşletme sahibinin bekleyen randevuyu reddetmesini sağlar.';

-- 7.4 Randevuyu iptal etme (müşteri)
create or replace function public.cancel_appointment(p_appointment_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_customer_id uuid;
    v_status      text;
begin
    select a.customer_id
      into v_customer_id
      from public.appointments a
     where a.id = p_appointment_id;

    if not found then
        raise exception 'Randevu bulunamadı.' using errcode = 'P0002';
    end if;

    -- Yalnızca randevunun sahibi (müşteri) iptal edebilir.
    if v_customer_id is distinct from auth.uid() then
        raise exception 'Yalnızca kendi randevunuzu iptal edebilirsiniz.'
            using errcode = '42501';
    end if;

    select a.status
      into v_status
      from public.appointments a
     where a.id = p_appointment_id
       for update;

    if not found then
        raise exception 'Randevu bulunamadı.' using errcode = 'P0002';
    end if;

    if v_status <> 'pending' then
        raise exception 'Yalnızca bekleyen randevular iptal edilebilir.' using errcode = '22000';
    end if;

    update public.appointments
       set status = 'cancelled'
     where id = p_appointment_id;
end;
$$;

comment on function public.cancel_appointment(uuid) is
    'Müşterinin kendi bekleyen randevusunu iptal etmesini sağlar.';

-- 7.5 Randevuyu tamamlama (işletme sahibi)
create or replace function public.complete_appointment(p_appointment_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_business_id uuid;
    v_status      text;
begin
    select a.business_id
      into v_business_id
      from public.appointments a
     where a.id = p_appointment_id;

    if not found then
        raise exception 'Randevu bulunamadı.' using errcode = 'P0002';
    end if;

    if not public.is_business_owner(v_business_id) then
        raise exception 'Bu işlem yalnızca ilgili işletme sahibi tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    select a.status
      into v_status
      from public.appointments a
     where a.id = p_appointment_id
       for update;

    if not found then
        raise exception 'Randevu bulunamadı.' using errcode = 'P0002';
    end if;

    if v_status <> 'approved' then
        raise exception 'Yalnızca onaylanmış randevular tamamlanabilir.' using errcode = '22000';
    end if;

    update public.appointments
       set status = 'completed'
     where id = p_appointment_id;
end;
$$;

comment on function public.complete_appointment(uuid) is
    'İşletme sahibinin onaylanmış randevuyu tamamlandı olarak işaretlemesini sağlar.';

-- -----------------------------------------------------------------------------
-- 8. Fonksiyon yetkileri
-- -----------------------------------------------------------------------------
revoke all on function public.appointments_guard_write()
    from public, anon, authenticated;

revoke all on function public.create_appointment(uuid, timestamptz, text) from public, anon;
grant execute on function public.create_appointment(uuid, timestamptz, text) to authenticated;

revoke all on function public.approve_appointment(uuid) from public, anon;
grant execute on function public.approve_appointment(uuid) to authenticated;

revoke all on function public.reject_appointment(uuid) from public, anon;
grant execute on function public.reject_appointment(uuid) to authenticated;

revoke all on function public.cancel_appointment(uuid) from public, anon;
grant execute on function public.cancel_appointment(uuid) to authenticated;

revoke all on function public.complete_appointment(uuid) from public, anon;
grant execute on function public.complete_appointment(uuid) to authenticated;

commit;
