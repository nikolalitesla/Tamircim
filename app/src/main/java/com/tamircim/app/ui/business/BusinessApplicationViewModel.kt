package com.tamircim.app.ui.business

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tamircim.app.data.auth.SupabaseNotConfiguredException
import com.tamircim.app.data.business.ApplicationDocumentUploadException
import com.tamircim.app.data.business.BusinessApplicationDocumentRules
import com.tamircim.app.data.business.BusinessApplicationDocumentUpload
import com.tamircim.app.data.business.BusinessApplicationInput
import com.tamircim.app.data.business.BusinessApplicationRepository
import com.tamircim.app.data.business.BusinessApplicationStatus
import com.tamircim.app.data.business.InvalidBusinessApplicationDocumentException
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
 * yapıldığında kullanıcıya ait liste, belgeler ve form temizlenir.
 * Dosya seçimi platformun belge seçicisiyle yapılır; tür/boyut doğrulaması
 * hem burada hem sunucuda yapılır.
 */
class BusinessApplicationViewModel(
    private val repository: BusinessApplicationRepository = BusinessApplicationRepository(),
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        BusinessApplicationUiState(
            isConfigured = repository.isConfigured,
            isSignedIn = repository.isSignedIn,
            form = restoreForm()
        )
    )
    val uiState: StateFlow<BusinessApplicationUiState> = _uiState.asStateFlow()

    init {
        if (repository.isConfigured) {
            viewModelScope.launch {
                repository.observeSignedIn().collect { signedIn ->
                    if (signedIn) {
                        _uiState.update {
                            it.copy(isSignedIn = true, isAuthResolved = true)
                        }
                        loadApplicationsInternal(clearError = true)
                    } else {
                        clearPersistedForm()
                        _uiState.update {
                            it.copy(
                                isSignedIn = false,
                                isAuthResolved = true,
                                isLoading = false,
                                isSubmitting = false,
                                isDocumentActionInProgress = false,
                                activeApplicationId = null,
                                applications = emptyList(),
                                documents = emptyList(),
                                selectedDocuments = emptyList(),
                                selectedResubmitDocuments = emptyMap(),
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

    /** Başvuruları ve belgeleri yeniden yükler (ör. hata sonrası "Tekrar Dene"). */
    fun refresh() {
        if (!repository.isConfigured || !_uiState.value.isSignedIn) return
        viewModelScope.launch { loadApplicationsInternal(clearError = true) }
    }

    /** Form alanlarını günceller ve ekran yeniden oluşturulsa da korur. */
    fun updateForm(transform: (BusinessApplicationForm) -> BusinessApplicationForm) {
        val updatedForm = transform(_uiState.value.form)
        persistForm(updatedForm)
        _uiState.update { it.copy(form = updatedForm) }
    }

    /** Yeni başvuru formuna doğrulanmış bir belge ekler. */
    fun addSelectedDocument(upload: BusinessApplicationDocumentUpload) {
        val normalized = validateUpload(upload) ?: return
        val state = _uiState.value
        if (state.selectedDocuments.any { it.isSameFileAs(normalized) }) {
            showError("Bu belge zaten seçildi.")
            return
        }
        _uiState.update {
            it.copy(
                selectedDocuments = it.selectedDocuments + normalized,
                errorMessage = null
            )
        }
    }

    /** Yeni başvuru formundan seçilmiş belgeyi kaldırır. */
    fun removeSelectedDocument(index: Int) {
        _uiState.update { state ->
            if (index !in state.selectedDocuments.indices) return@update state
            state.copy(
                selectedDocuments = state.selectedDocuments.filterIndexed { i, _ -> i != index }
            )
        }
    }

    /** Ek belge istenen mevcut başvuru için belge seçer. */
    fun addResubmitDocument(
        applicationId: String,
        upload: BusinessApplicationDocumentUpload
    ) {
        val state = _uiState.value
        val application = state.applications.firstOrNull { it.id == applicationId }
        if (application == null) {
            showError("Başvuru bulunamadı. Lütfen listeyi yenileyin.")
            return
        }
        if (!isDocumentUploadAllowed(application.status)) {
            showError("Yalnızca ek belge istenen başvurular için belge ekleyebilirsiniz.")
            return
        }
        val normalized = validateUpload(upload) ?: return
        val current = state.resubmitDocumentsFor(applicationId)
        if (current.any { it.isSameFileAs(normalized) }) {
            showError("Bu belge zaten seçildi.")
            return
        }
        _uiState.update {
            it.copy(
                selectedResubmitDocuments = it.selectedResubmitDocuments +
                    (applicationId to (current + normalized)),
                errorMessage = null
            )
        }
    }

    /** Mevcut başvuru için seçilmiş belgeyi kaldırır. */
    fun removeResubmitDocument(applicationId: String, index: Int) {
        _uiState.update { state ->
            val current = state.resubmitDocumentsFor(applicationId)
            if (index !in current.indices) return@update state
            val updated = current.filterIndexed { i, _ -> i != index }
            val map = state.selectedResubmitDocuments.toMutableMap()
            if (updated.isEmpty()) map.remove(applicationId) else map[applicationId] = updated
            state.copy(selectedResubmitDocuments = map)
        }
    }

    /** Belge seçiciden dosya okunamadığında kullanıcıya hata gösterir. */
    fun showDocumentReadError(message: String) {
        showError(message)
    }

    /** Formu doğrulayıp yeni başvuru gönderir (seçilen belgelerle birlikte). */
    fun submitApplication() {
        val state = _uiState.value
        if (!state.isSignedIn) {
            showError("Başvuru için giriş yapmalısınız.")
            return
        }
        if (state.isSubmitting || state.isDocumentActionInProgress) return
        if (state.hasOpenApplication) {
            showError(
                "Açık bir başvurunuz var. Sonuçlandıktan sonra yeni başvuru oluşturabilirsiniz."
            )
            return
        }
        if (state.hasApprovedApplication) {
            showError(
                "Onaylanmış bir işletme başvurunuz olduğu için yeni başvuru oluşturamazsınız."
            )
            return
        }
        val validationError = validateForm(state.form)
        if (validationError != null) {
            showError(validationError)
            return
        }
        val documents = state.selectedDocuments
        viewModelScope.launch {
            _uiState.update {
                it.copy(isSubmitting = true, errorMessage = null, infoMessage = null)
            }
            repository.submitApplication(state.form.toInput(), documents)
                .onSuccess {
                    clearPersistedForm()
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            form = BusinessApplicationForm(),
                            selectedDocuments = emptyList(),
                            infoMessage = "Başvurunuz alındı. Durumunu bu ekrandan takip edebilirsiniz."
                        )
                    }
                    loadApplicationsInternal(clearError = false)
                }
                .onFailure { throwable ->
                    val uploadFailed = throwable is ApplicationDocumentUploadException
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            selectedDocuments = if (uploadFailed) emptyList() else it.selectedDocuments,
                            errorMessage = if (uploadFailed) {
                                "Başvurunuz oluşturuldu ancak belgeler yüklenemedi. " +
                                    "Yönetici incelemesi sırasında sizden ek belge talep edilebilir."
                            } else {
                                throwable.toUserMessage()
                            }
                        )
                    }
                    if (uploadFailed) {
                        loadApplicationsInternal(clearError = false)
                    }
                }
        }
    }

    /**
     * Ek belge istenen başvuru için seçilen belgeleri yükler ve başvuruyu
     * yeniden incelemeye gönderir.
     *
     * Yükleme başarılı olduktan sonra `additional_documents_required -> pending`
     * geçişi sunucudaki güvenli RPC ile yapılır. Onaylı/reddedilmiş veya henüz
     * ek belge istenmemiş başvurularda işlem yapılmaz.
     */
    fun submitApplicationDocuments(applicationId: String) {
        val state = _uiState.value
        if (!state.isSignedIn) {
            showError("Bu işlem için giriş yapmalısınız.")
            return
        }
        if (state.isSubmitting || state.isDocumentActionInProgress) return
        val application = state.applications.firstOrNull { it.id == applicationId }
        if (application == null) {
            showError("Başvuru bulunamadı. Lütfen listeyi yenileyin.")
            return
        }
        if (!isDocumentUploadAllowed(application.status)) {
            showError("Yalnızca ek belge istenen başvurular için belge yükleyebilirsiniz.")
            return
        }
        val documents = state.resubmitDocumentsFor(applicationId)
        if (documents.isEmpty()) {
            showError("Yüklenecek ek belge seçin.")
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDocumentActionInProgress = true,
                    activeApplicationId = applicationId,
                    errorMessage = null,
                    infoMessage = null
                )
            }

            val uploadResult = repository.uploadDocuments(applicationId, documents)
            if (uploadResult.isFailure) {
                val throwable = uploadResult.exceptionOrNull()!!
                _uiState.update {
                    it.copy(
                        isDocumentActionInProgress = false,
                        activeApplicationId = null,
                        errorMessage = throwable.toUserMessage()
                    )
                }
                loadApplicationsInternal(clearError = false)
                return@launch
            }
            _uiState.update { current ->
                val map = current.selectedResubmitDocuments.toMutableMap()
                map.remove(applicationId)
                current.copy(selectedResubmitDocuments = map)
            }

            val resubmitResult = repository.resubmitApplication(applicationId)
            if (resubmitResult.isFailure) {
                val throwable = resubmitResult.exceptionOrNull()!!
                _uiState.update {
                    it.copy(
                        isDocumentActionInProgress = false,
                        activeApplicationId = null,
                        errorMessage = throwable.toUserMessage()
                    )
                }
                loadApplicationsInternal(clearError = false)
                return@launch
            }
            _uiState.update {
                it.copy(
                    isDocumentActionInProgress = false,
                    activeApplicationId = null,
                    infoMessage = "Belgeleriniz yüklendi. Başvurunuz yeniden incelemeye gönderildi."
                )
            }
            loadApplicationsInternal(clearError = false)
        }
    }

    /** Hata ve bilgi mesajlarını temizler. */
    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    private suspend fun loadApplicationsInternal(clearError: Boolean) {
        _uiState.update {
            it.copy(
                isLoading = true,
                errorMessage = if (clearError) null else it.errorMessage
            )
        }
        val applicationsResult = repository.getMyApplications()
        val applications = applicationsResult.getOrElse { throwable ->
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = throwable.toUserMessage()
                )
            }
            return
        }
        val documentsResult = repository.getMyDocuments()
        val documents = documentsResult.getOrElse { emptyList() }
        _uiState.update { state ->
            state.copy(
                isLoading = false,
                applications = applications,
                documents = documents,
                errorMessage = when {
                    documentsResult.isFailure ->
                        documentsResult.exceptionOrNull()!!.toUserMessage()
                    clearError -> null
                    else -> state.errorMessage
                }
            )
        }
    }

    private fun validateUpload(
        upload: BusinessApplicationDocumentUpload
    ): BusinessApplicationDocumentUpload? {
        val sanitizedName = BusinessApplicationDocumentRules.sanitizeFileName(
            upload.fileName,
            upload.mimeType
        )
        val error = BusinessApplicationDocumentRules.validateDocument(
            fileName = sanitizedName,
            mimeType = upload.mimeType,
            sizeBytes = upload.bytes.size.toLong()
        )
        if (error != null) {
            showError(error)
            return null
        }
        return upload.copy(fileName = sanitizedName)
    }

    private fun isDocumentUploadAllowed(status: String): Boolean =
        status == BusinessApplicationStatus.ADDITIONAL_DOCUMENTS_REQUIRED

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
        internal const val DUPLICATE_OPEN_APPLICATION_ERROR_CODE = "23505"
        internal const val INSUFFICIENT_PRIVILEGE_ERROR_CODE = "42501"
        internal const val INVALID_STATUS_TRANSITION_ERROR_CODE = "22000"
        internal const val INVALID_DATA_ERROR_CODE = "22023"
        internal const val VALUE_TOO_LONG_ERROR_CODE = "22001"
        internal const val NOT_FOUND_ERROR_CODE = "P0002"
        internal const val APPROVED_APPLICATION_EXISTS_ERROR_CODE = "P0003"
        private val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

        /** Compose `viewModel()` için açık fabrika; yansıma ile kurulum yapılmaz. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                BusinessApplicationViewModel(
                    savedStateHandle = createSavedStateHandle()
                )
            }
        }

        private const val KEY_FORM_BUSINESS_NAME = "business_application_form_business_name"
        private const val KEY_FORM_DESCRIPTION = "business_application_form_description"
        private const val KEY_FORM_PHONE = "business_application_form_phone"
        private const val KEY_FORM_EMAIL = "business_application_form_email"
        private const val KEY_FORM_ADDRESS = "business_application_form_address"
        private const val KEY_FORM_CITY = "business_application_form_city"
        private const val KEY_FORM_DISTRICT = "business_application_form_district"
    }

    private fun restoreForm(): BusinessApplicationForm = BusinessApplicationForm(
        businessName = savedStateHandle[KEY_FORM_BUSINESS_NAME] ?: "",
        description = savedStateHandle[KEY_FORM_DESCRIPTION] ?: "",
        phone = savedStateHandle[KEY_FORM_PHONE] ?: "",
        email = savedStateHandle[KEY_FORM_EMAIL] ?: "",
        address = savedStateHandle[KEY_FORM_ADDRESS] ?: "",
        city = savedStateHandle[KEY_FORM_CITY] ?: "",
        district = savedStateHandle[KEY_FORM_DISTRICT] ?: ""
    )

    private fun persistForm(form: BusinessApplicationForm) {
        savedStateHandle[KEY_FORM_BUSINESS_NAME] = form.businessName
        savedStateHandle[KEY_FORM_DESCRIPTION] = form.description
        savedStateHandle[KEY_FORM_PHONE] = form.phone
        savedStateHandle[KEY_FORM_EMAIL] = form.email
        savedStateHandle[KEY_FORM_ADDRESS] = form.address
        savedStateHandle[KEY_FORM_CITY] = form.city
        savedStateHandle[KEY_FORM_DISTRICT] = form.district
    }

    private fun clearPersistedForm() {
        savedStateHandle.remove<String>(KEY_FORM_BUSINESS_NAME)
        savedStateHandle.remove<String>(KEY_FORM_DESCRIPTION)
        savedStateHandle.remove<String>(KEY_FORM_PHONE)
        savedStateHandle.remove<String>(KEY_FORM_EMAIL)
        savedStateHandle.remove<String>(KEY_FORM_ADDRESS)
        savedStateHandle.remove<String>(KEY_FORM_CITY)
        savedStateHandle.remove<String>(KEY_FORM_DISTRICT)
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

private fun BusinessApplicationDocumentUpload.isSameFileAs(
    other: BusinessApplicationDocumentUpload
): Boolean = fileName == other.fileName &&
    mimeType == other.mimeType &&
    bytes.size == other.bytes.size

private fun Throwable.toUserMessage(): String = when (this) {
    is SupabaseNotConfiguredException ->
        "Supabase yapılandırması eksik. Uygulama yöneticisine bildirin."

    is NotSignedInException ->
        "İşlem için giriş yapmalısınız."

    is InvalidBusinessApplicationDocumentException ->
        message ?: "Belge türü veya boyutu geçersiz."

    is ApplicationDocumentUploadException ->
        "Belgeler yüklenemedi. Lütfen internet bağlantınızı kontrol edip tekrar deneyin."

    is PostgrestRestException -> when (code) {
        BusinessApplicationViewModel.DUPLICATE_OPEN_APPLICATION_ERROR_CODE ->
            "Zaten açık bir başvurunuz var. Mevcut başvurunuzun sonuçlanmasını bekleyin."
        BusinessApplicationViewModel.APPROVED_APPLICATION_EXISTS_ERROR_CODE ->
            "Onaylanmış bir işletme başvurunuz olduğu için yeni başvuru oluşturamazsınız."
        BusinessApplicationViewModel.INSUFFICIENT_PRIVILEGE_ERROR_CODE ->
            "Bu işlem için yetkiniz yok veya oturumunuz sona ermiş."
        BusinessApplicationViewModel.INVALID_STATUS_TRANSITION_ERROR_CODE ->
            "Bu başvuru bu işlem için uygun durumda değil. Lütfen listeyi yenileyin."
        BusinessApplicationViewModel.INVALID_DATA_ERROR_CODE ->
            "İşlem için gerekli bilgiler eksik veya geçersiz. Lütfen belgeleri kontrol edin."
        BusinessApplicationViewModel.VALUE_TOO_LONG_ERROR_CODE ->
            "Açıklama en fazla 2000 karakter olabilir."
        BusinessApplicationViewModel.NOT_FOUND_ERROR_CODE ->
            "Başvuru bulunamadı. Lütfen listeyi yenileyin."
        else -> "İşlem tamamlanamadı. Lütfen tekrar deneyin."
    }

    is HttpRequestException ->
        "Sunucuya ulaşılamadı. İnternet bağlantınızı kontrol edin."

    else -> "Beklenmeyen bir hata oluştu. Lütfen tekrar deneyin."
}
