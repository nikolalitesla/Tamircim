package com.tamircim.app.ui.home

import com.tamircim.app.data.business.BusinessSummary

/** Ana sayfa (keşif) ekranının değişmez (immutable) durumu. */
data class HomeUiState(
    val isLoading: Boolean = false,
    val businesses: List<BusinessSummary> = emptyList(),
    val errorMessage: String? = null,
    val isConfigured: Boolean = false
)
