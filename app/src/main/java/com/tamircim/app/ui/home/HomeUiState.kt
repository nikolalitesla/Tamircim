package com.tamircim.app.ui.home

import com.tamircim.app.data.business.BusinessSummary
import com.tamircim.app.data.business.ServiceCategory

/** Ana sayfa (keşif) ekranının değişmez (immutable) durumu. */
data class HomeUiState(
    val isLoading: Boolean = false,
    val businesses: List<BusinessSummary> = emptyList(),
    val categories: List<ServiceCategory> = emptyList(),
    val searchQuery: String = "",
    val selectedCategoryIds: Set<String> = emptySet(),
    val errorMessage: String? = null,
    val isConfigured: Boolean = false,
    val isSignedIn: Boolean = false,
    val favoriteBusinessIds: Set<String> = emptySet(),
    val favoriteInProgressIds: Set<String> = emptySet(),
    val favoriteErrorMessage: String? = null,
    val favoriteInfoMessage: String? = null
) {

    /** Arama veya kategori filtresi etkin mi? */
    val hasActiveFilters: Boolean
        get() = searchQuery.isNotBlank() || selectedCategoryIds.isNotEmpty()
}
