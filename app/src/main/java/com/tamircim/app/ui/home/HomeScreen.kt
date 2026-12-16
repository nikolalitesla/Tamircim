package com.tamircim.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamircim.app.data.business.BusinessSummary
import com.tamircim.app.data.business.ServiceCategory

/**
 * Ana sayfa: yayınlanmış işletmelerin aranabilir ve kategori filtrelenebilir
 * listesi.
 *
 * Giriş yapmadan da kullanılabilir. Liste yüklenirken gösterge, hata
 * durumunda "Tekrar Dene", sonuç yoksa bilgi mesajı gösterilir. İşletme
 * kartlarından favori ekleme/çıkarma yapılabilir; oturum yoksa giriş ekranına
 * yönlendirilir.
 */
@Composable
fun HomeScreen(
    onBusinessClick: (String) -> Unit = {},
    onSignIn: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory)
) {
    val uiState by viewModel.uiState.collectAsState()

    // Detaydan veya Favoriler sekmesinden dönüldüğünde favori durumunu senkronize et.
    LaunchedEffect(Unit) {
        viewModel.refreshFavorites()
    }

    HomeContent(
        uiState = uiState,
        onRetry = viewModel::refresh,
        onBusinessClick = onBusinessClick,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onToggleCategory = viewModel::toggleCategory,
        onClearFilters = viewModel::clearFilters,
        onToggleFavorite = { businessId ->
            if (uiState.isSignedIn) {
                viewModel.toggleFavorite(businessId)
            } else {
                onSignIn()
            }
        },
        modifier = modifier
    )
}

@Composable
private fun HomeContent(
    uiState: HomeUiState,
    onRetry: () -> Unit,
    onBusinessClick: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleCategory: (String) -> Unit,
    onClearFilters: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HomeHeader()
            SearchAndFilters(
                uiState = uiState,
                onSearchQueryChange = onSearchQueryChange,
                onToggleCategory = onToggleCategory,
                onClearFilters = onClearFilters
            )
            FavoriteFeedbackMessages(
                errorMessage = uiState.favoriteErrorMessage,
                infoMessage = uiState.favoriteInfoMessage
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when {
                    !uiState.isConfigured -> CenteredMessage(
                        text = "Supabase bağlantı bilgileri tanımlı değil. Uygulama " +
                            "yöneticisi local.properties dosyasına gerekli değerleri eklemelidir.",
                        isError = true,
                        modifier = Modifier.align(Alignment.Center)
                    )

                    uiState.isLoading -> CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(32.dp)
                    )

                    uiState.errorMessage != null -> ErrorContent(
                        message = uiState.errorMessage,
                        onRetry = onRetry,
                        modifier = Modifier.align(Alignment.Center)
                    )

                    uiState.businesses.isEmpty() -> CenteredMessage(
                        text = if (uiState.hasActiveFilters) {
                            "Aramanıza uygun işletme bulunamadı."
                        } else {
                            "Henüz yayınlanmış işletme bulunamadı."
                        },
                        modifier = Modifier.align(Alignment.Center)
                    )

                    else -> BusinessList(
                        businesses = uiState.businesses,
                        favoriteBusinessIds = uiState.favoriteBusinessIds,
                        favoriteInProgressIds = uiState.favoriteInProgressIds,
                        onBusinessClick = onBusinessClick,
                        onToggleFavorite = onToggleFavorite
                    )
                }
            }
        }
    }
}

@Composable
private fun FavoriteFeedbackMessages(
    errorMessage: String?,
    infoMessage: String?
) {
    if (errorMessage != null) {
        Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 4.dp)
        )
    }
    if (infoMessage != null) {
        Text(
            text = infoMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun HomeHeader() {
    Text(
        text = "Ana Sayfa",
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp)
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = "Yakınınızdaki onaylı oto tamir ve bakım servisleri",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp)
    )
}

@Composable
private fun SearchAndFilters(
    uiState: HomeUiState,
    onSearchQueryChange: (String) -> Unit,
    onToggleCategory: (String) -> Unit,
    onClearFilters: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
    ) {
        OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = onSearchQueryChange,
            label = { Text(text = "İşletme adı veya şehir ara") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        )

        if (uiState.categories.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            CategoryFilters(
                categories = uiState.categories,
                selectedCategoryIds = uiState.selectedCategoryIds,
                onToggleCategory = onToggleCategory
            )
        }

        if (uiState.hasActiveFilters) {
            TextButton(
                onClick = onClearFilters,
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                Text(text = "Filtreleri Temizle")
            }
        }
    }
}

@Composable
private fun CategoryFilters(
    categories: List<ServiceCategory>,
    selectedCategoryIds: Set<String>,
    onToggleCategory: (String) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(items = categories, key = { category -> category.id }) { category ->
            FilterChip(
                selected = category.id in selectedCategoryIds,
                onClick = { onToggleCategory(category.id) },
                label = { Text(text = category.name) }
            )
        }
    }
}

@Composable
private fun BusinessList(
    businesses: List<BusinessSummary>,
    favoriteBusinessIds: Set<String>,
    favoriteInProgressIds: Set<String>,
    onBusinessClick: (String) -> Unit,
    onToggleFavorite: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(items = businesses, key = { business -> business.id }) { business ->
            BusinessCard(
                business = business,
                isFavorite = business.id in favoriteBusinessIds,
                isFavoriteInProgress = business.id in favoriteInProgressIds,
                onClick = { onBusinessClick(business.id) },
                onToggleFavorite = { onToggleFavorite(business.id) }
            )
        }
    }
}

@Composable
private fun BusinessCard(
    business: BusinessSummary,
    isFavorite: Boolean,
    isFavoriteInProgress: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = business.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            val location = listOfNotNull(
                business.district?.takeIf { it.isNotBlank() },
                business.city.takeIf { it.isNotBlank() }
            ).joinToString(", ")
            if (location.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = location,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (business.categoryNames.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = business.categoryNames.joinToString(" • "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (business.address.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = business.address,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val description = business.description?.takeIf { it.isNotBlank() }
            if (description != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onToggleFavorite,
                enabled = !isFavoriteInProgress,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = when {
                        isFavoriteInProgress -> "İşleniyor..."
                        isFavorite -> "Favorilerden Çıkar"
                        else -> "Favorilere Ekle"
                    }
                )
            }
        }
    }
}

@Composable
private fun ErrorContent(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CenteredMessage(text = message, isError = true)
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onRetry) {
            Text(text = "Tekrar Dene")
        }
    }
}

@Composable
private fun CenteredMessage(
    text: String,
    isError: Boolean = false,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (isError) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        textAlign = TextAlign.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp)
    )
}
