package com.tamircim.app.data.remote

import com.tamircim.app.BuildConfig

/**
 * Supabase bağlantı bilgileri.
 *
 * Değerler kaynak kodda tutulmaz. Derleme sırasında `local.properties`
 * dosyasından (yoksa ortam değişkenlerinden) okunup BuildConfig alanlarına
 * aktarılır. `local.properties` Git'e eklenmediği için gerçek anahtarlar
 * depoya girmez.
 *
 * Burada yalnızca herkese açık `anon` (publishable) anahtar bulunur.
 * `service_role` anahtarı Android uygulamasında ASLA kullanılmamalıdır.
 */
object SupabaseConfig {

    val url: String = BuildConfig.SUPABASE_URL.trim()

    val anonKey: String = BuildConfig.SUPABASE_ANON_KEY.trim()

    /** URL ve anon anahtarı tanımlıysa istemci oluşturulabilir. */
    val isConfigured: Boolean
        get() = url.isNotBlank() && anonKey.isNotBlank()
}
