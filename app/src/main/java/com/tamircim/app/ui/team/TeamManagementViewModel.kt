package com.tamircim.app.ui.team

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tamircim.app.data.business.BusinessManagementRepository
import com.tamircim.app.data.business.BusinessMemberRole
import com.tamircim.app.data.business.BusinessTeamRepository
import com.tamircim.app.data.business.TeamMember
import com.tamircim.app.ui.common.toUserMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * İşletme sahibinin ekip yönetimi ekranının durumunu yönetir.
 *
 * Yalnızca kullanıcının `owner` üyeliği bulunan işletmeler seçilebilir.
 * Ekip üyeleri, bekleyen davetler ve tüm yazma işlemleri sunucu tarafında
 * sahiplik kontrolünden geçer; istemci tarafındaki kontroller savunma katmanıdır.
 */
class TeamManagementViewModel(
    private val repository: BusinessTeamRepository = BusinessManagementRepository(),
    private val testScope: CoroutineScope? = null
) : ViewModel() {

    private val workScope: CoroutineScope
        get() = testScope ?: viewModelScope

    private val _uiState = MutableStateFlow(
        TeamManagementUiState(
            isConfigured = repository.isConfigured,
            isSignedIn = repository.isSignedIn
        )
    )
    val uiState: StateFlow<TeamManagementUiState> = _uiState.asStateFlow()

    private var requestedBusinessId: String? = null

    init {
        if (repository.isConfigured) {
            workScope.launch {
                repository.observeSignedIn().collect { signedIn ->
                    if (signedIn) {
                        _uiState.update { it.copy(isSignedIn = true) }
                        loadBusinessesInternal()
                    } else {
                        _uiState.value = TeamManagementUiState(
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

    /** Seçili işletmeyi değiştirir ve yalnızca o işletmenin ekibini yükler. */
    fun selectBusiness(businessId: String) {
        val state = _uiState.value
        if (state.isActionInProgress) return
        if (state.selectedBusinessId == businessId) return
        if (state.businesses.none { it.id == businessId }) {
            showError("Bu işletmenin ekibini yönetme yetkiniz yok.")
            return
        }
        requestedBusinessId = businessId
        _uiState.update {
            it.copy(
                selectedBusinessId = businessId,
                teamMembers = emptyList(),
                pendingInvitations = emptyList(),
                isLoadingTeam = true,
                errorMessage = null,
                infoMessage = null
            )
        }
        workScope.launch { loadTeamFor(businessId) }
    }

    /** İşletmeleri, seçili ekibi ve bekleyen davetleri yeniden yükler. */
    fun refresh() {
        if (!repository.isConfigured || !_uiState.value.isSignedIn) return
        workScope.launch { loadBusinessesInternal() }
    }

    fun updateInviteEmail(value: String) {
        if (_uiState.value.isActionInProgress) return
        _uiState.update { it.copy(inviteEmail = value) }
    }

    /** Seçili işletmeye e-posta adresiyle usta daveti gönderir. */
    fun inviteMechanic() {
        val state = _uiState.value
        if (!state.isSignedIn) {
            showError("Bu işlem için giriş yapmalısınız.")
            return
        }
        if (state.isActionInProgress) return
        val businessId = state.selectedBusinessId
        if (businessId == null || state.businesses.none { it.id == businessId }) {
            showError("Önce yönetmek istediğiniz işletmeyi seçin.")
            return
        }
        val validationError = validateInviteEmail(state.inviteEmail)
        if (validationError != null) {
            showError(validationError)
            return
        }
        val email = state.inviteEmail.trim()

        workScope.launch {
            _uiState.update {
                it.copy(isActionInProgress = true, errorMessage = null, infoMessage = null)
            }
            repository.inviteMechanicByEmail(businessId, email)
                .onSuccess {
                    if (!_uiState.value.isSignedIn) return@onSuccess
                    val pendingResult = repository.getPendingInvitations(businessId)
                    if (!_uiState.value.isSignedIn) return@onSuccess
                    if (pendingResult.isSuccess) {
                        _uiState.update { current ->
                            if (current.selectedBusinessId != businessId) {
                                current.copy(isActionInProgress = false)
                            } else {
                                current.copy(
                                    isActionInProgress = false,
                                    inviteEmail = "",
                                    pendingInvitations = pendingResult.getOrDefault(emptyList()),
                                    errorMessage = null,
                                    infoMessage = "Usta daveti gönderildi."
                                )
                            }
                        }
                    } else {
                        _uiState.update { current ->
                            current.copy(
                                isActionInProgress = false,
                                inviteEmail = if (current.selectedBusinessId == businessId) {
                                    ""
                                } else {
                                    current.inviteEmail
                                },
                                errorMessage = pendingResult.exceptionOrNull().toUserMessage(
                                    "Davet gönderildi ancak davet listesi yenilenemedi. " +
                                        "Lütfen ekranı yenileyin."
                                ),
                                infoMessage = null
                            )
                        }
                    }
                }
                .onFailure { throwable ->
                    if (!_uiState.value.isSignedIn) return@onFailure
                    _uiState.update {
                        it.copy(
                            isActionInProgress = false,
                            errorMessage = throwable.toUserMessage(
                                "Davet gönderilemedi. Lütfen tekrar deneyin."
                            ),
                            infoMessage = null
                        )
                    }
                }
        }
    }

    /** Seçili işletmenin bekleyen bir davetini iptal eder. */
    fun cancelInvitation(invitationId: String) {
        val state = _uiState.value
        if (!state.isSignedIn) {
            showError("Bu işlem için giriş yapmalısınız.")
            return
        }
        if (state.isActionInProgress) return
        val selectedBusinessId = state.selectedBusinessId
        val invitation = state.pendingInvitations.firstOrNull { it.id == invitationId }
        if (
            selectedBusinessId == null ||
            invitation == null ||
            invitation.businessId != selectedBusinessId
        ) {
            showError("Bu davet üzerinde işlem yapma yetkiniz yok.")
            return
        }

        workScope.launch {
            _uiState.update {
                it.copy(isActionInProgress = true, errorMessage = null, infoMessage = null)
            }
            repository.cancelInvitation(invitationId)
                .onSuccess {
                    if (!_uiState.value.isSignedIn) return@onSuccess
                    _uiState.update { current ->
                        current.copy(
                            isActionInProgress = false,
                            pendingInvitations = current.pendingInvitations.filterNot {
                                it.id == invitationId
                            },
                            errorMessage = null,
                            infoMessage = "Davet iptal edildi."
                        )
                    }
                }
                .onFailure { throwable ->
                    if (!_uiState.value.isSignedIn) return@onFailure
                    _uiState.update {
                        it.copy(
                            isActionInProgress = false,
                            errorMessage = throwable.toUserMessage(
                                "Davet iptal edilemedi. Lütfen tekrar deneyin."
                            ),
                            infoMessage = null
                        )
                    }
                }
        }
    }

    /** Seçili işletmedeki usta üyeliğini sonlandırır. İşletme sahibi çıkarılamaz. */
    fun removeMechanic(member: TeamMember) {
        val state = _uiState.value
        if (!state.isSignedIn) {
            showError("Bu işlem için giriş yapmalısınız.")
            return
        }
        if (state.isActionInProgress) return
        if (
            member.role != BusinessMemberRole.MECHANIC ||
            !canRemoveTeamMember(member)
        ) {
            showError("İşletme sahibi ekipten çıkarılamaz.")
            return
        }
        val businessId = state.selectedBusinessId
        if (
            businessId == null ||
            state.businesses.none { it.id == businessId } ||
            state.teamMembers.none { it.userId == member.userId && it.role == member.role }
        ) {
            showError("Bu üye üzerinde işlem yapma yetkiniz yok.")
            return
        }

        workScope.launch {
            _uiState.update {
                it.copy(isActionInProgress = true, errorMessage = null, infoMessage = null)
            }
            repository.removeMechanic(businessId, member.userId)
                .onSuccess {
                    if (!_uiState.value.isSignedIn) return@onSuccess
                    _uiState.update { current ->
                        current.copy(
                            isActionInProgress = false,
                            teamMembers = current.teamMembers.filterNot {
                                it.userId == member.userId
                            },
                            errorMessage = null,
                            infoMessage = "Usta ekipten çıkarıldı."
                        )
                    }
                }
                .onFailure { throwable ->
                    if (!_uiState.value.isSignedIn) return@onFailure
                    _uiState.update {
                        it.copy(
                            isActionInProgress = false,
                            errorMessage = throwable.toUserMessage(
                                "Üyelik sonlandırılamadı. Lütfen tekrar deneyin."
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

        _uiState.update {
            it.copy(
                isLoading = false,
                businesses = businesses,
                selectedBusinessId = target?.id,
                teamMembers = emptyList(),
                pendingInvitations = emptyList(),
                isLoadingTeam = target != null,
                errorMessage = null
            )
        }

        if (target != null) {
            loadTeamFor(target.id)
        }
    }

    private suspend fun loadTeamFor(businessId: String) {
        if (
            !_uiState.value.isSignedIn ||
            _uiState.value.selectedBusinessId != businessId
        ) {
            return
        }
        _uiState.update { it.copy(isLoadingTeam = true, errorMessage = null) }

        val teamResult = repository.getTeamMembers(businessId)
        if (
            !_uiState.value.isSignedIn ||
            _uiState.value.selectedBusinessId != businessId
        ) {
            return
        }
        if (teamResult.isFailure) {
            _uiState.update { current ->
                if (current.selectedBusinessId != businessId) {
                    current
                } else {
                    current.copy(
                        isLoadingTeam = false,
                        errorMessage = teamResult.exceptionOrNull().toUserMessage(
                            "Ekip üyeleri yüklenemedi. Lütfen tekrar deneyin."
                        )
                    )
                }
            }
            return
        }

        val pendingResult = repository.getPendingInvitations(businessId)
        if (
            !_uiState.value.isSignedIn ||
            _uiState.value.selectedBusinessId != businessId
        ) {
            return
        }
        if (pendingResult.isFailure) {
            _uiState.update { current ->
                if (current.selectedBusinessId != businessId) {
                    current
                } else {
                    current.copy(
                        isLoadingTeam = false,
                        teamMembers = teamResult.getOrDefault(emptyList()),
                        errorMessage = pendingResult.exceptionOrNull().toUserMessage(
                            "Bekleyen davetler yüklenemedi. Lütfen tekrar deneyin."
                        )
                    )
                }
            }
            return
        }

        _uiState.update { current ->
            if (current.selectedBusinessId != businessId) {
                current
            } else {
                current.copy(
                    isLoadingTeam = false,
                    teamMembers = teamResult.getOrDefault(emptyList()),
                    pendingInvitations = pendingResult.getOrDefault(emptyList()),
                    errorMessage = null
                )
            }
        }
    }

    private fun showError(message: String) {
        _uiState.update { it.copy(errorMessage = message, infoMessage = null) }
    }

    companion object {
        /** Compose `viewModel()` için açık fabrika; yansıma ile kurulum yapılmaz. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { TeamManagementViewModel() }
        }
    }
}
