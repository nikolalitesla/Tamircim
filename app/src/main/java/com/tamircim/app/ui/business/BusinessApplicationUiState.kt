package com.tamircim.app.ui.business

import com.tamircim.app.data.business.BusinessApplication
import com.tamircim.app.data.business.BusinessApplicationDocument
import com.tamircim.app.data.business.BusinessApplicationDocumentUpload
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
    val isAuthResolved: Boolean = false,
    val isLoading: Boolean = false,
    val isSubmitting: Boolean = false,
    val isDocumentActionInProgress: Boolean = false,
    val activeApplicationId: String? = null,
    val applications: List<BusinessApplication> = emptyList(),
    val documents: List<BusinessApplicationDocument> = emptyList(),
    val selectedDocuments: List<BusinessApplicationDocumentUpload> = emptyList(),
    val selectedResubmitDocuments: Map<String, List<BusinessApplicationDocumentUpload>> = emptyMap(),
    val form: BusinessApplicationForm = BusinessApplicationForm(),
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {

    /** Kullanıcının sonuçlanmamış (açık) bir başvurusu var mı? */
    val hasOpenApplication: Boolean
        get() = applications.any { BusinessApplicationStatus.isOpen(it.status) }

    /** Kullanıcının onaylanmış bir işletme başvurusu var mı? */
    val hasApprovedApplication: Boolean
        get() = applications.any { it.status == BusinessApplicationStatus.APPROVED }

    /** Kullanıcı yeni bir başvuru formu doldurabilir mi? */
    val canCreateNewApplication: Boolean
        get() = !hasOpenApplication && !hasApprovedApplication

    /** Bir başvuruya ait yüklenmiş belgeler. */
    fun documentsFor(applicationId: String): List<BusinessApplicationDocument> =
        documents.filter { it.applicationId == applicationId }

    /** Bir başvuru için seçilmiş, henüz yüklenmemiş belgeler. */
    fun resubmitDocumentsFor(applicationId: String): List<BusinessApplicationDocumentUpload> =
        selectedResubmitDocuments[applicationId].orEmpty()
}
