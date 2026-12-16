package com.tamircim.app.ui.businessowner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tamircim.app.data.auth.SupabaseNotConfiguredException
import com.tamircim.app.data.business.BusinessManagementRepository
import com.tamircim.app.data.business.BusinessRepository
import com.tamircim.app.data.business.BusinessUpdateInput
import com.tamircim.app.data.business.ManagedBusiness
import com.tamircim.app.data.business.NotSignedInException
import com.tamircim.app.data.business.ServiceCategory
import com.tamircim.app.data.business.toggleCategorySelection
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * İşletme sahibi ekranının durumunu yönetir.
 *
 * Yalnızca oturum açmış kullanıcının `owner` üyeliği bulunan işletmeleri
 * yüklenir; kategori listesi ve mevcut işletme kategorileri düzenleme için
 * hazırlanır. Çıkış yapıldığında tüm işletme verileri ve form durumu temizlenir.
 */
class BusinessOwnerViewModel(
    private val repository: BusinessManagementRepository = BusinessManagementRepository(),
    private val categoryRepository: BusinessRepository = BusinessRepository()
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        BusinessOwnerUiState(
            isConfigured = repository.isConfigured,
            isSignedIn = repository.isSignedIn
        )
    )
    val uiState: StateFlow<BusinessOwnerUiState> = _uiState.asStateFlow()

    init {
        if (repository.isConfigured) {
            viewModelScope.launch {
                repository.observeSignedIn().collect { signedIn ->
                    if (signedIn) {
                        _uiState.update { it.copy(isSignedIn = true) }
                        loadBusinessesInternal()
                    } else {
                        // Çıkışta kullanıcıya ait tüm veriler ve form temizlenir.
                        _uiState.value = BusinessOwnerUiState(isConfigured = true)
                    }
                }
            }
        }
    }

    /** İşletmeleri ve kategorileri yeniden yükler (ör. hata sonrası "Tekrar Dene"). */
    fun refresh() {
        if (!repository.isConfigured || !_uiState.value.isSignedIn) return
        viewModelScope.launch { loadBusinessesInternal() }
    }

    /** İşletmeyi düzenleme moduna alır. */
    fun startEdit(business: ManagedBusiness) {
        val state = _uiState.value
        if (state.isSaving) return
        if (!state.isCategoryDataReady) {
            showError("Kategori bilgileri yüklenemedi. Lütfen tekrar deneyin.")
            return
        }
        _uiState.update {
            it.copy(
                editingBusinessId = business.id,
                form = business.toForm(
                    fallbackEmail = repository.currentUserEmail,
                    categoryIds = state.categoriesByBusinessId[business.id].orEmpty()
                ),
                errorMessage = null,
                infoMessage = null
            )
        }
    }

    /** Düzenlemeyi iptal eder ve formu temizler. */
    fun cancelEdit() {
        if (_uiState.value.isSaving) return
        _uiState.update {
            it.copy(
                editingBusinessId = null,
                form = BusinessForm(),
                errorMessage = null
            )
        }
    }

    /** Form alanlarını günceller. */
    fun updateForm(transform: (BusinessForm) -> BusinessForm) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(form = transform(it.form)) }
    }

    /** Formdaki bir kategoriyi seçer/seçimden çıkarır. */
    fun toggleCategory(categoryId: String) {
        if (_uiState.value.isSaving) return
        _uiState.update {
            it.copy(
                form = it.form.copy(
                    categoryIds = toggleCategorySelection(it.form.categoryIds, categoryId)
                )
            )
        }
    }

    /** Formu doğrulayıp izin verilen alanları ve kategori listesini kaydeder. */
    fun save() {
        val state = _uiState.value
        if (!state.isSignedIn) {
            showError("Bu işlem için giriş yapmalısınız.")
            return
        }
        if (state.isSaving) return
        if (!state.isCategoryDataReady) {
            showError("Kategori bilgileri yüklenemedi. Lütfen tekrar deneyin.")
            return
        }
        val businessId = state.editingBusinessId ?: return

        when (val validation = validateAndBuild(state.form)) {
            is FormValidation.Invalid -> {
                showError(validation.message)
                return
            }

            is FormValidation.Valid -> {
                val selectedCategoryIds = state.form.categoryIds
                viewModelScope.launch {
                    _uiState.update {
                        it.copy(isSaving = true, errorMessage = null, infoMessage = null)
                    }
                    repository.updateBusiness(businessId, validation.input)
                        .onSuccess { updated ->
                            if (!_uiState.value.isSignedIn) return@onSuccess
                            repository.setBusinessCategories(businessId, selectedCategoryIds)
                                .onSuccess {
                                    if (!_uiState.value.isSignedIn) return@onSuccess
                                    _uiState.update { current ->
                                        current.copy(
                                            isSaving = false,
                                            businesses = current.businesses.map { business ->
                                                if (business.id == updated.id) updated else business
                                            },
                                            categoriesByBusinessId =
                                                current.categoriesByBusinessId +
                                                    (updated.id to selectedCategoryIds),
                                            editingBusinessId = null,
                                            form = BusinessForm(),
                                            infoMessage =
                                                "İşletme bilgileri ve kategoriler güncellendi."
                                        )
                                    }
                                }
                                .onFailure { throwable ->
                                    if (!_uiState.value.isSignedIn) return@onFailure
                                    _uiState.update { current ->
                                        current.copy(
                                            isSaving = false,
                                            businesses = current.businesses.map { business ->
                                                if (business.id == updated.id) updated else business
                                            },
                                            errorMessage = throwable.toUserMessage(
                                                "İşletme bilgileri kaydedildi ancak kategoriler " +
                                                    "kaydedilemedi. Lütfen tekrar deneyin."
                                            )
                                        )
                                    }
                                }
                        }
                        .onFailure { throwable ->
                            if (!_uiState.value.isSignedIn) return@onFailure
                            _uiState.update {
                                it.copy(
                                    isSaving = false,
                                    errorMessage = throwable.toUserMessage(
                                        "İşletme bilgileri güncellenemedi. Lütfen tekrar deneyin."
                                    )
                                )
                            }
                        }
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
        val businessesResult = repository.getOwnedBusinesses()
        if (businessesResult.isFailure) {
            if (!_uiState.value.isSignedIn) return
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = businessesResult.exceptionOrNull().toUserMessage(
                        "İşletme bilgileri yüklenemedi. Lütfen tekrar deneyin."
                    )
                )
            }
            return
        }

        val businesses = businessesResult.getOrDefault(emptyList())
        val categoriesResult = categoryRepository.getServiceCategories()
        val mappingsResult = repository.getOwnedBusinessCategories(
            businesses.map { business -> business.id }
        )

        if (!_uiState.value.isSignedIn) return

        val categories = categoriesResult.getOrDefault(emptyList())
        val mappings = mappingsResult.getOrDefault(emptyMap())
        val categoryError = if (categoriesResult.isFailure || mappingsResult.isFailure) {
            (categoriesResult.exceptionOrNull() ?: mappingsResult.exceptionOrNull())
                .toUserMessage("Kategoriler yüklenemedi. Lütfen tekrar deneyin.")
        } else {
            null
        }

        _uiState.update {
            it.copy(
                isLoading = false,
                businesses = businesses,
                categories = categories,
                categoriesByBusinessId = mappings,
                isCategoryDataReady = categoryError == null,
                errorMessage = categoryError
            )
        }
    }

    private fun showError(message: String) {
        _uiState.update { it.copy(errorMessage = message, infoMessage = null) }
    }

    private fun validateAndBuild(form: BusinessForm): FormValidation {
        val name = form.name.trim()
        val description = form.description.trim()
        val phone = form.phone.trim()
        val email = form.email.trim()
        val address = form.address.trim()
        val city = form.city.trim()
        val district = form.district.trim()
        val latitudeText = form.latitude.trim().replace(',', '.')
        val longitudeText = form.longitude.trim().replace(',', '.')
        val latitude = latitudeText.toDoubleOrNull()
        val longitude = longitudeText.toDoubleOrNull()

        val error = when {
            name.length !in 2..160 ->
                "İşletme adı 2 ile 160 karakter arasında olmalıdır."
            description.length > 4000 ->
                "Açıklama en fazla 4000 karakter olabilir."
            phone.isNotEmpty() && phone.length !in 7..32 ->
                "Telefon numarası 7 ile 32 karakter arasında olmalıdır."
            email.isNotEmpty() &&
                (email.length !in 5..254 || !EMAIL_PATTERN.matches(email)) ->
                "Geçerli bir e-posta adresi girin."
            address.length !in 5..300 ->
                "Adres 5 ile 300 karakter arasında olmalıdır."
            city.length !in 2..80 ->
                "İl 2 ile 80 karakter arasında olmalıdır."
            district.isNotEmpty() && district.length !in 2..80 ->
                "İlçe 2 ile 80 karakter arasında olmalıdır."
            latitudeText.isNotEmpty() && (latitude == null || latitude !in -90.0..90.0) ->
                "Enlem -90 ile 90 arasında bir sayı olmalıdır."
            longitudeText.isNotEmpty() && (longitude == null || longitude !in -180.0..180.0) ->
                "Boylam -180 ile 180 arasında bir sayı olmalıdır."
            else -> null
        }

        if (error != null) return FormValidation.Invalid(error)

        return FormValidation.Valid(
            BusinessUpdateInput(
                name = name,
                description = description.takeIf { it.isNotEmpty() },
                phone = phone.takeIf { it.isNotEmpty() },
                email = email.takeIf { it.isNotEmpty() },
                address = address,
                city = city,
                district = district.takeIf { it.isNotEmpty() },
                latitude = latitude,
                longitude = longitude
            )
        )
    }

    companion object {
        private val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

        /** Compose `viewModel()` için açık fabrika; yansıma ile kurulum yapılmaz. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { BusinessOwnerViewModel() }
        }
    }
}

private sealed interface FormValidation {
    data class Valid(val input: BusinessUpdateInput) : FormValidation
    data class Invalid(val message: String) : FormValidation
}

private fun ManagedBusiness.toForm(
    fallbackEmail: String?,
    categoryIds: Set<String>
): BusinessForm = BusinessForm(
    name = name,
    description = description.orEmpty(),
    phone = phone.orEmpty(),
    email = email?.takeIf { it.isNotBlank() } ?: fallbackEmail.orEmpty(),
    address = address,
    city = city,
    district = district.orEmpty(),
    latitude = latitude?.toString().orEmpty(),
    longitude = longitude?.toString().orEmpty(),
    categoryIds = categoryIds
)

private fun Throwable?.toUserMessage(fallback: String): String = when (this) {
    is SupabaseNotConfiguredException ->
        "Supabase yapılandırması eksik. Uygulama yöneticisine bildirin."

    is NotSignedInException ->
        "Bu işlem için giriş yapmalısınız."

    is PostgrestRestException ->
        mapPostgrestError(
            code = code,
            serverMessage = message,
            fallback = fallback
        )

    is HttpRequestException ->
        "Sunucuya ulaşılamadı. İnternet bağlantınızı kontrol edin."

    else -> fallback
}
