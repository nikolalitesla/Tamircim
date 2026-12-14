package com.tamircim.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tamircim.app.data.auth.SupabaseNotConfiguredException
import com.tamircim.app.data.business.BusinessRepository
import io.github.jan.supabase.exceptions.HttpRequestException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Ana sayfadaki işletme listesinin durumunu yönetir.
 *
 * Liste ekran açıldığında bir kez yüklenir; hata durumunda kullanıcı
 * "Tekrar Dene" ile yeniden yükleyebilir.
 */
class HomeViewModel(
    private val repository: BusinessRepository = BusinessRepository()
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        HomeUiState(isConfigured = repository.isConfigured)
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        if (repository.isConfigured) {
            loadBusinesses()
        }
    }

    fun loadBusinesses() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.getPublishedBusinesses()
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
                            errorMessage = throwable.toUserMessage()
                        )
                    }
                }
        }
    }

    companion object {
        /** Compose `viewModel()` için açık fabrika; yansıma ile kurulum yapılmaz. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { HomeViewModel() }
        }
    }
}

private fun Throwable.toUserMessage(): String = when (this) {
    is SupabaseNotConfiguredException ->
        "Supabase yapılandırması eksik. Uygulama yöneticisine bildirin."

    is HttpRequestException ->
        "Sunucuya ulaşılamadı. İnternet bağlantınızı kontrol edin."

    else -> "İşletmeler yüklenemedi. Lütfen tekrar deneyin."
}
