package com.tamircim.app.ui.business

import com.tamircim.app.data.business.BusinessApplication
import com.tamircim.app.data.business.BusinessApplicationStatus

/** Başvuru formundaki metin alanları. */
data class BusinessApplicationForm(
    val businessName: String = "",
    val description: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val city: String = "",
    val district: String = ""
)

/** İşletme başvurusu ekranının değişmez (immutable) durumu. */
data class BusinessApplicationUiState(
    val isConfigured: Boolean = false,
    val isSignedIn: Boolean = false,
    val isLoading: Boolean = false,
    val isSubmitting: Boolean = false,
    val applications: List<BusinessApplication> = emptyList(),
    val form: BusinessApplicationForm = BusinessApplicationForm(),
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {

    /** Kullanıcının değerlendirme bekleyen bir başvurusu var mı? */
    val hasPendingApplication: Boolean
        get() = applications.any { it.status == BusinessApplicationStatus.PENDING }
}
