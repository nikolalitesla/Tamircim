package com.tamircim.app.ui.appointments

import com.tamircim.app.data.business.CustomerAppointment

/** Müşterinin "Randevularım" ekranının değişmez (immutable) durumu. */
data class AppointmentsUiState(
    val isConfigured: Boolean = false,
    val isSignedIn: Boolean = false,
    val isLoading: Boolean = false,
    val appointments: List<CustomerAppointment> = emptyList(),
    val cancellingIds: Set<String> = emptySet(),
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {

    /** Liste yüklendi ve gösterilecek randevu yok mu? */
    val isEmpty: Boolean
        get() = isConfigured &&
            isSignedIn &&
            !isLoading &&
            errorMessage == null &&
            appointments.isEmpty()
}
