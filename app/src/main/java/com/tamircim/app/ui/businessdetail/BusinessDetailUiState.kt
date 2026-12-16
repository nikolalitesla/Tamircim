package com.tamircim.app.ui.businessdetail

import com.tamircim.app.data.business.BusinessDetail

/** İşletme detayından oluşturulacak randevu talebinin form alanları. */
data class AppointmentRequestForm(
    val date: String = "",
    val time: String = "",
    val note: String = ""
)

/** İşletme detay ekranının değişmez (immutable) durumu. */
data class BusinessDetailUiState(
    val businessId: String = "",
    val isConfigured: Boolean = false,
    val isSignedIn: Boolean = false,
    val isLoading: Boolean = false,
    val business: BusinessDetail? = null,
    val isNotFound: Boolean = false,
    val errorMessage: String? = null,
    val isFavorite: Boolean = false,
    val isFavoriteBusy: Boolean = false,
    val favoriteErrorMessage: String? = null,
    val favoriteInfoMessage: String? = null,
    val appointmentForm: AppointmentRequestForm = AppointmentRequestForm(),
    val isCreatingAppointment: Boolean = false,
    val appointmentErrorMessage: String? = null,
    val appointmentSuccessMessage: String? = null
) {

    /** Telefon ve e-posta yalnızca oturum açmış kullanıcılara gösterilir. */
    val showContactInfo: Boolean
        get() = isSignedIn && business?.contactVisible == true
}
