package com.tamircim.app.ui.appointmentmanagement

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.tamircim.app.data.business.AppointmentDateTime
import com.tamircim.app.data.business.AppointmentStatus
import com.tamircim.app.data.business.BusinessAppointment
import com.tamircim.app.ui.common.AppointmentStatusBadge
import com.tamircim.app.ui.components.ProfileMessageText
import com.tamircim.app.ui.components.ProfileStatusMessages
import com.tamircim.app.ui.components.ProfileSubScreenHeader

private val STATUS_FILTER_OPTIONS: List<String> = listOf(
    AppointmentStatus.PENDING,
    AppointmentStatus.APPROVED,
    AppointmentStatus.REJECTED,
    AppointmentStatus.CANCELLED,
    AppointmentStatus.COMPLETED
)

/**
 * İşletme sahibinin kendi işletmesine gelen randevu taleplerini durumlarına
 * göre listelediği, bekleyenleri onaylayıp reddettiği ve onaylanmışları
 * tamamladığı ekran.
 *
 * Yalnızca kullanıcının sahip olduğu işletmeler seçilebilir. Müşteri adı ve
 * iletişim bilgileri sunucudaki güvenli RPC üzerinden yalnızca ilgili işletme
 * sahibine döner.
 */
@Composable
fun BusinessAppointmentsScreen(
    onBack: () -> Unit,
    initialBusinessId: String? = null,
    modifier: Modifier = Modifier,
    viewModel: BusinessAppointmentsViewModel = viewModel(
        factory = BusinessAppointmentsViewModel.Factory
    )
) {
    val uiState by viewModel.uiState.collectAsState()

    LaunchedEffect(initialBusinessId) {
        viewModel.preferBusiness(initialBusinessId)
    }
    LaunchedEffect(uiState.isConfigured, uiState.isSignedIn) {
        if (uiState.isConfigured && !uiState.isSignedIn) onBack()
    }

    BusinessAppointmentsContent(
        uiState = uiState,
        onBack = onBack,
        onRetry = viewModel::refresh,
        onSelectBusiness = viewModel::selectBusiness,
        onSelectFilter = viewModel::selectStatusFilter,
        onApprove = viewModel::approveAppointment,
        onReject = viewModel::rejectAppointment,
        onComplete = viewModel::completeAppointment,
        modifier = modifier
    )
}

