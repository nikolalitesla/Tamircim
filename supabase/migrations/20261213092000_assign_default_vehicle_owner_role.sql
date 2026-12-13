-- =============================================================================
-- Tamircim - İkinci migration
-- Amaç: Yeni kayıt olan her kullanıcıya otomatik olarak vehicle_owner rolü atamak.
--
-- Önceki migration (20261213090000_init_profiles_and_user_roles.sql):
--   - public.profiles, public.user_roles tabloları ve public.user_role enum tipi
--   - auth.users -> on_auth_user_created trigger'ı -> public.handle_new_user()
--   - public.prevent_admin_role_self_grant() koruma trigger'ı
--
-- Bu migration yalnızca mevcut public.handle_new_user() fonksiyonunu genişletir.
-- Yeni tablo, yeni trigger veya yeni yetki tanımlamaz. Trigger, aynı imzalı
-- fonksiyonu (parametresiz, trigger döndüren) çağırmaya devam eder; bu nedenle
-- trigger'ın yeniden oluşturulması gerekmez ve bağımlılık korunur.
-- =============================================================================

begin;

-- -----------------------------------------------------------------------------
-- handle_new_user(): auth.users insert sonrası çalışır.
--
-- Atomiklik: Profil ve rol yazımı aynı trigger fonksiyonu içinde yapıldığı için
-- auth.users insert'i ile aynı transaction'da gerçekleşir. Herhangi bir adım
-- hata verirse tüm kullanıcı kaydı geri alınır; yarım kayıt oluşmaz.
--
-- Güvenlik:
--   - SECURITY DEFINER korunur ve search_path boş bırakılır ('').
--   - Tüm tablo / tip / fonksiyon referansları şema ile nitelendirilmiştir.
--   - Rol değeri sabittir ('vehicle_owner'); istemciden gelen hiçbir veri
--     rol belirlemede kullanılmaz.
--   - Admin rolü hiçbir koşulda atanmaz. (Ayrıca user_roles üzerindeki
--     prevent_admin_role_self_grant() trigger'ı ikinci savunma katmanıdır.)
--   - ON CONFLICT (user_id, role) DO NOTHING ile aynı kullanıcıya aynı rolün
--     ikinci kez eklenmesi engellenir (mevcut unique(user_id, role) kısıtı).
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

    -- Yeni kullanıcıya varsayılan rol.
    insert into public.user_roles (user_id, role)
    values (new.id, 'vehicle_owner'::public.user_role)
    on conflict (user_id, role) do nothing;

    return new;
end;
$$;

comment on function public.handle_new_user() is
    'auth.users insert sonrası profiles kaydı oluşturur ve kullanıcıya vehicle_owner rolü atar. Admin rolü asla atanmaz.';

commit;
