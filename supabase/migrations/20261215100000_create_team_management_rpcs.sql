-- =============================================================================
-- Tamircim - Sekizinci migration
-- Amaç:
--   1. E-posta adresiyle güvenli usta daveti oluşturan RPC
--   2. İşletme ekibini ad, e-posta ve rolle döndüren sahip RPC'si
--   3. İşletmenin bekleyen davetlerini döndüren sahip RPC'si
--   4. Davet edilen kullanıcının kendi bekleyen davetlerini görmesini sağlayan RPC
--   5. İşletme sahibinin yalnızca kendi işletmesindeki ustayı güvenli şekilde
--      ekipten çıkarabilmesini sağlayan RPC
--
-- Bağımlılıklar (değiştirilmez):
--   - public.profiles, public.user_roles                         (migration 1)
--   - public.businesses, public.business_members,
--     public.business_member_invitations, public.is_business_owner,
--     public.invite_business_mechanic, public.cancel_business_invitation,
--     public.respond_business_invitation                          (migration 4)
--   - public.mechanic_profiles, respond_business_invitation      (migration 5)
--
-- Tasarım notları:
--   - Mevcut tablo, RLS, kolon yetkileri ve RPC'ler korunur; yalnızca eksik
--     işlemler için yeni fonksiyonlar eklenir.
--   - Tüm fonksiyonlar SECURITY DEFINER, sabit boş search_path ve şema
--     nitelikli referanslar kullanır. Yetki kontrolü her zaman auth.uid()
--     üzerinden yapılır; istemci başka bir kullanıcı/işletme adına işlem yapamaz.
--   - Kullanıcı kimliği e-posta ile aranırken yalnızca işletme sahibi olan
--     çağıranın aramasına izin verilir. Böylece yetkisiz kullanıcılar e-posta
--     üzerinden kullanıcı varlığı sorgulayamaz.
--   - E-posta bilgisi yalnızca kendi işletmesini yöneten sahibe veya davet
--     edilen kullanıcının kendi davet kaydında döndürülür.
-- =============================================================================

begin;

-- -----------------------------------------------------------------------------
-- 1. E-posta adresiyle usta daveti
--    Mevcut invite_business_mechanic(p_business_id, p_invited_user_id)
--    fonksiyonu aynen korunur ve burada yeniden kullanılır.
-- -----------------------------------------------------------------------------
create or replace function public.invite_business_mechanic_by_email(
    p_business_id uuid,
    p_email text
)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_invited_user_id uuid;
begin
    if p_business_id is null then
        raise exception 'İşletme kimliği zorunludur.' using errcode = '22023';
    end if;

    -- Yetkisiz kullanıcılar e-posta sorgulaması yapamaz.
    if not public.is_business_owner(p_business_id) then
        raise exception 'Bu işlem yalnızca işletme sahibi tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    if p_email is null
       or char_length(btrim(p_email)) not between 5 and 254
       or position('@' in btrim(p_email)) <= 1
    then
        raise exception 'Geçerli bir e-posta adresi girin.' using errcode = '22023';
    end if;

    -- Auth hesabı e-posta adresiyle eşleştirilir; silinmiş profiller davet edilemez.
    select p.id
      into v_invited_user_id
      from auth.users u
      join public.profiles p on p.id = u.id
     where lower(u.email) = lower(btrim(p_email))
       and p.is_deleted = false
     limit 1;

    if v_invited_user_id is null then
        raise exception 'Bu e-posta adresiyle kayıtlı bir kullanıcı bulunamadı.'
            using errcode = 'P0002';
    end if;

    -- Mevcut güvenli davet akışı: sahiplik, kilit, üyelik/bekleyen davet kontrolü.
    return public.invite_business_mechanic(p_business_id, v_invited_user_id);
end;
$$;

comment on function public.invite_business_mechanic_by_email(uuid, text) is
    'İşletme sahibinin kayıtlı bir kullanıcıya e-posta adresiyle mekanik daveti göndermesini sağlar.';