@Composable
private fun BusinessAppointmentsContent(
    uiState: BusinessAppointmentsUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onSelectBusiness: (String) -> Unit,
    onSelectFilter: (String?) -> Unit,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    onComplete: (String) -> Unit,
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
            ProfileSubScreenHeader(title = "Randevu Yönetimi", onBack = onBack)

            when {
                !uiState.isConfigured -> ProfileMessageText(
                    text = "Supabase bağlantı bilgileri tanımlı değil. Uygulama " +
                        "yöneticisi local.properties dosyasına gerekli değerleri eklemelidir.",
                    isError = true
                )

                !uiState.isSignedIn -> ProfileMessageText(
                    text = "Randevu yönetimi için giriş yapmalısınız."
                )

                uiState.isLoading && uiState.businesses.isEmpty() -> {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(top = 24.dp)
                            .align(Alignment.CenterHorizontally)
                            .size(28.dp)
                    )
                }

                uiState.errorMessage != null && uiState.businesses.isEmpty() -> {
                    ProfileMessageText(text = uiState.errorMessage, isError = true)
                    Button(
                        onClick = onRetry,
                        modifier = Modifier
                            .padding(horizontal = 24.dp)
                            .align(Alignment.CenterHorizontally)
                    ) {
                        Text(text = "Tekrar Dene")
                    }
                }

                uiState.businesses.isEmpty() -> ProfileMessageText(
                    text = "Henüz yönetebileceğiniz bir işletme bulunmuyor. " +
                        "Başvurunuz onaylandığında işletmenizin randevularını buradan yönetebilirsiniz."
                )

                else -> {
                    if (uiState.businesses.size > 1) {
                        BusinessSelector(
                            uiState = uiState,
                            onSelectBusiness = onSelectBusiness
                        )
                    }

                    val selectedBusiness = uiState.selectedBusiness
                    if (selectedBusiness != null) {
                        Text(
                            text = buildString {
                                append(selectedBusiness.name)
                                val location = listOfNotNull(
                                    selectedBusiness.city.takeIf { it.isNotBlank() },
                                    selectedBusiness.district?.takeIf { it.isNotBlank() }
                                ).joinToString(" / ")
                                if (location.isNotBlank()) append(" • $location")
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                        )
                    }

                    StatusFilterSelector(
                        selectedStatus = uiState.statusFilter,
                        onSelectFilter = onSelectFilter
                    )

                    if (uiState.appointments.isNotEmpty()) {
                        ProfileStatusMessages(
                            errorMessage = uiState.errorMessage,
                            infoMessage = uiState.infoMessage
                        )
                        if (uiState.errorMessage != null) {
                            TextButton(
                                onClick = onRetry,
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text(text = "Yenile")
                            }
                        }
                    }

                    when {
                        uiState.isLoadingAppointments && uiState.appointments.isEmpty() -> {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .padding(top = 24.dp)
                                    .align(Alignment.CenterHorizontally)
                                    .size(28.dp)
                            )
                        }

                        uiState.errorMessage != null && uiState.appointments.isEmpty() -> {
                            ProfileMessageText(text = uiState.errorMessage, isError = true)
                            Button(
                                onClick = onRetry,
                                modifier = Modifier
                                    .padding(horizontal = 24.dp)
                                    .align(Alignment.CenterHorizontally)
                            ) {
                                Text(text = "Tekrar Dene")
                            }
                        }

                        selectedBusiness == null -> ProfileMessageText(
                            text = "Önce yönetmek istediğiniz işletmeyi seçin."
                        )

                        uiState.appointments.isEmpty() -> ProfileMessageText(
                            text = "Bu işletme için henüz randevu talebi bulunmuyor."
                        )

                        uiState.filteredAppointments.isEmpty() -> ProfileMessageText(
                            text = "Seçili durumda randevu bulunmuyor."
                        )

                        else -> {
                            uiState.filteredAppointments.forEach { appointment ->
                                AppointmentManagementCard(
                                    appointment = appointment,
                                    isActionInProgress = uiState.isActionInProgress,
                                    isThisActionInProgress =
                                        uiState.activeActionAppointmentId == appointment.id,
                                    onApprove = { onApprove(appointment.id) },
                                    onReject = { onReject(appointment.id) },
                                    onComplete = { onComplete(appointment.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BusinessSelector(
    uiState: BusinessAppointmentsUiState,
    onSelectBusiness: (String) -> Unit
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        uiState.businesses.forEach { business ->
            FilterChip(
                selected = business.id == uiState.selectedBusinessId,
                onClick = { onSelectBusiness(business.id) },
                enabled = !uiState.isActionInProgress,
                label = { Text(text = business.name) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusFilterSelector(
    selectedStatus: String?,
    onSelectFilter: (String?) -> Unit
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        FilterChip(
            selected = selectedStatus == null,
            onClick = { onSelectFilter(null) },
            label = { Text(text = "Tümü") }
        )
        STATUS_FILTER_OPTIONS.forEach { status ->
            FilterChip(
                selected = selectedStatus == status,
                onClick = { onSelectFilter(status) },
                label = { Text(text = AppointmentStatus.label(status)) }
            )
        }
    }
}

@Composable
private fun AppointmentManagementCard(
    appointment: BusinessAppointment,
    isActionInProgress: Boolean,
    isThisActionInProgress: Boolean,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    onComplete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = customerDisplayName(appointment),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.size(8.dp))
                AppointmentStatusBadge(status = appointment.status)
            }

            Spacer(modifier = Modifier.height(8.dp))
            InfoLine(
                label = "Tarih",
                value = AppointmentDateTime.formatForDisplay(appointment.requestedAt)
            )
            InfoLine(label = "Telefon", value = appointment.customerPhone)
            InfoLine(label = "E-posta", value = appointment.customerEmail)
            if (
                appointment.customerPhone.isNullOrBlank() &&
                appointment.customerEmail.isNullOrBlank()
            ) {
                Text(
                    text = "Telefon veya e-posta bilgisi paylaşılmamış.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            InfoLine(label = "Açıklama", value = appointment.customerNote)

            when {
                AppointmentStatus.canOwnerReview(appointment.status) -> {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onReject,
                            enabled = !isActionInProgress,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(text = "Reddet")
                        }
                        Button(
                            onClick = onApprove,
                            enabled = !isActionInProgress,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = if (isThisActionInProgress) {
                                    "İşleniyor..."
                                } else {
                                    "Onayla"
                                }
                            )
                        }
                    }
                }

                AppointmentStatus.canOwnerComplete(appointment.status) -> {
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = onComplete,
                        enabled = !isActionInProgress,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isThisActionInProgress) {
                                "İşleniyor..."
                            } else {
                                "Tamamlandı Olarak İşaretle"
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(
    label: String,
    value: String?
) {
    val normalized = value?.trim()
    if (normalized.isNullOrEmpty()) return
    Text(
        text = "$label: $normalized",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Start,
        modifier = Modifier.padding(bottom = 4.dp)
    )
}
