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
 * Ustanın kendi profilini düzenlemesi ve bağlı işletmelerini görmesi için
 * ekran durumunu yönetir.
 *
 * Yalnızca oturumdaki kullanıcının profili okunur/yazılır; başka kullanıcı
 * veya işletme verisi istemez. Sunucu RLS'i de yalnızca kendi kaydına izin verir.
 */
class MechanicProfileViewModel(
    private val repository: MechanicRepository = SupabaseMechanicRepository(),
    private val testScope: CoroutineScope? = null
) : ViewModel() {

    private val workScope: CoroutineScope
        get() = testScope ?: viewModelScope

    private val _uiState = MutableStateFlow(
        MechanicProfileUiState(
            isConfigured = repository.isConfigured,
            isSignedIn = repository.isSignedIn
        )
    )
    val uiState: StateFlow<MechanicProfileUiState> = _uiState.asStateFlow()

    // Kullanıcının henüz kaydetmediği form düzenlemeleri, ekrana geri
    // dönüldüğünde sunucu değerleriyle ezilmez.
    private var hasUnsavedEdits = false

    init {
        if (repository.isConfigured) {
            workScope.launch {
                repository.observeSignedIn().collect { signedIn ->
                    if (signedIn) {
                        _uiState.update {
                            it.copy(
                                isSignedIn = true,
                                userId = repository.currentUserId
                            )
                        }
                        loadProfileInternal()
                    } else {
                        hasUnsavedEdits = false
                        _uiState.value = MechanicProfileUiState(
                            isConfigured = repository.isConfigured
                        )
                    }
                }
            }
        }
    }

    fun refresh() {
        if (!repository.isConfigured || !_uiState.value.isSignedIn) return
        workScope.launch { loadProfileInternal() }
    }

    fun updateFullName(value: String) {
        if (_uiState.value.isSaving) return
        hasUnsavedEdits = true
        _uiState.update { it.copy(fullName = value) }
    }

    fun updateBio(value: String) {
        if (_uiState.value.isSaving) return
        hasUnsavedEdits = true
        _uiState.update { it.copy(bio = value) }
    }

    fun updateExperienceYears(value: String) {
        if (_uiState.value.isSaving) return
        hasUnsavedEdits = true
        _uiState.update { it.copy(experienceYears = value) }
    }

    fun updateSpecialtiesText(value: String) {
        if (_uiState.value.isSaving) return
        hasUnsavedEdits = true
        _uiState.update { it.copy(specialtiesText = value) }
    }

    fun save() {
        val state = _uiState.value
        if (!state.isSignedIn) {
            showError("Bu işlem için giriş yapmalısınız.")
            return
        }
        if (state.isSaving) return

        when (
            val validation = validateMechanicProfileForm(
                fullName = state.fullName,
                bio = state.bio,
                experienceYearsText = state.experienceYears,
                specialtiesText = state.specialtiesText
            )
        ) {
            is MechanicProfileValidation.Invalid -> {
                showError(validation.message)
                return
            }

            is MechanicProfileValidation.Valid -> {
                val update = validation.update
                workScope.launch {
                    _uiState.update {
                        it.copy(isSaving = true, errorMessage = null, infoMessage = null)
                    }
                    repository.saveMechanicProfile(update)
                        .onSuccess {
                            if (!_uiState.value.isSignedIn) return@onSuccess
                            hasUnsavedEdits = false
                            _uiState.update {
                                it.copy(
                                    isSaving = false,
                                    fullName = update.fullName,
                                    bio = update.bio.orEmpty(),
                                    experienceYears = update.experienceYears?.toString().orEmpty(),
                                    specialtiesText = update.specialties.joinToString(", "),
                                    errorMessage = null,
                                    infoMessage = "Usta profiliniz güncellendi."
                                )
                            }
                        }
                        .onFailure { throwable ->
                            if (!_uiState.value.isSignedIn) return@onFailure
                            _uiState.update {
                                it.copy(
                                    isSaving = false,
                                    errorMessage = throwable.toUserMessage(
                                        "Usta profiliniz kaydedilemedi. Lütfen tekrar deneyin."
                                    ),
                                    infoMessage = null
                                )
                            }
                        }
                }
            }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    private suspend fun loadProfileInternal() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        val profileResult = repository.getMechanicProfile()
        if (!_uiState.value.isSignedIn) return
        val businessesResult = repository.getLinkedBusinesses()
        if (!_uiState.value.isSignedIn) return

        val profile = profileResult.getOrNull()
        val profileError = if (profileResult.isFailure) {
            profileResult.exceptionOrNull().toUserMessage(
                "Usta profiliniz yüklenemedi. Lütfen tekrar deneyin."
            )
        } else {
            null
        }
        val businessError = if (businessesResult.isFailure) {
            businessesResult.exceptionOrNull().toUserMessage(
                "Bağlı işletmeler yüklenemedi. Lütfen tekrar deneyin."
            )
        } else {
            null
        }

        _uiState.update { current ->
            val updated = current.copy(
                isLoading = false,
                userId = repository.currentUserId ?: current.userId,
                linkedBusinesses = if (businessesResult.isSuccess) {
                    businessesResult.getOrDefault(emptyList())
                } else {
                    current.linkedBusinesses
                },
                errorMessage = profileError ?: businessError
            )
            if (profile == null || hasUnsavedEdits) {
                updated
            } else {
                updated.copy(
                    fullName = profile.fullName.orEmpty(),
                    bio = profile.bio.orEmpty(),
                    experienceYears = profile.experienceYears?.toString().orEmpty(),
                    specialtiesText = profile.specialties.joinToString(", ")
                )
            }
        }
    }

    private fun showError(message: String) {
        _uiState.update { it.copy(errorMessage = message, infoMessage = null) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { MechanicProfileViewModel() }
        }
    }
}
