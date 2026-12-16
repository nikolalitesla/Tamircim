package com.tamircim.app.ui.favorites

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamircim.app.data.business.BusinessSummary

/**
 * Kullanıcının favori işletmelerinin listesi.
 *
 * Oturum yoksa giriş yapmaya yönlendiren bir mesaj gösterilir. Favoriden çıkarma
 * işlemi başarılı olduğunda işletme listeden anında kaldırılır.
 */
@Composable
fun FavoritesScreen(
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FavoritesViewModel = viewModel(factory = FavoritesViewModel.Factory)
) {
    val uiState by viewModel.uiState.collectAsState()

    // Sekmeye her girişte Supabase'deki güncel favori listesiyle senkronize ol.
    // Ekran kompozisyona girince bir kez çalışır; recomposition tekrar istek üretmez.
    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    FavoritesContent(
        uiState = uiState,
        onRetry = viewModel::refresh,
        onSignIn = onSignIn,
        onRemoveFavorite = viewModel::removeFavorite,
        modifier = modifier
    )
}

@Composable
private fun FavoritesContent(
    uiState: FavoritesUiState,
    onRetry: () -> Unit,
    onSignIn: () -> Unit,
    onRemoveFavorite: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                text = "Favoriler",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Favori işletmeleriniz",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp)
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when {
                    !uiState.isConfigured -> StateMessage(
                        text = "Supabase bağlantı bilgileri tanımlı değil. Uygulama " +
                            "yöneticisi local.properties dosyasına gerekli değerleri eklemelidir.",
                        isError = true,
                        modifier = Modifier.align(Alignment.Center)
                    )

                    !uiState.isSignedIn -> SignInPrompt(
                        onSignIn = onSignIn,
                        modifier = Modifier.align(Alignment.Center)
                    )

                    uiState.isLoading -> CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(32.dp)
                    )

                    uiState.errorMessage != null && uiState.favorites.isEmpty() -> ErrorState(
                        message = uiState.errorMessage,
                        onRetry = onRetry,
                        modifier = Modifier.align(Alignment.Center)
                    )

                    uiState.isEmpty -> StateMessage(
                        text = "Henüz favori işletmeniz bulunmuyor. " +
                            "İşletme kartlarından veya detay sayfasından favori ekleyebilirsiniz.",
                        modifier = Modifier.align(Alignment.Center)
                    )

                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 24.dp,
                            top = 16.dp,
                            end = 24.dp,
                            bottom = 24.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item(key = "favorites_status") {
                            FeedbackMessages(
                                errorMessage = uiState.errorMessage,
                                infoMessage = uiState.infoMessage
                            )
                        }
                        items(
                            items = uiState.favorites,
                            key = { business -> business.id }
                        ) { business ->
                            FavoriteBusinessCard(
                                business = business,
                                isRemoving = business.id in uiState.removingBusinessIds,
                                onRemove = { onRemoveFavorite(business.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoriteBusinessCard(
    business: BusinessSummary,
    isRemoving: Boolean,
    onRemove: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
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
            business.description?.takeIf { it.isNotBlank() }?.let { description ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onRemove,
                enabled = !isRemoving,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (isRemoving) {
                        "Çıkarılıyor..."
                    } else {
                        "Favorilerden Çıkar"
                    }
                )
            }
        }
    }
}

@Composable
private fun SignInPrompt(
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        StateMessage(
            text = "Favori işletmelerinizi görmek için giriş yapın."
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onSignIn) {
            Text(text = "Giriş Yap")
        }
    }
}

@Composable
private fun ErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        StateMessage(text = message, isError = true)
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onRetry) {
            Text(text = "Tekrar Dene")
        }
    }
}

@Composable
private fun StateMessage(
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

@Composable
private fun FeedbackMessages(
    errorMessage: String?,
    infoMessage: String?
) {
    if (errorMessage != null) {
        StateMessage(text = errorMessage, isError = true)
    }
    if (infoMessage != null) {
        Text(
            text = infoMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
        )
    }
}
