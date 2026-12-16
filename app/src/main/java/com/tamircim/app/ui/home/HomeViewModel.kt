package com.tamircim.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tamircim.app.data.auth.SupabaseNotConfiguredException
import com.tamircim.app.data.business.BusinessRepository
import com.tamircim.app.data.business.FavoriteRepository
import com.tamircim.app.data.business.SupabaseFavoriteRepository
import com.tamircim.app.data.business.toggleCategorySelection
import com.tamircim.app.ui.common.toUserMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Ana sayfadaki işletme listesinin, arama ve kategori filtrelerinin durumunu
 * yönetir.
 *
 * Kategoriler bir kez yüklenir; arama metni kısa bir gecikmeyle, kategori
 * seçimleri ise anında sorguya dönüşür. Oturum açmış kullanıcının favori
 * işletme kimlikleri yüklenir; oturum kapanınca favori durumu temizlenir.
 */
class HomeViewModel(
    private val repository: BusinessRepository = BusinessRepository(),
    private val favoriteRepository: FavoriteRepository = SupabaseFavoriteRepository(),
    private val testScope: CoroutineScope? = null
) : ViewModel() {

    private val workScope: CoroutineScope
        get() = testScope ?: viewModelScope

    private val _uiState = MutableStateFlow(
        HomeUiState(isConfigured = repository.isConfigured)
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var loadJob: Job? = null

    init {
        if (repository.isConfigured) {
            workScope.launch { loadInitialData() }
            if (favoriteRepository.isConfigured) {
                workScope.launch {
                    favoriteRepository.observeSignedIn().collect { signedIn ->
                        if (signedIn) {
                            _uiState.update { it.copy(isSignedIn = true) }
                            loadFavoriteIdsInternal()
                        } else {
                            _uiState.update {
                                it.copy(
                                    isSignedIn = false,
                                    favoriteBusinessIds = emptySet(),
                                    favoriteInProgressIds = emptySet(),
                                    favoriteErrorMessage = null,
                                    favoriteInfoMessage = null
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /** Arama metnini günceller ve kısa bir gecikmeyle listeyi yeniler. */
    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        searchJob = workScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            reloadBusinesses()
        }
    }

    /** Kategori filtresini açar/kapatır ve listeyi hemen yeniler. */
    fun toggleCategory(categoryId: String) {
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                selectedCategoryIds = toggleCategorySelection(
                    selectedCategoryIds = it.selectedCategoryIds,
                    categoryId = categoryId
                )
            )
        }
        reloadBusinesses()
    }

    /** Arama ve kategori filtrelerini temizler. */
    fun clearFilters() {
        searchJob?.cancel()
        _uiState.update {
            it.copy(searchQuery = "", selectedCategoryIds = emptySet())
        }
        reloadBusinesses()
    }

    /** Hata sonrası kategorileri ve listeyi yeniden yükler. */
    fun refresh() {
        if (!repository.isConfigured) return
        workScope.launch {
            if (_uiState.value.categories.isEmpty()) {
                loadInitialData()
            } else {
                loadBusinessesInternal()
            }
        }
    }

    /** Ekrana dönüldüğünde favori işletme kimliklerini Supabase'den yeniler. */
    fun refreshFavorites() {
        if (!repository.isConfigured || !favoriteRepository.isConfigured) return
        if (!_uiState.value.isSignedIn) return
        workScope.launch { loadFavoriteIdsInternal() }
    }

    /**
     * Karttaki favori düğmesi için işletmeyi favorilere ekler veya çıkarır.
     * Giriş yapılmamışsa işlem yapılmaz; arayüz giriş ekranına yönlendirir.
     */
    fun toggleFavorite(businessId: String) {
        val state = _uiState.value
        if (!state.isSignedIn) return
        if (!favoriteRepository.isConfigured) {
            _uiState.update {
                it.copy(
                    favoriteErrorMessage =
                        "Supabase yapılandırması eksik. Uygulama yöneticisine bildirin.",
                    favoriteInfoMessage = null
                )
            }
            return
        }
        if (businessId in state.favoriteInProgressIds) return
        val remove = businessId in state.favoriteBusinessIds

        // Sunucu yanıtını beklemeden karttaki durumu anında güncelle.
        _uiState.update {
            it.copy(
                favoriteBusinessIds = if (remove) {
                    it.favoriteBusinessIds - businessId
                } else {
                    it.favoriteBusinessIds + businessId
                },
                favoriteInProgressIds = it.favoriteInProgressIds + businessId,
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
                            favoriteInProgressIds =
                                current.favoriteInProgressIds - businessId,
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
                            favoriteBusinessIds = if (remove) {
                                current.favoriteBusinessIds + businessId
                            } else {
                                current.favoriteBusinessIds - businessId
                            },
                            favoriteInProgressIds =
                                current.favoriteInProgressIds - businessId,
                            favoriteErrorMessage = throwable.toUserMessage(
                                "Favori işlemi yapılamadı. Lütfen tekrar deneyin."
                            ),
                            favoriteInfoMessage = null
                        )
                    }
                }
        }
    }

    private suspend fun loadFavoriteIdsInternal() {
        favoriteRepository.getFavoriteBusinessIds()
            .onSuccess { favoriteIds ->
                if (_uiState.value.isSignedIn) {
                    _uiState.update { current ->
                        // Devam eden bir ekleme/çıkarma varsa onun yerel
                        // durumunu koru; eski sunucu yanıtı üzerine yazmasın.
                        val merged = favoriteIds.toMutableSet()
                        current.favoriteInProgressIds.forEach { id ->
                            if (id in current.favoriteBusinessIds) {
                                merged.add(id)
                            } else {
                                merged.remove(id)
                            }
                        }
                        current.copy(favoriteBusinessIds = merged)
                    }
                }
            }
            .onFailure { throwable ->
                if (_uiState.value.isSignedIn) {
                    _uiState.update {
                        it.copy(
                            favoriteErrorMessage = throwable.toUserMessage(
                                "Favori durumunuz yüklenemedi. Lütfen tekrar deneyin."
                            )
                        )
                    }
                }
            }
    }

    private suspend fun loadInitialData() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        val categoriesResult = repository.getServiceCategories()
        if (categoriesResult.isFailure) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = categoriesResult.exceptionOrNull()
                        .toUserMessage("Kategoriler yüklenemedi. Lütfen tekrar deneyin.")
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                categories = categoriesResult.getOrDefault(emptyList()),
                isLoading = true,
                errorMessage = null
            )
        }
        loadBusinessesInternal()
    }

    private fun reloadBusinesses() {
        loadJob?.cancel()
        loadJob = workScope.launch { loadBusinessesInternal() }
    }

    private suspend fun loadBusinessesInternal() {
        val state = _uiState.value
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        repository.getPublishedBusinesses(
            searchQuery = state.searchQuery,
            categoryIds = state.selectedCategoryIds
        )
            .onSuccess { businesses ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        businesses = businesses,
                        errorMessage = null
                    )
                }
            }
            .onFailure { throwable ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = throwable.toUserMessage(
                            "İşletmeler yüklenemedi. Lütfen tekrar deneyin."
                        )
                    )
                }
            }
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 350L

        /** Compose `viewModel()` için açık fabrika; yansıma ile kurulum yapılmaz. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { HomeViewModel() }
        }
    }
}
