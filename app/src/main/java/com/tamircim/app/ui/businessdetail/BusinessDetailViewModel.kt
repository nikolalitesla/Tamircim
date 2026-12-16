package com.tamircim.app.ui.businessdetail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tamircim.app.data.business.AppointmentDateTime
import com.tamircim.app.data.business.AppointmentRepository
import com.tamircim.app.data.business.BusinessNotFoundException
import com.tamircim.app.data.business.BusinessRepository
import com.tamircim.app.data.business.FavoriteRepository
import com.tamircim.app.data.business.SupabaseAppointmentRepository
import com.tamircim.app.data.business.SupabaseFavoriteRepository
import com.tamircim.app.ui.common.toUserMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * İşletme detay ekranının durumunu yönetir.
 *
 * Detay ilk açıldığında ve oturum durumu değiştiğinde yüklenir. Oturum
 * kapanınca önceki iletişim bilgileri, favori durumu ve randevu formu
 * bellekten temizlenir; detay anonim görünümle yeniden yüklenir.
 */
class BusinessDetailViewModel(
    private val businessId: String,
    private val repository: BusinessRepository = BusinessRepository(),
    private val favoriteRepository: FavoriteRepository = SupabaseFavoriteRepository(),
    private val appointmentRepository: AppointmentRepository = SupabaseAppointmentRepository(),
    private val testScope: CoroutineScope? = null
) : ViewModel() {

    private val workScope: CoroutineScope
        get() = testScope ?: viewModelScope

    private val _uiState = MutableStateFlow(
        BusinessDetailUiState(
            businessId = businessId,
            isConfigured = repository.isConfigured,
            isSignedIn = repository.isSignedIn
        )
    )
    val uiState: StateFlow<BusinessDetailUiState> = _uiState.asStateFlow()

    init {
        if (repository.isConfigured) {
            workScope.launch {
                repository.observeSignedIn().collect { signedIn ->
                    _uiState.update {
                        it.copy(
                            isSignedIn = signedIn,
                            isFavorite = if (signedIn) it.isFavorite else false,
                            isFavoriteBusy = false,
                            favoriteErrorMessage = null,
                            favoriteInfoMessage = null,
                            appointmentForm = if (signedIn) {
                                it.appointmentForm
                            } else {
                                AppointmentRequestForm()
                            },
                            isCreatingAppointment = false,
                            appointmentErrorMessage = null,
                            appointmentSuccessMessage = null
                        )
                    }
                    loadInternal()
                    if (signedIn) {
                        loadFavoriteStatusInternal()
                    } else {
                        _uiState.update { it.copy(isFavorite = false) }
                    }
                }
            }
        }
    }

    /** Detayı yeniden yükler (ör. hata sonrası "Tekrar Dene"). */
    fun refresh() {
        if (!repository.isConfigured) return
        workScope.launch { loadInternal() }
    }

    /** Ekrana dönüldüğünde favori durumunu Supabase'den yeniler. */
    fun refreshFavoriteStatus() {
        if (!repository.isConfigured || !favoriteRepository.isConfigured) return
        if (!_uiState.value.isSignedIn) return
        workScope.launch { loadFavoriteStatusInternal() }
    }

    /** İşletmeyi favorilere ekler veya favorilerden çıkarır. */
    fun toggleFavorite() {
        val state = _uiState.value
        if (!state.isSignedIn) {
            _uiState.update {
                it.copy(
                    favoriteErrorMessage = "Favori işlemleri için giriş yapmalısınız.",
                    favoriteInfoMessage = null
                )
            }
            return
        }
        if (state.isFavoriteBusy) return
        val remove = state.isFavorite

        // Sunucu yanıtını beklemeden düğme ve durum metnini anında güncelle.
        _uiState.update {
            it.copy(
                isFavorite = !remove,
                isFavoriteBusy = true,
                favoriteErrorMessage = null,
                favoriteInfoMessage = null
            )
        }

        workScope.launch {
            val result = if (remove) {
                favoriteRepository.removeFavorite(businessId)
            } else {
                favoriteRepository.addFavorite(businessId)
            }
            result
                .onSuccess {
                    if (!_uiState.value.isSignedIn) return@onSuccess
                    _uiState.update { current ->
                        current.copy(
                            isFavoriteBusy = false,
                            favoriteErrorMessage = null,
                            favoriteInfoMessage = if (remove) {
                                "İşletme favorilerden çıkarıldı."
                            } else {
                                "İşletme favorilere eklendi."
                            }
                        )
                    }
                }
                .onFailure { throwable ->
                    if (!_uiState.value.isSignedIn) return@onFailure
                    _uiState.update { current ->
                        current.copy(
                            isFavorite = remove,
                            isFavoriteBusy = false,
                            favoriteErrorMessage = throwable.toUserMessage(
                                "Favori işlemi yapılamadı. Lütfen tekrar deneyin."
                            ),
                            favoriteInfoMessage = null
                        )
                    }
                }
        }
    }

    /** Randevu form alanlarını günceller. */
    fun updateAppointmentForm(transform: (AppointmentRequestForm) -> AppointmentRequestForm) {
        if (_uiState.value.isCreatingAppointment) return
        _uiState.update {
            it.copy(
                appointmentForm = transform(it.appointmentForm),
                appointmentErrorMessage = null,
                appointmentSuccessMessage = null
            )
        }
    }

    /** Randevu formunu doğrulayıp yeni bir bekleyen randevu talebi oluşturur. */
    fun createAppointment() {
        val state = _uiState.value
        if (!state.isSignedIn) {
            _uiState.update {
                it.copy(
                    appointmentErrorMessage = "Randevu talebi için giriş yapmalısınız.",
                    appointmentSuccessMessage = null
                )
            }
            return
        }
        if (state.isCreatingAppointment) return
        if (state.business == null || state.isNotFound) {
            _uiState.update {
                it.copy(
                    appointmentErrorMessage = "İşletme bilgileri henüz yüklenemedi.",
                    appointmentSuccessMessage = null
                )
            }
            return
        }

        val form = state.appointmentForm
        val note = form.note.trim()
        if (note.length > MAX_NOTE_LENGTH) {
            _uiState.update {
                it.copy(
                    appointmentErrorMessage =
                        "Açıklama en fazla $MAX_NOTE_LENGTH karakter olabilir.",
                    appointmentSuccessMessage = null
                )
            }
            return
        }

        val requestedAt = AppointmentDateTime.parseRequestedAt(
            dateText = form.date,
            timeText = form.time
        ).getOrElse { throwable ->
            _uiState.update {
                it.copy(
                    appointmentErrorMessage = throwable.message
                        ?: "Geçerli bir tarih ve saat girin.",
                    appointmentSuccessMessage = null
                )
            }
            return
        }
        val requestedAtIso = AppointmentDateTime.toApiTimestamp(requestedAt)

        workScope.launch {
            _uiState.update {
                it.copy(
                    isCreatingAppointment = true,
                    appointmentErrorMessage = null,
                    appointmentSuccessMessage = null
                )
            }
            appointmentRepository.createAppointment(
                businessId = businessId,
                requestedAt = requestedAtIso,
                customerNote = note.takeIf { it.isNotEmpty() }
            )
                .onSuccess {
                    if (!_uiState.value.isSignedIn) return@onSuccess
                    _uiState.update {
                        it.copy(
                            isCreatingAppointment = false,
                            appointmentForm = AppointmentRequestForm(),
                            appointmentErrorMessage = null,
                            appointmentSuccessMessage = "Randevu talebiniz alındı. " +
                                "Durumunu Randevu sekmesinden takip edebilirsiniz."
                        )
                    }
                }
                .onFailure { throwable ->
                    if (!_uiState.value.isSignedIn) return@onFailure
                    _uiState.update {
                        it.copy(
                            isCreatingAppointment = false,
                            appointmentErrorMessage = throwable.toUserMessage(
                                "Randevu talebi oluşturulamadı. Lütfen tekrar deneyin."
                            ),
                            appointmentSuccessMessage = null
                        )
                    }
                }
        }
    }

    private suspend fun loadFavoriteStatusInternal() {
        favoriteRepository.isFavorite(businessId)
            .onSuccess { favorite ->
                if (_uiState.value.isSignedIn && !_uiState.value.isFavoriteBusy) {
                    _uiState.update { it.copy(isFavorite = favorite) }
                }
            }
        // Favori durumu okunamazsa detay ve randevu işleyişi etkilenmez;
        // kullanıcı düğmeyle tekrar deneyebilir.
    }

    private suspend fun loadInternal() {
        _uiState.update {
            it.copy(
                isLoading = true,
                business = null,
                isNotFound = false,
                errorMessage = null
            )
        }
        repository.getBusinessDetail(businessId)
            .onSuccess { detail ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        business = detail,
                        isNotFound = false,
                        errorMessage = null
                    )
                }
            }
            .onFailure { throwable ->
                if (throwable is BusinessNotFoundException) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            business = null,
                            isNotFound = true,
                            errorMessage = null
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            business = null,
                            isNotFound = false,
                            errorMessage = throwable.toUserMessage(
                                "İşletme bilgileri yüklenemedi. Lütfen tekrar deneyin."
                            )
                        )
                    }
                }
            }
    }

    companion object {
        private const val MAX_NOTE_LENGTH = 1000

        /** Compose `viewModel(key = ...)` için açık fabrika. */
        fun factory(businessId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer { BusinessDetailViewModel(businessId) }
        }
    }
}
