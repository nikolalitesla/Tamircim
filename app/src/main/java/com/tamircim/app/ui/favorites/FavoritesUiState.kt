package com.tamircim.app.ui.favorites

import com.tamircim.app.data.business.BusinessSummary

/** Favoriler ekranının değişmez (immutable) durumu. */
data class FavoritesUiState(
    val isConfigured: Boolean = false,
    val isSignedIn: Boolean = false,
    val isLoading: Boolean = false,
    val favorites: List<BusinessSummary> = emptyList(),
    val removingBusinessIds: Set<String> = emptySet(),
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {

    /** Liste yüklendi ve gösterilecek favori yok mu? */
    val isEmpty: Boolean
        get() = isConfigured &&
            isSignedIn &&
            !isLoading &&
            errorMessage == null &&
            favorites.isEmpty()
}
