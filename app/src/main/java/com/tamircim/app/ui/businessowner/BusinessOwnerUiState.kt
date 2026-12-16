package com.tamircim.app.ui.businessowner

import com.tamircim.app.data.business.ManagedBusiness
import com.tamircim.app.data.business.ServiceCategory

/** İşletme düzenleme formunun alanları. */
data class BusinessForm(
    val name: String = "",
    val description: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val city: String = "",
    val district: String = "",
    val latitude: String = "",
    val longitude: String = "",
    val categoryIds: Set<String> = emptySet()
)

/** İşletme sahibi ekranının değişmez (immutable) durumu. */
data class BusinessOwnerUiState(
    val isConfigured: Boolean = false,
    val isSignedIn: Boolean = false,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val businesses: List<ManagedBusiness> = emptyList(),
    val categories: List<ServiceCategory> = emptyList(),
    val categoriesByBusinessId: Map<String, Set<String>> = emptyMap(),
    val isCategoryDataReady: Boolean = false,
    val editingBusinessId: String? = null,
    val form: BusinessForm = BusinessForm(),
    val errorMessage: String? = null,
    val infoMessage: String? = null
)
