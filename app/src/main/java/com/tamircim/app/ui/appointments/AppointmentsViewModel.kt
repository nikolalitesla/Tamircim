package com.tamircim.app.ui.appointments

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
 * Müşterinin kendi randevularını listelediği ve bekleyen randevusunu iptal
 * ettiği ekranın durumunu yönetir.
 *
 * Oturum kapanınca önceki kullanıcıya ait randevular bellekten temizlenir.
 * İptal işlemi yalnızca hâlâ `pending` durumundaki randevular için çağrılır
 * ve aynı randevu için eşzamanlı tekrar istekleri engellenir.
 */
class AppointmentsViewModel(
    private val repository: AppointmentRepository = SupabaseAppointmentRepository(),
    private val testScope: CoroutineScope? = null
) : ViewModel() {

    private val workScope: CoroutineScope
        get() = testScope ?: viewModelScope

    private val _uiState = MutableStateFlow(
        AppointmentsUiState(
            isConfigured = repository.isConfigured,
            isSignedIn = repository.isSignedIn
        )
    )
    val uiState: StateFlow<AppointmentsUiState> = _uiState.asStateFlow()

    init {
        if (repository.isConfigured) {
            workScope.launch {
                repository.observeSignedIn().collect { signedIn ->
                    if (signedIn) {
                        _uiState.update { it.copy(isSignedIn = true) }
                        loadAppointmentsInternal()
                    } else {
                        _uiState.value = AppointmentsUiState(
                            isConfigured = repository.isConfigured
                        )
                    }
                }
            }
        }
    }

    /** Randevu listesini yeniden yükler (ör. hata sonrası "Tekrar Dene"). */
    fun refresh() {
        if (!repository.isConfigured || !_uiState.value.isSignedIn) return
        workScope.launch { loadAppointmentsInternal() }
    }

    /** Bekleyen bir randevuyu iptal eder. */
    fun cancelAppointment(appointmentId: String) {
        val state = _uiState.value
        if (!state.isSignedIn) {
            _uiState.update {
                it.copy(
                    errorMessage = "Bu işlem için giriş yapmalısınız.",
                    infoMessage = null
                )
            }
            return
        }
        if (appointmentId in state.cancellingIds) return
        val appointment = state.appointments.firstOrNull { it.id == appointmentId }
        if (appointment == null) {
            _uiState.update {
                it.copy(
                    errorMessage = "Randevu bulunamadı.",
                    infoMessage = null
                )
            }
            return
        }
        if (!AppointmentStatus.canCustomerCancel(appointment.status)) {
            _uiState.update {
                it.copy(
                    errorMessage = "Yalnızca onay bekleyen randevular iptal edilebilir.",
                    infoMessage = null
                )
            }
            return
        }

        workScope.launch {
            _uiState.update {
                it.copy(
                    cancellingIds = it.cancellingIds + appointmentId,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            repository.cancelAppointment(appointmentId)
                .onSuccess {
                    if (!_uiState.value.isSignedIn) return@onSuccess
                    _uiState.update { current ->
                        current.copy(
                            cancellingIds = current.cancellingIds - appointmentId,
                            appointments = current.appointments.map { item ->
                                if (item.id == appointmentId) {
                                    item.copy(status = AppointmentStatus.CANCELLED)
                                } else {
                                    item
                                }
                            },
                            errorMessage = null,
                            infoMessage = "Randevu iptal edildi."
                        )
                    }
                }
                .onFailure { throwable ->
                    if (!_uiState.value.isSignedIn) return@onFailure
                    _uiState.update { current ->
                        current.copy(
                            cancellingIds = current.cancellingIds - appointmentId,
                            errorMessage = throwable.toUserMessage(
                                "Randevu iptal edilemedi. Lütfen tekrar deneyin."
                            ),
                            infoMessage = null
                        )
                    }
                }
        }
    }

    /** Hata ve bilgi mesajlarını temizler. */
    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    private suspend fun loadAppointmentsInternal() {
        _uiState.update {
            it.copy(isLoading = true, errorMessage = null, infoMessage = null)
        }
        val result = repository.getMyAppointments()
        if (!_uiState.value.isSignedIn) return
        result
            .onSuccess { appointments ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        appointments = appointments,
                        errorMessage = null
                    )
                }
            }
            .onFailure { throwable ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = throwable.toUserMessage(
                            "Randevularınız yüklenemedi. Lütfen tekrar deneyin."
                        )
                    )
                }
            }
    }

    companion object {
        /** Compose `viewModel()` için açık fabrika; yansıma ile kurulum yapılmaz. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { AppointmentsViewModel() }
        }
    }
}
