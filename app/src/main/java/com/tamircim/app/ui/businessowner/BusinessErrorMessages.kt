package com.tamircim.app.ui.businessowner

/**
 * PostgREST/PostgreSQL hata kodunu kullanıcıya anlamlı ve teşhis edilebilir
 * bir mesaja dönüştürür.
 *
 * Sunucu mesajı yalnızca kısa ve tek satır hâliyle eklenir; token, anahtar
 * veya gizli bilgi loglanmaz. Bilinmeyen kodlarda bile kod korunur ki hata
 * kaynağı (ör. RLS, kolon izni, kısıt ihlali) ayırt edilebilsin.
 */
internal fun mapPostgrestError(
    code: String?,
    serverMessage: String?,
    fallback: String
): String {
    val normalizedMessage = serverMessage
        .orEmpty()
        .replace(Regex("\\s+"), " ")
        .trim()
    val detail = if (normalizedMessage.length > 160) {
        normalizedMessage.take(160) + "…"
    } else {
        normalizedMessage
    }
    val lowerMessage = normalizedMessage.lowercase()

    return when (code) {
        "42501" -> when {
            "row-level security" in lowerMessage ->
                "$fallback Erişim reddedildi: satır düzeyi güvenlik (RLS) kuralı " +
                    "bu işleme izin vermiyor (kod: 42501)."

            "permission denied" in lowerMessage ->
                if (detail.isBlank()) {
                    "$fallback Sunucu izin hatası (kod: 42501)."
                } else {
                    "$fallback Sunucu izin hatası (kod: 42501): $detail"
                }

            else -> "$fallback Yetki hatası (kod: 42501)."
        }

        "22023" ->
            "Seçilen kategoriler veya gönderilen değerler geçersiz. " +
                "Lütfen tekrar deneyin. (kod: 22023)"

        "23514" ->
            "Girilen bilgiler veritabanı kurallarına uymuyor. " +
                "Alanları kontrol edip tekrar deneyin. (kod: 23514)"

        null, "" -> fallback

        else -> if (detail.isBlank()) {
            "$fallback (kod: $code)"
        } else {
            "$fallback (kod: $code): $detail"
        }
    }
}
