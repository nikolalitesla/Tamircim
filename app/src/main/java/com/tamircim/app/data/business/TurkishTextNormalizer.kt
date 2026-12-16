package com.tamircim.app.data.business

/**
 * Arama için Türkçe karakterleri sadeleştirir.
 *
 * Veritabanındaki `normalize_search_text` fonksiyonuyla aynı kuralı uygular:
 * I/İ ve ı/i farkları ile ç, ğ, ö, ş, ü aksanları arama sırasında eşleşir.
 * Böylece "İSTANBUL", "istanbul" ve "Istanbul" aynı sonucu verir.
 */
object TurkishTextNormalizer {

    private const val FOLD_FROM = "ÇĞİÖŞÜIçğıöşü"
    private const val FOLD_TO = "cgiosuicgiosu"

    fun normalize(value: String): String = buildString(value.length) {
        value.forEach { character ->
            val index = FOLD_FROM.indexOf(character)
            append(if (index >= 0) FOLD_TO[index] else character.lowercaseChar())
        }
    }
}
