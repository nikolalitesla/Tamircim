-- =============================================================================
-- Tamircim - Dokuzuncu migration
-- Amaç:
--   1. Müşterinin kendi randevularını işletme bilgisiyle listelediği RPC
--   2. İşletme sahibinin kendi işletmesinin randevularını müşteri adı ve
--      iletişim bilgileriyle listelediği RPC
--
-- Bağımlılıklar (değiştirilmez):
--   - public.profiles, public.user_roles                         (migration 1)
--   - public.businesses, public.is_business_owner(uuid)         (migration 4)
--   - public.appointments, create_appointment, approve_appointment,
--     reject_appointment, cancel_appointment, complete_appointment (migration 6)
--
-- Tasarım notları:
--   - Mevcut tablo, RLS, kolon yetkileri ve yazma RPC'leri korunur.
--   - Fonksiyonlar SECURITY DEFINER ve sabit boş search_path kullanır; erişim
--     her zaman auth.uid() üzerinden sınırlandırılır.
--   - Müşteri listesi yalnızca customer_id = auth.uid() olan randevuları
--     döndürür. İşletme listesi yalnızca public.is_business_owner(p_business_id)
--     doğruysa çalışır.
--   - Müşteri adı, telefonu ve e-postası yalnızca ilgili işletmenin sahibine
--     döndürülür; profiles RLS'i başka kullanıcılara açılmaz.
-- =============================================================================

begin;

-- -----------------------------------------------------------------------------
-- 1. Müşterinin kendi randevuları
-- -----------------------------------------------------------------------------
create or replace function public.list_my_appointments()
returns table (
    id                uuid,
    business_id       uuid,
    business_name     text,
    business_city     text,
    business_district text,
    requested_at      timestamptz,
    customer_note     text,
    status            text,
    created_at        timestamptz,
    updated_at        timestamptz
)
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
    if auth.uid() is null then
        raise exception 'Randevularınızı görmek için giriş yapmalısınız.' using errcode = '42501';
    end if;

    return query
    select
        a.id,
        a.business_id,
        b.name,
        b.city,
        b.district,
        a.requested_at,
        a.customer_note,
        a.status,
        a.created_at,
        a.updated_at
    from public.appointments a
    join public.businesses b on b.id = a.business_id
    where a.customer_id = auth.uid()
    order by a.requested_at desc, a.created_at desc, a.id desc;
end;
$$;

comment on function public.list_my_appointments() is
    'Giriş yapan müşterinin kendi randevularını işletme adı ve konumuyla döndürür.';

-- -----------------------------------------------------------------------------
-- 2. İşletme sahibinin işletme randevuları
-- -----------------------------------------------------------------------------
create or replace function public.list_business_appointments(p_business_id uuid)
returns table (
    id                uuid,
    business_id       uuid,
    customer_id       uuid,
    customer_full_name text,
    customer_email    text,
    customer_phone    text,
    requested_at      timestamptz,
    customer_note     text,
    status            text,
    created_at        timestamptz,
    updated_at        timestamptz
)
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
    if p_business_id is null then
        raise exception 'İşletme kimliği zorunludur.' using errcode = '22023';
    end if;

    if not public.is_business_owner(p_business_id) then
        raise exception 'Bu işlem yalnızca ilgili işletme sahibi tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    return query
    select
        a.id,
        a.business_id,
        a.customer_id,
        p.full_name,
        u.email::text,
        p.phone,
        a.requested_at,
        a.customer_note,
        a.status,
        a.created_at,
        a.updated_at
    from public.appointments a
    join public.profiles p on p.id = a.customer_id
    left join auth.users u on u.id = a.customer_id
    where a.business_id = p_business_id
    order by a.requested_at desc, a.created_at desc, a.id desc;
end;
$$;

comment on function public.list_business_appointments(uuid) is
    'İşletme sahibinin kendi işletmesinin randevularını müşteri adı ve iletişim bilgileriyle döndürür.';

-- -----------------------------------------------------------------------------
-- 3. Fonksiyon yetkileri
-- -----------------------------------------------------------------------------
revoke all on function public.list_my_appointments()
    from public, anon;
grant execute on function public.list_my_appointments()
    to authenticated;

revoke all on function public.list_business_appointments(uuid)
    from public, anon;
grant execute on function public.list_business_appointments(uuid)
    to authenticated;

commit;
