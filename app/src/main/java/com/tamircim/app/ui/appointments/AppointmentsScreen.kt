package com.tamircim.app.ui.appointments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamircim.app.data.business.AppointmentDateTime
import com.tamircim.app.data.business.AppointmentStatus
import com.tamircim.app.data.business.CustomerAppointment
import com.tamircim.app.ui.common.AppointmentStatusBadge

/**
 * Kullanıcının kendi randevu taleplerinin listesi.
 *
 * Durumlar Türkçe gösterilir; yalnızca onay bekleyen randevular iptal
 * edilebilir. Oturum yoksa giriş yapmaya yönlendiren mesaj gösterilir.
 */
@Composable
fun AppointmentsScreen(
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AppointmentsViewModel = viewModel(factory = AppointmentsViewModel.Factory)
) {
    val uiState by viewModel.uiState.collectAsState()
    // Randevu listesini güncel tutmak için ekrana her girişte senkronize ol.
    // Ekran kompozisyona girince bir kez çalışır; recomposition tekrar istek üretmez.
    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    AppointmentsContent(
        uiState = uiState,
        onRetry = viewModel::refresh,
        onSignIn = onSignIn,
        onCancelAppointment = viewModel::cancelAppointment,
        modifier = modifier
    )
}

@Composable
private fun AppointmentsContent(
    uiState: AppointmentsUiState,
    onRetry: () -> Unit,
    onSignIn: () -> Unit,
    onCancelAppointment: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                text = "Randevularım",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Randevu taleplerinizi takip edin",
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

                    uiState.errorMessage != null && uiState.appointments.isEmpty() -> ErrorState(
                        message = uiState.errorMessage,
                        onRetry = onRetry,
                        modifier = Modifier.align(Alignment.Center)
                    )

                    uiState.isEmpty -> StateMessage(
                        text = "Henüz randevu talebiniz bulunmuyor. " +
                            "İşletme detayından yeni bir randevu talebi oluşturabilirsiniz.",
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
                        item(key = "appointments_status") {
                            FeedbackMessages(
                                errorMessage = uiState.errorMessage,
                                infoMessage = uiState.infoMessage
                            )
                        }
                        items(
                            items = uiState.appointments,
                            key = { appointment -> appointment.id }
                        ) { appointment ->
                            AppointmentCard(
                                appointment = appointment,
                                isCancelling =
                                    appointment.id in uiState.cancellingIds,
                                onCancel = {
                                    onCancelAppointment(appointment.id)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppointmentCard(
    appointment: CustomerAppointment,
    isCancelling: Boolean,
    onCancel: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = appointment.businessName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.size(8.dp))
                AppointmentStatusBadge(status = appointment.status)
            }

            val location = listOfNotNull(
                appointment.businessDistrict?.takeIf { it.isNotBlank() },
                appointment.businessCity?.takeIf { it.isNotBlank() }
            ).joinToString(", ")
            if (location.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = location,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Tarih: " +
                    AppointmentDateTime.formatForDisplay(appointment.requestedAt),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Durum: ${AppointmentStatus.label(appointment.status)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            appointment.customerNote?.takeIf { it.isNotBlank() }?.let { note ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Açıklama: $note",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (AppointmentStatus.canCustomerCancel(appointment.status)) {
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !isCancelling,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isCancelling) {
                            "İptal Ediliyor..."
                        } else {
                            "Randevuyu İptal Et"
                        }
                    )
                }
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
        StateMessage(text = "Randevularınızı görmek için giriş yapın.")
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
