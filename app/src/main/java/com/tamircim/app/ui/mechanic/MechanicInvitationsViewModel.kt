package com.tamircim.app.ui.mechanic

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tamircim.app.data.business.MechanicRepository
import com.tamircim.app.data.business.SupabaseMechanicRepository
import com.tamircim.app.ui.common.toUserMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Kullanıcıya gelen bekleyen usta davetlerinin durumunu yönetir.
 *
 * Davetleri yalnızca davet edilen kullanıcı görebilir ve yanıtlayabilir;
 * kabul/red sunucudaki güvenli RPC üzerinden yapılır.
 */
class MechanicInvitationsViewModel(
    private val repository: MechanicRepository = SupabaseMechanicRepository(),
    private val testScope: CoroutineScope? = null
) : ViewModel() {

    private val workScope: CoroutineScope
        get() = testScope ?: viewModelScope

    private val _uiState = MutableStateFlow(
        MechanicInvitationsUiState(
            isConfigured = repository.isConfigured,
            isSignedIn = repository.isSignedIn
        )
    )
    val uiState: StateFlow<MechanicInvitationsUiState> = _uiState.asStateFlow()

    init {
        if (repository.isConfigured) {
            workScope.launch {
                repository.observeSignedIn().collect { signedIn ->
                    if (signedIn) {
                        _uiState.update { it.copy(isSignedIn = true) }
                        loadInvitationsInternal()
                    } else {
                        _uiState.value = MechanicInvitationsUiState(
                            isConfigured = repository.isConfigured
                        )
                    }
                }
            }
        }
    }

    fun refresh() {
        if (!repository.isConfigured || !_uiState.value.isSignedIn) return
        workScope.launch { loadInvitationsInternal() }
    }

    /** Daveti kabul veya red eder; başarılı yanıttan sonra listeden kaldırır. */
    fun respond(invitationId: String, accept: Boolean) {
        val state = _uiState.value
        if (!state.isSignedIn) {
            showError("Bu işlem için giriş yapmalısınız.")
            return
        }
        if (state.isResponding) return
        if (state.invitations.none { it.id == invitationId }) {
            showError("Bu davet artık bekleyen davetler arasında bulunmuyor.")
            return
        }

        workScope.launch {
            _uiState.update {
                it.copy(
                    respondingInvitationId = invitationId,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            repository.respondToInvitation(invitationId, accept)
                .onSuccess {
                    if (!_uiState.value.isSignedIn) return@onSuccess
                    _uiState.update { current ->
                        current.copy(
                            respondingInvitationId = null,
                            invitations = current.invitations.filterNot {
                                it.id == invitationId
                            },
                            errorMessage = null,
                            infoMessage = if (accept) {
                                "Davet kabul edildi. Artık işletmenin ekibindesiniz."
                            } else {
                                "Davet reddedildi."
                            }
                        )
                    }
                }
                .onFailure { throwable ->
                    if (!_uiState.value.isSignedIn) return@onFailure
                    _uiState.update {
                        it.copy(
                            respondingInvitationId = null,
                            errorMessage = throwable.toUserMessage(
                                "Davet yanıtlanamadı. Lütfen tekrar deneyin."
                            ),
                            infoMessage = null
                        )
                    }
                }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    private suspend fun loadInvitationsInternal() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        val result = repository.getPendingInvitations()
        if (!_uiState.value.isSignedIn) return
        result.onSuccess { invitations ->
            _uiState.update {
                it.copy(
                    isLoading = false,
                    invitations = invitations,
                    errorMessage = null
                )
            }
        }.onFailure { throwable ->
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = throwable.toUserMessage(
                        "Davetler yüklenemedi. Lütfen tekrar deneyin."
                    )
                )
            }
        }
    }

    private fun showError(message: String) {
        _uiState.update { it.copy(errorMessage = message, infoMessage = null) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { MechanicInvitationsViewModel() }
        }
    }
}
