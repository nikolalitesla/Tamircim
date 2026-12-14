package com.tamircim.app.ui.business

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tamircim.app.data.auth.SupabaseNotConfiguredException
import com.tamircim.app.data.business.BusinessApplicationInput
import com.tamircim.app.data.business.BusinessApplicationRepository
import com.tamircim.app.data.business.NotSignedInException
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * İşletme başvurusu ekranının durumunu yönetir.
 *
 * Başvurular yalnızca oturum açılmış kullanıcı için yüklenir; çıkış
 * yapıldığında kullanıcıya ait liste ve form temizlenir.
 */
class BusinessApplicationViewModel(
    private val repository: BusinessApplicationRepository = BusinessApplicationRepository()
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        BusinessApplicationUiState(
            isConfigured = repository.isConfigured,
            isSignedIn = repository.isSignedIn
        )
    )
    val uiState: StateFlow<BusinessApplicationUiState> = _uiState.asStateFlow()

    init {
        if (repository.isConfigured) {
            viewModelScope.launch {
                repository.observeSignedIn().collect { signedIn ->
                    if (signedIn) {
                        _uiState.update { it.copy(isSignedIn = true) }
                        loadApplicationsInternal()
                    } else {
                        _uiState.update {
                            it.copy(
                                isSignedIn = false,
                                isLoading = false,
                                isSubmitting = false,
                                applications = emptyList(),
                                form = BusinessApplicationForm(),
                                errorMessage = null,
                                infoMessage = null
                            )
                        }
                    }
                }
            }
        }
    }

    /** Başvuruları yeniden yükler (ör. hata sonrası "Tekrar Dene"). */
    fun refresh() {
        if (!repository.isConfigured || !_uiState.value.isSignedIn) return
        viewModelScope.launch { loadApplicationsInternal() }
    }

    /** Form alanlarını günceller. */
    fun updateForm(transform: (BusinessApplicationForm) -> BusinessApplicationForm) {
        _uiState.update { it.copy(form = transform(it.form)) }
    }

    /** Formu doğrulayıp yeni başvuru gönderir. */
    fun submitApplication() {
        val state = _uiState.value
        if (!state.isSignedIn) {
            showError("Başvuru için giriş yapmalısınız.")
            return
        }
        if (state.isSubmitting) return
        if (state.hasPendingApplication) {
            showError("Bekleyen bir başvurunuz var. Sonuçlandıktan sonra yeni başvuru oluşturabilirsiniz.")
            return
        }
        val validationError = validateForm(state.form)
        if (validationError != null) {
            showError(validationError)
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(isSubmitting = true, errorMessage = null, infoMessage = null)
            }
            repository.submitApplication(state.form.toInput())
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            form = BusinessApplicationForm(),
                            infoMessage = "Başvurunuz alındı. Durumunu bu ekrandan takip edebilirsiniz."
                        )
                    }
                    loadApplicationsInternal()
                }
                .onFailure { throwable ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            errorMessage = throwable.toUserMessage()
                        )
                    }
                }
        }
    }

    /** Hata ve bilgi mesajlarını temizler. */
    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    private suspend fun loadApplicationsInternal() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        repository.getMyApplications()
            .onSuccess { applications ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        applications = applications,
                        errorMessage = null
                    )
                }
            }
            .onFailure { throwable ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = throwable.toUserMessage()
                    )
                }
            }
    }

    private fun showError(message: String) {
        _uiState.update { it.copy(errorMessage = message, infoMessage = null) }
    }

    private fun validateForm(form: BusinessApplicationForm): String? {
        val businessName = form.businessName.trim()
        val description = form.description.trim()
        val phone = form.phone.trim()
        val email = form.email.trim()
        val address = form.address.trim()
        val city = form.city.trim()
        val district = form.district.trim()
        return when {
            businessName.length !in 2..160 ->
                "İşletme adı 2 ile 160 karakter arasında olmalıdır."
            description.length > 2000 ->
                "Açıklama en fazla 2000 karakter olabilir."
            phone.isNotEmpty() && phone.length !in 7..32 ->
                "Telefon numarası 7 ile 32 karakter arasında olmalıdır."
            email.isNotEmpty() && (email.length !in 5..254 || !EMAIL_PATTERN.matches(email)) ->
                "Geçerli bir e-posta adresi girin."
            address.length !in 5..300 ->
                "Adres 5 ile 300 karakter arasında olmalıdır."
            city.length !in 2..80 ->
                "İl 2 ile 80 karakter arasında olmalıdır."
            district.isNotEmpty() && district.length !in 2..80 ->
                "İlçe 2 ile 80 karakter arasında olmalıdır."
            else -> null
        }
    }

    companion object {
        internal const val DUPLICATE_PENDING_ERROR_CODE = "23505"
        internal const val INSUFFICIENT_PRIVILEGE_ERROR_CODE = "42501"
        private val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

        /** Compose `viewModel()` için açık fabrika; yansıma ile kurulum yapılmaz. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { BusinessApplicationViewModel() }
        }
    }
}

private fun BusinessApplicationForm.toInput(): BusinessApplicationInput =
    BusinessApplicationInput(
        businessName = businessName.trim(),
        description = description.trim().takeIf { it.isNotEmpty() },
        phone = phone.trim().takeIf { it.isNotEmpty() },
        email = email.trim().takeIf { it.isNotEmpty() },
        address = address.trim(),
        city = city.trim(),
        district = district.trim().takeIf { it.isNotEmpty() }
    )

private fun Throwable.toUserMessage(): String = when (this) {
    is SupabaseNotConfiguredException ->
        "Supabase yapılandırması eksik. Uygulama yöneticisine bildirin."

    is NotSignedInException ->
        "Başvuru için giriş yapmalısınız."

    is PostgrestRestException -> when (code) {
        BusinessApplicationViewModel.DUPLICATE_PENDING_ERROR_CODE ->
            "Zaten bekleyen bir başvurunuz var."
        BusinessApplicationViewModel.INSUFFICIENT_PRIVILEGE_ERROR_CODE ->
            "Bu işlem için yetkiniz yok."
        else -> "İşlem tamamlanamadı. Lütfen tekrar deneyin."
    }

    is HttpRequestException ->
        "Sunucuya ulaşılamadı. İnternet bağlantınızı kontrol edin."

    else -> "Beklenmeyen bir hata oluştu. Lütfen tekrar deneyin."
}
