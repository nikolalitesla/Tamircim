package com.tamircim.app.ui.common

import com.tamircim.app.data.auth.SupabaseNotConfiguredException
import com.tamircim.app.data.business.NotSignedInException
import com.tamircim.app.ui.businessowner.mapPostgrestError
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException

/**
 * Veri katmanı hatalarını kullanıcıya gösterilecek Türkçe mesaja çevirir.
 *
 * PostgREST hatalarında kod ve kısaltılmış sunucu detayı korunur; token veya
 * gizli bilgi mesaja/loga eklenmez.
 */
internal fun Throwable?.toUserMessage(fallback: String): String = when (this) {
    is SupabaseNotConfiguredException ->
        "Supabase yapılandırması eksik. Uygulama yöneticisine bildirin."

    is NotSignedInException ->
        "Bu işlem için giriş yapmalısınız."

    is PostgrestRestException ->
        mapPostgrestError(
            code = code,
            serverMessage = message,
            fallback = fallback
        )

    is HttpRequestException ->
        "Sunucuya ulaşılamadı. İnternet bağlantınızı kontrol edin."

    else -> fallback
}
