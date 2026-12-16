package com.tamircim.app.data.remote

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.storage.Storage
import kotlin.time.Duration.Companion.seconds

/**
 * Uygulama genelinde tek Supabase istemcisi.
 *
 * Yapılandırma eksikse istemci oluşturulmaz ve [client] `null` döner.
 * Böylece eksik anahtar nedeniyle uygulama çökmez; arayüz yapılandırma
 * eksikliğini kullanıcıya bildirir.
 *
 * Oturum bilgisi varsayılan olarak cihazda (SharedPreferences üzerinden)
 * saklanır ve SDK tarafından otomatik yenilenir.
 */
object SupabaseClientProvider {

    val client: SupabaseClient? by lazy {
        if (!SupabaseConfig.isConfigured) {
            null
        } else {
            createSupabaseClient(
                supabaseUrl = SupabaseConfig.url,
                supabaseKey = SupabaseConfig.anonKey
            ) {
                // Varsayılan 10 sn, kayıt (e-posta gönderimi) için yetersiz kalıyordu.
                requestTimeout = 30.seconds
                install(Auth)
                // Veritabanı okuma/yazma işlemleri (public_businesses vb.) için.
                install(Postgrest)
                // Başvuru doğrulama belgeleri için (private bucket).
                install(Storage)
            }
        }
    }
}