-- -----------------------------------------------------------------------------
-- 2. İşletme ekibi listesi (yalnızca işletme sahibi)
--    Ad ve e-posta, auth.users/profiles üzerinden sunucu tarafında çözülür;
--    RLS'in diğer kullanıcı profillerini açmasına gerek kalmaz.
-- -----------------------------------------------------------------------------
create or replace function public.list_business_team(p_business_id uuid)
returns table (
    user_id   uuid,
    full_name text,
    email     text,
    role      text,
    joined_at timestamptz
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
        raise exception 'Bu işlem yalnızca işletme sahibi tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    return query
    select
        bm.user_id,
        p.full_name,
        u.email::text,
        bm.role,
        bm.created_at as joined_at
    from public.business_members bm
    join public.profiles p on p.id = bm.user_id
    left join auth.users u on u.id = bm.user_id
    where bm.business_id = p_business_id
    order by
        case bm.role when 'owner' then 0 else 1 end,
        bm.created_at asc,
        bm.id asc;
end;
$$;

comment on function public.list_business_team(uuid) is
    'İşletme sahibine kendi işletmesinin üyelerini ad, e-posta, rol ve katılım tarihiyle döndürür.';

-- -----------------------------------------------------------------------------
-- 3. İşletmenin bekleyen davetleri (yalnızca işletme sahibi)
-- -----------------------------------------------------------------------------
create or replace function public.list_business_pending_invitations(p_business_id uuid)
returns table (
    id                uuid,
    business_id       uuid,
    invited_user_id   uuid,
    invited_full_name text,
    invited_email     text,
    created_at        timestamptz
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
        raise exception 'Bu işlem yalnızca işletme sahibi tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    return query
    select
        bi.id,
        bi.business_id,
        bi.invited_user_id,
        p.full_name,
        u.email::text,
        bi.created_at
    from public.business_member_invitations bi
    join public.profiles p on p.id = bi.invited_user_id
    left join auth.users u on u.id = bi.invited_user_id
    where bi.business_id = p_business_id
      and bi.status = 'pending'
    order by bi.created_at desc, bi.id desc;
end;
$$;

comment on function public.list_business_pending_invitations(uuid) is
    'İşletme sahibine kendi işletmesinin bekleyen davetlerini davetli adı ve e-postasıyla döndürür.';

-- -----------------------------------------------------------------------------
-- 4. Davet edilen kullanıcının kendi bekleyen davetleri
--    Parametre yoktur; kullanıcı kimliği her zaman auth.uid()'dir.
-- -----------------------------------------------------------------------------
create or replace function public.list_my_pending_business_invitations()
returns table (
    id                uuid,
    business_id       uuid,
    business_name     text,
    business_city     text,
    business_district text,
    invited_by_name   text,
    created_at        timestamptz
)
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
    if auth.uid() is null then
        raise exception 'Bu işlem için giriş yapmalısınız.' using errcode = '42501';
    end if;

    return query
    select
        bi.id,
        bi.business_id,
        b.name,
        b.city,
        b.district,
        p.full_name,
        bi.created_at
    from public.business_member_invitations bi
    join public.businesses b on b.id = bi.business_id
    left join public.profiles p on p.id = bi.invited_by
    where bi.invited_user_id = auth.uid()
      and bi.status = 'pending'
    order by bi.created_at desc, bi.id desc;
end;
$$;

comment on function public.list_my_pending_business_invitations() is
    'Davet edilen kullanıcının kendi bekleyen işletme davetlerini işletme bilgisiyle döndürür.';

-- -----------------------------------------------------------------------------
-- 5. İşletme sahibinin usta üyeliğini sonlandırması
--    - Yalnızca kendi işletmesinde işlem yapabilir.
--    - Yalnızca role = 'mechanic' satırı silinir; owner korunur.
--    - Sahip kendisini ekipten çıkaramaz.
-- -----------------------------------------------------------------------------
create or replace function public.remove_business_mechanic(
    p_business_id uuid,
    p_user_id uuid
)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_role text;
begin
    if p_business_id is null or p_user_id is null then
        raise exception 'İşletme ve kullanıcı kimliği zorunludur.' using errcode = '22023';
    end if;

    if not public.is_business_owner(p_business_id) then
        raise exception 'Bu işlem yalnızca işletme sahibi tarafından yapılabilir.'
            using errcode = '42501';
    end if;

    if p_user_id = auth.uid() then
        raise exception 'İşletme sahibi kendisini ekipten çıkaramaz.' using errcode = '42501';
    end if;

    select bm.role
      into v_role
      from public.business_members bm
     where bm.business_id = p_business_id
       and bm.user_id = p_user_id;

    if not found then
        raise exception 'İşletme üyesi bulunamadı.' using errcode = 'P0002';
    end if;

    if v_role <> 'mechanic' then
        raise exception 'İşletme sahibi ekipten çıkarılamaz.' using errcode = '42501';
    end if;

    delete from public.business_members bm
     where bm.business_id = p_business_id
       and bm.user_id = p_user_id
       and bm.role = 'mechanic';
end;
$$;

comment on function public.remove_business_mechanic(uuid, uuid) is
    'İşletme sahibinin kendi işletmesindeki mechanic üyeliğini güvenli şekilde sonlandırmasını sağlar.';

-- -----------------------------------------------------------------------------
-- 6. Fonksiyon yetkileri
-- -----------------------------------------------------------------------------
revoke all on function public.invite_business_mechanic_by_email(uuid, text)
    from public, anon;
grant execute on function public.invite_business_mechanic_by_email(uuid, text)
    to authenticated;

revoke all on function public.list_business_team(uuid)
    from public, anon;
grant execute on function public.list_business_team(uuid)
    to authenticated;

revoke all on function public.list_business_pending_invitations(uuid)
    from public, anon;
grant execute on function public.list_business_pending_invitations(uuid)
    to authenticated;

revoke all on function public.list_my_pending_business_invitations()
    from public, anon;
grant execute on function public.list_my_pending_business_invitations()
    to authenticated;

revoke all on function public.remove_business_mechanic(uuid, uuid)
    from public, anon;
grant execute on function public.remove_business_mechanic(uuid, uuid)
    to authenticated;

commit;
