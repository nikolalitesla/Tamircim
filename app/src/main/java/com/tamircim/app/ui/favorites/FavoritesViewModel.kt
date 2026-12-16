package com.tamircim.app.ui.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tamircim.app.data.business.FavoriteRepository
import com.tamircim.app.data.business.SupabaseFavoriteRepository
import com.tamircim.app.ui.common.toUserMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Favoriler ekranının durumunu yönetir.
 *
 * Oturum açıkken kullanıcının favori işletmeleri yüklenir; oturum kapanınca
 * önceki kullanıcıya ait favoriler ve işlem durumları bellekten temizlenir.
 */
class FavoritesViewModel(
    private val repository: FavoriteRepository = SupabaseFavoriteRepository(),
    private val testScope: CoroutineScope? = null
) : ViewModel() {

    private val workScope: CoroutineScope
        get() = testScope ?: viewModelScope

    private val _uiState = MutableStateFlow(
        FavoritesUiState(
            isConfigured = repository.isConfigured,
            isSignedIn = repository.isSignedIn
        )
    )
    val uiState: StateFlow<FavoritesUiState> = _uiState.asStateFlow()

    init {
        if (repository.isConfigured) {
            workScope.launch {
                repository.observeSignedIn().collect { signedIn ->
                    if (signedIn) {
                        _uiState.update { it.copy(isSignedIn = true) }
                        loadFavoritesInternal()
                    } else {
                        _uiState.value = FavoritesUiState(
                            isConfigured = repository.isConfigured
                        )
                    }
                }
            }
        }
    }

    /** Favori listesini yeniden yükler (ör. hata sonrası "Tekrar Dene"). */
    fun refresh() {
        if (!repository.isConfigured || !_uiState.value.isSignedIn) return
        workScope.launch { loadFavoritesInternal() }
    }

    /** Bir işletmeyi favorilerden çıkarır ve sonucu anında listeye yansıtır. */
    fun removeFavorite(businessId: String) {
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
        if (businessId in state.removingBusinessIds) return
        val originalIndex = state.favorites.indexOfFirst { it.id == businessId }
        if (originalIndex < 0) return
        val removedBusiness = state.favorites[originalIndex]

        // Sunucu yanıtını beklemeden listeyi anında güncelle (optimistic update).
        _uiState.update {
            it.copy(
                removingBusinessIds = it.removingBusinessIds + businessId,
                favorites = it.favorites.filterNot { item -> item.id == businessId },
                errorMessage = null,
                infoMessage = null
            )
        }

        workScope.launch {
            repository.removeFavorite(businessId)
                .onSuccess {
                    if (!_uiState.value.isSignedIn) return@onSuccess
                    _uiState.update { current ->
                        current.copy(
                            removingBusinessIds =
                                current.removingBusinessIds - businessId,
                            errorMessage = null,
                            infoMessage = "İşletme favorilerden çıkarıldı."
                        )
                    }
                }
                .onFailure { throwable ->
                    if (!_uiState.value.isSignedIn) return@onFailure
                    _uiState.update { current ->
                        val restored = current.favorites.toMutableList()
                        if (restored.none { it.id == businessId }) {
                            val insertAt = originalIndex.coerceIn(0, restored.size)
                            restored.add(insertAt, removedBusiness)
                        }
                        current.copy(
                            removingBusinessIds =
                                current.removingBusinessIds - businessId,
                            favorites = restored,
                            errorMessage = throwable.toUserMessage(
                                "İşletme favorilerden çıkarılamadı. Lütfen tekrar deneyin."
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

    private suspend fun loadFavoritesInternal() {
        _uiState.update {
            it.copy(isLoading = true, errorMessage = null, infoMessage = null)
        }
        val result = repository.getFavoriteBusinesses()
        if (!_uiState.value.isSignedIn) return
        result
            .onSuccess { favorites ->
                _uiState.update { current ->
                    // Çıkarma isteği sürerken gelen eski liste, optimize edilmiş
                    // durumu geri getirmesin.
                    val removing = current.removingBusinessIds
                    current.copy(
                        isLoading = false,
                        favorites = favorites.filterNot { it.id in removing },
                        errorMessage = null
                    )
                }
            }
            .onFailure { throwable ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = throwable.toUserMessage(
                            "Favori işletmeler yüklenemedi. Lütfen tekrar deneyin."
                        )
                    )
                }
            }
    }

    companion object {
        /** Compose `viewModel()` için açık fabrika; yansıma ile kurulum yapılmaz. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { FavoritesViewModel() }
        }
    }
}
