package com.tamircim.app.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tamircim.app.data.auth.AuthRepository
import com.tamircim.app.data.auth.SignUpOutcome
import com.tamircim.app.data.auth.SupabaseNotConfiguredException
import com.tamircim.app.data.business.BusinessManagementRepository
import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.exception.AuthWeakPasswordException
import io.github.jan.supabase.exceptions.HttpRequestException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Giriş, kayıt ve çıkış işlemlerinin durumunu yönetir.
 *
 * Hata mesajları kullanıcıya gösterilecek Türkçe metinlere burada çevrilir.
 */
class AuthViewModel(
    private val repository: AuthRepository = AuthRepository(),
    private val businessManagementRepository: BusinessManagementRepository =
        BusinessManagementRepository()
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AuthUiState(isConfigured = repository.isConfigured)
    )
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    init {
        if (repository.isConfigured) {
            viewModelScope.launch {
                repository.observeUser().collect { user ->
                    if (user == null) {
                        _uiState.update { state ->
                            state.copy(
                                isSignedIn = false,
                                userEmail = null,
                                roles = emptySet()
                            )
                        }
                    } else {
                        _uiState.update { state ->
                            state.copy(
                                isSignedIn = true,
                                userEmail = user.email
                            )
                        }
                        loadRolesInternal()
                    }
                }
            }
        }
    }

    /** Kullanıcının rollerini yeniden yükler (ör. onay sonrası rol değişikliği). */
    fun refreshRoles() {
        if (!repository.isConfigured || !_uiState.value.isSignedIn) return
        viewModelScope.launch { loadRolesInternal() }
    }

    private suspend fun loadRolesInternal() {
        businessManagementRepository.getMyRoles()
            .onSuccess { roles ->
                _uiState.update { it.copy(roles = roles) }
            }
        // Rol okunamazsa buton gizli kalır; giriş/çıkış akışı etkilenmez.
    }

    fun signIn(email: String, password: String) {
        val validationError = validateCredentials(email, password)
        if (validationError != null) {
            showError(validationError)
            return
        }
        submit {
            repository.signIn(email.trim(), password)
                .onSuccess {
                    _uiState.update { state -> state.copy(infoMessage = "Giriş yapıldı.") }
                }
        }
    }

    fun signUp(email: String, password: String) {
        val validationError = validateCredentials(email, password)
        if (validationError != null) {
            showError(validationError)
            return
        }
        submit {
            repository.signUp(email.trim(), password)
                .onSuccess { outcome ->
                    val message = when (outcome) {
                        SignUpOutcome.SignedIn -> "Kayıt tamamlandı, giriş yapıldı."
                        SignUpOutcome.ConfirmationRequired ->
                            "Kayıt alındı. Giriş yapmadan önce e-posta adresinizi doğrulamanız gerekir."
                    }
                    _uiState.update { state -> state.copy(infoMessage = message) }
                }
        }
    }

    fun signOut() {
        submit {
            repository.signOut()
                .onSuccess {
                    _uiState.update { state -> state.copy(infoMessage = "Çıkış yapıldı.") }
                }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    private fun submit(request: suspend () -> Result<*>) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            request().onFailure { throwable ->
                _uiState.update { it.copy(errorMessage = throwable.toUserMessage()) }
            }
            _uiState.update { it.copy(isSubmitting = false) }
        }
    }

    private fun showError(message: String) {
        _uiState.update { it.copy(errorMessage = message, infoMessage = null) }
    }

    private fun validateCredentials(email: String, password: String): String? = when {
        email.isBlank() -> "E-posta adresi gerekli."
        !EMAIL_PATTERN.matches(email.trim()) -> "Geçerli bir e-posta adresi girin."
        password.isEmpty() -> "Şifre gerekli."
        password.length < MIN_PASSWORD_LENGTH ->
            "Şifre en az $MIN_PASSWORD_LENGTH karakter olmalıdır."
        else -> null
    }

    companion object {
        private const val MIN_PASSWORD_LENGTH = 6
        private val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

        /** Compose `viewModel()` için açık fabrika; yansıma ile kurulum yapılmaz. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { AuthViewModel() }
        }
    }
}

private fun Throwable.toUserMessage(): String = when (this) {
    is SupabaseNotConfiguredException ->
        "Supabase yapılandırması eksik. Uygulama yöneticisine bildirin."

    is AuthWeakPasswordException ->
        "Şifre çok zayıf. Daha güçlü bir şifre seçin."

    is AuthRestException -> when (errorCode) {
        AuthErrorCode.InvalidCredentials -> "E-posta veya şifre hatalı."
        AuthErrorCode.EmailNotConfirmed -> "E-posta adresiniz henüz doğrulanmamış."
        AuthErrorCode.UserAlreadyExists, AuthErrorCode.EmailExists ->
            "Bu e-posta adresi zaten kayıtlı."
        AuthErrorCode.WeakPassword -> "Şifre çok zayıf. Daha güçlü bir şifre seçin."
        AuthErrorCode.SignupDisabled -> "Yeni kayıtlar şu anda kapalı."
        AuthErrorCode.OverRequestRateLimit, AuthErrorCode.OverEmailSendRateLimit ->
            "Çok fazla deneme yapıldı. Lütfen biraz sonra tekrar deneyin."
        AuthErrorCode.ValidationFailed -> "Girdiğiniz bilgiler geçersiz."
        AuthErrorCode.SessionExpired, AuthErrorCode.SessionNotFound ->
            "Oturumunuz sona erdi. Lütfen tekrar giriş yapın."
        else -> "İşlem tamamlanamadı. Lütfen tekrar deneyin."
    }

    is HttpRequestException ->
        "Sunucuya ulaşılamadı. İnternet bağlantınızı kontrol edin."

    else -> "Beklenmeyen bir hata oluştu. Lütfen tekrar deneyin."
}
