package com.tamircim.app.ui.appointmentmanagement

import com.tamircim.app.data.business.BusinessAppointment
import com.tamircim.app.data.business.ManagedBusiness

/** İşletme sahibinin randevu yönetimi ekranının değişmez (immutable) durumu. */
data class BusinessAppointmentsUiState(
    val isConfigured: Boolean = false,
    val isSignedIn: Boolean = false,
    val isLoading: Boolean = false,
    val isLoadingAppointments: Boolean = false,
    val isActionInProgress: Boolean = false,
    val activeActionAppointmentId: String? = null,
    val businesses: List<ManagedBusiness> = emptyList(),
    val selectedBusinessId: String? = null,
    val appointments: List<BusinessAppointment> = emptyList(),
    val statusFilter: String? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {

    val selectedBusiness: ManagedBusiness?
        get() = businesses.firstOrNull { it.id == selectedBusinessId }

    /** Durum filtresine göre gösterilecek randevular; filtre yoksa tümü. */
    val filteredAppointments: List<BusinessAppointment>
        get() = statusFilter?.let { filter ->
            appointments.filter { appointment -> appointment.status == filter }
        } ?: appointments
}

internal fun customerDisplayName(appointment: BusinessAppointment): String =
    appointment.customerFullName?.trim()?.takeIf { it.isNotEmpty() } ?: "Müşteri"
