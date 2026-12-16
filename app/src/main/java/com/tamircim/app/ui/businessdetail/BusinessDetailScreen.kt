package com.tamircim.app.ui.businessdetail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamircim.app.data.business.BusinessDetail
import com.tamircim.app.data.business.ReviewTarget
import com.tamircim.app.ui.reviews.ReviewsSection
import com.tamircim.app.ui.reviews.ReviewsViewModel

/**
 * Yayınlanmış bir işletmenin herkese açık detay ekranı.
 *
 * Telefon ve e-posta bilgileri yalnızca oturum açmış kullanıcılara gösterilir;
 * oturum açmış kullanıcı işletmeyi favorilere ekleyebilir/çıkarabilir ve
 * tarih, saat, açıklama ile randevu talebi oluşturabilir.
 */
@Composable
fun BusinessDetailScreen(
    businessId: String,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BusinessDetailViewModel = viewModel(
        key = "business_detail_$businessId",
        factory = BusinessDetailViewModel.factory(businessId)
    )
) {
    val uiState by viewModel.uiState.collectAsState()
    val reviewsViewModel: ReviewsViewModel = viewModel(
        key = "reviews_business_$businessId",
        factory = ReviewsViewModel.factory(ReviewTarget.Business(businessId))
    )

    // Ana sayfada favori değiştirilip detaya dönüldüğünde güncel durumu al.
    LaunchedEffect(Unit) {
        viewModel.refreshFavoriteStatus()
    }

    BackHandler(onBack = onBack)

    BusinessDetailContent(
        uiState = uiState,
        reviewsViewModel = reviewsViewModel,
        onBack = onBack,
        onRetry = viewModel::refresh,
        onSignIn = onSignIn,
        onToggleFavorite = viewModel::toggleFavorite,
        onAppointmentFormChange = viewModel::updateAppointmentForm,
        onCreateAppointment = viewModel::createAppointment,
        modifier = modifier
    )
}

@Composable
private fun BusinessDetailContent(
    uiState: BusinessDetailUiState,
    reviewsViewModel: ReviewsViewModel,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onSignIn: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAppointmentFormChange: ((AppointmentRequestForm) -> AppointmentRequestForm) -> Unit,
    onCreateAppointment: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            ScreenHeader(onBack = onBack)

            val business = uiState.business
            when {
                !uiState.isConfigured -> MessageText(
                    text = "Supabase bağlantı bilgileri tanımlı değil. Uygulama " +
                        "yöneticisi local.properties dosyasına gerekli değerleri eklemelidir.",
                    isError = true
                )

                uiState.isLoading -> CircularProgressIndicator(
                    modifier = Modifier
                        .padding(top = 32.dp)
                        .align(Alignment.CenterHorizontally)
                        .size(32.dp)
                )

                uiState.isNotFound -> MessageText(
                    text = "Bu işletme bulunamadı veya artık yayında değil."
                )

                uiState.errorMessage != null -> {
                    MessageText(text = uiState.errorMessage, isError = true)
                    Button(
                        onClick = onRetry,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .align(Alignment.CenterHorizontally)
                    ) {
                        Text(text = "Tekrar Dene")
                    }
                }

                business != null -> BusinessDetailBody(
                    uiState = uiState,
                    business = business,
                    reviewsViewModel = reviewsViewModel,
                    onSignIn = onSignIn,
                    onToggleFavorite = {
                        if (uiState.isSignedIn) onToggleFavorite() else onSignIn()
                    },
                    onAppointmentFormChange = onAppointmentFormChange,
                    onCreateAppointment = {
                        if (uiState.isSignedIn) onCreateAppointment() else onSignIn()
                    }
                )
            }
        }
    }
}

@Composable
private fun ScreenHeader(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, top = 16.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = onBack) {
            Text(text = "Geri")
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "İşletme Detayı",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
private fun BusinessDetailBody(
    uiState: BusinessDetailUiState,
    business: BusinessDetail,
    reviewsViewModel: ReviewsViewModel,
    onSignIn: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAppointmentFormChange: ((AppointmentRequestForm) -> AppointmentRequestForm) -> Unit,
    onCreateAppointment: () -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
        Text(
            text = business.name,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
        val location = listOfNotNull(
            business.district?.takeIf { it.isNotBlank() },
            business.city.takeIf { it.isNotBlank() }
        ).joinToString(", ")
        if (location.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = location,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }

        business.description?.takeIf { it.isNotBlank() }?.let { description ->
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        FavoriteToggleButton(
            isFavorite = uiState.isFavorite,
            isBusy = uiState.isFavoriteBusy,
            errorMessage = uiState.favoriteErrorMessage,
            infoMessage = uiState.favoriteInfoMessage,
            onToggle = onToggleFavorite
        )

        if (business.categoryNames.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            InfoCard(title = "Hizmet Kategorileri") {
                CategoryTags(categoryNames = business.categoryNames)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        InfoCard(title = "Adres") {
            InfoLine(label = "Adres", value = business.address)
            InfoLine(label = "İl", value = business.city)
            InfoLine(label = "İlçe", value = business.district)
        }

        Spacer(modifier = Modifier.height(12.dp))
        ContactCard(
            business = business,
            showContactInfo = uiState.showContactInfo,
            onSignIn = onSignIn
        )

        val hasLatitude = business.latitude != null
        val hasLongitude = business.longitude != null
        if (hasLatitude || hasLongitude) {
            Spacer(modifier = Modifier.height(12.dp))
            InfoCard(title = "Konum") {
                InfoLine(label = "Enlem", value = business.latitude?.toString())
                InfoLine(label = "Boylam", value = business.longitude?.toString())
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        AppointmentRequestCard(
            isSignedIn = uiState.isSignedIn,
            form = uiState.appointmentForm,
            isCreatingAppointment = uiState.isCreatingAppointment,
            errorMessage = uiState.appointmentErrorMessage,
            successMessage = uiState.appointmentSuccessMessage,
            onSignIn = onSignIn,
            onFormChange = onAppointmentFormChange,
            onCreateAppointment = onCreateAppointment
        )

        Spacer(modifier = Modifier.height(12.dp))
        ReviewsSection(
            viewModel = reviewsViewModel,
            onSignIn = onSignIn
        )
    }
}

@Composable
private fun ContactCard(
    business: BusinessDetail,
    showContactInfo: Boolean,
    onSignIn: () -> Unit
) {
    InfoCard(title = "İletişim") {
        if (!showContactInfo) {
            Text(
                text = "Telefon ve e-posta bilgilerini görmek için giriş yapın.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(onClick = onSignIn) {
                Text(text = "Giriş Yap")
            }
        } else {
            val hasPhone = !business.phone.isNullOrBlank()
            val hasEmail = !business.email.isNullOrBlank()
            if (!hasPhone && !hasEmail) {
                Text(
                    text = "Bu işletme için telefon veya e-posta bilgisi eklenmemiş.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                InfoLine(label = "Telefon", value = business.phone)
                InfoLine(label = "E-posta", value = business.email)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryTags(categoryNames: List<String>) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        categoryNames.forEach { name ->
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = MaterialTheme.shapes.small
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun InfoCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun InfoLine(
    label: String,
    value: String?
) {
    if (value.isNullOrBlank()) return
    Text(
        text = "$label: $value",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.height(4.dp))
}

@Composable
private fun MessageText(
    text: String,
    isError: Boolean = false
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
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp)
    )
}
