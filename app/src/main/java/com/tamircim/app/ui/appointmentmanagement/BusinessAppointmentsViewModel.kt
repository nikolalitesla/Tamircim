package com.tamircim.app.ui.appointmentmanagement

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tamircim.app.data.business.AppointmentRepository
import com.tamircim.app.data.business.AppointmentStatus
import com.tamircim.app.data.business.SupabaseAppointmentRepository
import com.tamircim.app.ui.common.toUserMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * İşletme sahibinin randevu yönetimi ekranının durumunu yönetir.
 *
 * Yalnızca kullanıcının `owner` üyeliği bulunan işletmeler seçilebilir.
 * Randevu listesi ve tüm durum değişiklikleri sunucuda sahiplik kontrolünden
 * geçer; istemci kontrolleri ek savunma katmanıdır. Oturum kapanınca tüm
 * işletme/randevu verileri bellekten temizlenir.
 */
class BusinessAppointmentsViewModel(
    private val repository: AppointmentRepository = SupabaseAppointmentRepository(),
    private val testScope: CoroutineScope? = null
) : ViewModel() {

    private val workScope: CoroutineScope
        get() = testScope ?: viewModelScope

    private val _uiState = MutableStateFlow(
        BusinessAppointmentsUiState(
            isConfigured = repository.isConfigured,
            isSignedIn = repository.isSignedIn
        )
    )
    val uiState: StateFlow<BusinessAppointmentsUiState> = _uiState.asStateFlow()

    private var requestedBusinessId: String? = null

    init {
        if (repository.isConfigured) {
            workScope.launch {
                repository.observeSignedIn().collect { signedIn ->
                    if (signedIn) {
                        _uiState.update { it.copy(isSignedIn = true) }
                        loadBusinessesInternal()
                    } else {
                        _uiState.value = BusinessAppointmentsUiState(
                            isConfigured = repository.isConfigured
                        )
                    }
                }
            }
        }
    }

    /** İşletme yönetimi ekranından belirli bir işletmeyle açılmak istendiğinde kullanılır. */
    fun preferBusiness(businessId: String?) {
        if (businessId == null) return
        requestedBusinessId = businessId
        val state = _uiState.value
        val exists = state.businesses.any { it.id == businessId }
        if (exists && state.selectedBusinessId != businessId) {
            selectBusiness(businessId)
        }
    }

    /** Seçili işletmeyi değiştirir ve yalnızca o işletmenin randevularını yükler. */
    fun selectBusiness(businessId: String) {
        val state = _uiState.value
        if (state.isActionInProgress) return
        if (state.selectedBusinessId == businessId) return
        if (state.businesses.none { it.id == businessId }) {
            showError("Bu işletmenin randevularını yönetme yetkiniz yok.")
            return
        }
        requestedBusinessId = businessId
        _uiState.update {
            it.copy(
                selectedBusinessId = businessId,
                appointments = emptyList(),
                statusFilter = null,
                isLoadingAppointments = true,
                errorMessage = null,
                infoMessage = null
            )
        }
        workScope.launch { loadAppointmentsFor(businessId) }
    }

    /** Duruma göre yerel listeyi filtreler. */
    fun selectStatusFilter(status: String?) {
        _uiState.update { it.copy(statusFilter = status) }
    }

    /** İşletmeleri, seçili işletmeyi ve randevularını yeniden yükler. */
    fun refresh() {
        val state = _uiState.value
        if (!repository.isConfigured || !state.isSignedIn || state.isActionInProgress) return
        workScope.launch { loadBusinessesInternal() }
    }

    /** Bekleyen randevuyu onaylar. */
    fun approveAppointment(appointmentId: String) {
        performStatusAction(
            appointmentId = appointmentId,
            canPerform = AppointmentStatus::canOwnerReview,
            invalidStatusMessage = "Yalnızca onay bekleyen randevular onaylanabilir.",
            newStatus = AppointmentStatus.APPROVED,
            successMessage = "Randevu onaylandı.",
            failureFallback = "Randevu onaylanamadı. Lütfen tekrar deneyin.",
            action = { repository.approveAppointment(it) }
        )
    }

    /** Bekleyen randevuyu reddeder. */
    fun rejectAppointment(appointmentId: String) {
        performStatusAction(
            appointmentId = appointmentId,
            canPerform = AppointmentStatus::canOwnerReview,
            invalidStatusMessage = "Yalnızca onay bekleyen randevular reddedilebilir.",
            newStatus = AppointmentStatus.REJECTED,
            successMessage = "Randevu reddedildi.",
            failureFallback = "Randevu reddedilemedi. Lütfen tekrar deneyin.",
            action = { repository.rejectAppointment(it) }
        )
    }

    /** Onaylanmış randevuyu tamamlandı olarak işaretler. */
    fun completeAppointment(appointmentId: String) {
        performStatusAction(
            appointmentId = appointmentId,
            canPerform = AppointmentStatus::canOwnerComplete,
            invalidStatusMessage = "Yalnızca onaylanmış randevular tamamlanabilir.",
            newStatus = AppointmentStatus.COMPLETED,
            successMessage = "Randevu tamamlandı olarak işaretlendi.",
            failureFallback = "Randevu tamamlanamadı. Lütfen tekrar deneyin.",
            action = { repository.completeAppointment(it) }
        )
    }

    /** Hata ve bilgi mesajlarını temizler. */
    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    private fun performStatusAction(
        appointmentId: String,
        canPerform: (String) -> Boolean,
        invalidStatusMessage: String,
        newStatus: String,
        successMessage: String,
        failureFallback: String,
        action: suspend (String) -> Result<Unit>
    ) {
        val state = _uiState.value
        if (!state.isSignedIn) {
            showError("Bu işlem için giriş yapmalısınız.")
            return
        }
        if (state.isActionInProgress) return
        val selectedBusinessId = state.selectedBusinessId
        val appointment = state.appointments.firstOrNull { it.id == appointmentId }
        if (
            selectedBusinessId == null ||
            appointment == null ||
            appointment.businessId != selectedBusinessId
        ) {
            showError("Bu randevu üzerinde işlem yapma yetkiniz yok.")
            return
        }
        if (!canPerform(appointment.status)) {
            showError(invalidStatusMessage)
            return
        }

        workScope.launch {
            _uiState.update {
                it.copy(
                    isActionInProgress = true,
                    activeActionAppointmentId = appointmentId,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            action(appointmentId)
                .onSuccess {
                    if (!_uiState.value.isSignedIn) return@onSuccess
                    _uiState.update { current ->
                        current.copy(
                            isActionInProgress = false,
                            activeActionAppointmentId = null,
                            appointments = current.appointments.map { item ->
                                if (item.id == appointmentId) {
                                    item.copy(status = newStatus)
                                } else {
                                    item
                                }
                            },
                            errorMessage = null,
                            infoMessage = successMessage
                        )
                    }
                }
                .onFailure { throwable ->
                    if (!_uiState.value.isSignedIn) return@onFailure
                    _uiState.update { current ->
                        current.copy(
                            isActionInProgress = false,
                            activeActionAppointmentId = null,
                            errorMessage = throwable.toUserMessage(failureFallback),
                            infoMessage = null
                        )
                    }
                }
        }
    }

    private suspend fun loadBusinessesInternal() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        val result = repository.getOwnedBusinesses()
        if (!_uiState.value.isSignedIn) return
        if (result.isFailure) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = result.exceptionOrNull().toUserMessage(
                        "İşletmeler yüklenemedi. Lütfen tekrar deneyin."
                    )
                )
            }
            return
        }

        val businesses = result.getOrDefault(emptyList())
        val current = _uiState.value
        val target = businesses.firstOrNull { it.id == requestedBusinessId }
            ?: businesses.firstOrNull { it.id == current.selectedBusinessId }
            ?: businesses.firstOrNull()
        val keepFilter = if (target?.id == current.selectedBusinessId) {
            current.statusFilter
        } else {
            null
        }

        _uiState.update {
            it.copy(
                isLoading = false,
                businesses = businesses,
                selectedBusinessId = target?.id,
                appointments = emptyList(),
                statusFilter = keepFilter,
                isLoadingAppointments = target != null,
                errorMessage = null
            )
        }

        if (target != null) {
            loadAppointmentsFor(target.id)
        }
    }

    private suspend fun loadAppointmentsFor(businessId: String) {
        if (
            !_uiState.value.isSignedIn ||
            _uiState.value.selectedBusinessId != businessId
        ) {
            return
        }
        _uiState.update {
            it.copy(isLoadingAppointments = true, errorMessage = null)
        }

        val result = repository.getBusinessAppointments(businessId)
        if (
            !_uiState.value.isSignedIn ||
            _uiState.value.selectedBusinessId != businessId
        ) {
            return
        }
        result
            .onSuccess { appointments ->
                _uiState.update { current ->
                    if (current.selectedBusinessId != businessId) {
                        current
                    } else {
                        current.copy(
                            isLoadingAppointments = false,
                            appointments = appointments,
                            errorMessage = null
                        )
                    }
                }
            }
            .onFailure { throwable ->
                _uiState.update { current ->
                    if (current.selectedBusinessId != businessId) {
                        current
                    } else {
                        current.copy(
                            isLoadingAppointments = false,
                            errorMessage = throwable.toUserMessage(
                                "Randevular yüklenemedi. Lütfen tekrar deneyin."
                            )
                        )
                    }
                }
            }
    }

    private fun showError(message: String) {
        _uiState.update { it.copy(errorMessage = message, infoMessage = null) }
    }

    companion object {
        private val STATUS_FILTER = "status"

        /** Compose `viewModel()` için açık fabrika; yansıma ile kurulum yapılmaz. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { BusinessAppointmentsViewModel() }
        }
    }
}
