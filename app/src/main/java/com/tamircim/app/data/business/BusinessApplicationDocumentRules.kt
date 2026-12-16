package com.tamircim.app.data.business

import java.util.Locale

/**
 * İşletme başvurusu doğrulama belgeleri için istemci/sunucu ortak kuralları.
 *
 * Gerçek yetkilendirme ve tür/boyut sınırları sunucuda Storage bucket
 * ayarları, tablo CHECK kısıtları ve RLS politikalarıyla ayrıca zorlanır.
 * Buradaki kontroller kullanıcıya erken geri bildirim ve savunma katmanıdır.
 */
object BusinessApplicationDocumentRules {

    const val BUCKET_ID: String = "business-application-documents"
    const val MAX_FILE_SIZE_BYTES: Long = 10L * 1024L * 1024L

    const val MIME_PDF: String = "application/pdf"
    const val MIME_JPEG: String = "image/jpeg"
    const val MIME_PNG: String = "image/png"

    val ALLOWED_MIME_TYPES: Set<String> = setOf(MIME_PDF, MIME_JPEG, MIME_PNG)

    /** Desteklenen MIME türü için dosya uzantısını döndürür. */
    fun extensionForMimeType(mimeType: String): String = when (mimeType) {
        MIME_PDF -> "pdf"
        MIME_JPEG -> "jpg"
        MIME_PNG -> "png"
        else -> "bin"
    }

    /**
     * Dosyanın ilk baytlarından desteklenen türü algılar.
     *
     * İçerik türü yalnızca dosya uzantısına/istemci bildirimine güvenmeden
     * doğrulanır. Desteklenmeyen içeriklerde `null` döner.
     */
    fun detectMimeType(bytes: ByteArray): String? {
        if (startsWith(bytes, byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x2D))) {
            return MIME_PDF
        }
        if (startsWith(bytes, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))) {
            return MIME_JPEG
        }
        if (
            startsWith(
                bytes,
                byteArrayOf(
                    0x89.toByte(),
                    0x50,
                    0x4E,
                    0x47,
                    0x0D,
                    0x0A,
                    0x1A,
                    0x0A
                )
            )
        ) {
            return MIME_PNG
        }
        return null
    }

    /** Görüntülenecek dosya adını güvenli ve sınırlı biçime getirir. */
    fun sanitizeFileName(rawName: String, mimeType: String): String {
        val withoutPath = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
        val cleaned = buildString {
            withoutPath.forEach { char ->
                if (char.code >= 32 && char.code != 127) append(char)
            }
        }.trim().take(255)
        if (cleaned.isNotEmpty()) return cleaned
        return "belge.${extensionForMimeType(mimeType)}"
    }

    /** Belge için doğrulama hatası varsa Türkçe mesaj döndürür. */
    fun validateDocument(
        fileName: String,
        mimeType: String,
        sizeBytes: Long
    ): String? = when {
        fileName.isBlank() -> "Belge adı boş olamaz."
        mimeType !in ALLOWED_MIME_TYPES ->
            "Yalnızca PDF, JPEG veya PNG belgeler yükleyebilirsiniz."
        sizeBytes <= 0 -> "Boş bir dosya yüklenemez."
        sizeBytes > MAX_FILE_SIZE_BYTES -> "Her belge en fazla 10 MB olabilir."
        else -> null
    }

    /** Dosya boyutunu kullanıcıya okunur biçimde gösterir. */
    fun formatFileSize(sizeBytes: Long): String {
        if (sizeBytes <= 0) return "0 B"
        return when {
            sizeBytes < 1024L -> "$sizeBytes B"
            sizeBytes < 1024L * 1024L -> String.format(
                Locale.forLanguageTag("tr-TR"),
                "%.1f KB",
                sizeBytes / 1024.0
            )

            else -> String.format(
                Locale.forLanguageTag("tr-TR"),
                "%.1f MB",
                sizeBytes / (1024.0 * 1024.0)
            )
        }
    }

    private fun startsWith(bytes: ByteArray, prefix: ByteArray): Boolean {
        if (bytes.size < prefix.size) return false
        for (index in prefix.indices) {
            if (bytes[index] != prefix[index]) return false
        }
        return true
    }
}
