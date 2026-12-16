package com.tamircim.app.data.business

/** Kategori seçimini değiştirir; seçiliyse çıkarır, değilse ekler. */
internal fun toggleCategorySelection(
    selectedCategoryIds: Set<String>,
    categoryId: String
): Set<String> = if (categoryId in selectedCategoryIds) {
    selectedCategoryIds - categoryId
} else {
    selectedCategoryIds + categoryId
}
