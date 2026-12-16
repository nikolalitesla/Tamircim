package com.tamircim.app.data.business

/** `search_public_businesses` RPC'sine gönderilecek temizlenmiş parametreler. */
internal data class BusinessSearchParameters(
    val query: String?,
    val categoryIds: List<String>
)

/**
 * Arama metnini Türkçe kurallarla normalize eder, boş aramayı `null` yapar
 * ve kategori kimliklerini tekilleştirip sabit sıraya koyar.
 */
internal fun buildBusinessSearchParameters(
    rawQuery: String?,
    categoryIds: Set<String>
): BusinessSearchParameters {
    val normalizedQuery = rawQuery
        ?.let { TurkishTextNormalizer.normalize(it).trim() }
        ?.takeIf { it.isNotEmpty() }

    val normalizedCategoryIds = categoryIds
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .sorted()
        .toList()

    return BusinessSearchParameters(
        query = normalizedQuery,
        categoryIds = normalizedCategoryIds
    )
}
