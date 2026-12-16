package com.tamircim.app.ui.mechanic

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamircim.app.data.business.PendingMechanicInvitation
import com.tamircim.app.ui.components.ProfileMessageText
import com.tamircim.app.ui.components.ProfileStatusMessages
import com.tamircim.app.ui.components.ProfileSubScreenHeader

/**
 * Kullanıcıya gelen bekleyen usta davetlerini listeler; davetler kabul veya
 * red edilebilir. Davetler sunucudan yalnızca oturumdaki kullanıcı için gelir.
 */
@Composable
fun MechanicInvitationsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MechanicInvitationsViewModel = viewModel(
        factory = MechanicInvitationsViewModel.Factory
    )
) {
    val uiState by viewModel.uiState.collectAsState()

    LaunchedEffect(uiState.isConfigured, uiState.isSignedIn) {
        if (uiState.isConfigured && !uiState.isSignedIn) onBack()
    }

    MechanicInvitationsContent(
        uiState = uiState,
        onBack = onBack,
        onRetry = viewModel::refresh,
        onRespond = viewModel::respond,
        modifier = modifier
    )
}

@Composable
private fun MechanicInvitationsContent(
    uiState: MechanicInvitationsUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRespond: (String, Boolean) -> Unit,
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
            ProfileSubScreenHeader(title = "Davetlerim", onBack = onBack)

            when {
                !uiState.isConfigured -> ProfileMessageText(
                    text = "Supabase bağlantı bilgileri tanımlı değil. Uygulama " +
                        "yöneticisi local.properties dosyasına gerekli değerleri eklemelidir.",
                    isError = true
                )

                !uiState.isSignedIn -> ProfileMessageText(
                    text = "Davetlerinizi görmek için giriş yapmalısınız."
                )

                uiState.isLoading && uiState.invitations.isEmpty() -> {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(top = 24.dp)
                            .align(Alignment.CenterHorizontally)
                            .size(28.dp)
                    )
                }

                uiState.errorMessage != null && uiState.invitations.isEmpty() -> {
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

                else -> {
                    ProfileStatusMessages(
                        errorMessage = uiState.errorMessage,
                        infoMessage = uiState.infoMessage
                    )

                    if (uiState.showEmptyState) {
                        Spacer(modifier = Modifier.height(12.dp))
                        ProfileMessageText(
                            text = "Şu anda bekleyen davetiniz yok. İşletmeler size " +
                                "usta daveti gönderdiğinde burada görünecek."
                        )
                    } else {
                        Spacer(modifier = Modifier.height(8.dp))
                        uiState.invitations.forEach { invitation ->
                            InvitationCard(
                                invitation = invitation,
                                isResponding = uiState.respondingInvitationId == invitation.id,
                                isAnyResponding = uiState.isResponding,
                                onAccept = { onRespond(invitation.id, true) },
                                onReject = { onRespond(invitation.id, false) }
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }

                    if (uiState.errorMessage != null) {
                        OutlinedButton(
                            onClick = onRetry,
                            enabled = !uiState.isResponding,
                            modifier = Modifier
                                .padding(horizontal = 24.dp)
                                .align(Alignment.CenterHorizontally)
                        ) {
                            Text(text = "Yenile")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InvitationCard(
    invitation: PendingMechanicInvitation,
    isResponding: Boolean,
    isAnyResponding: Boolean,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    val enabled = !isAnyResponding
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 4.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = invitation.businessName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            val location = invitationBusinessLocation(invitation)
            if (location.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = location,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            invitationInviterLabel(invitation)?.let { inviterLabel ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = inviterLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (invitation.createdAt.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Davet tarihi: ${invitation.createdAt.take(10)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (isResponding) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = "Yanıtlanıyor...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onReject,
                        enabled = enabled,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(text = "Reddet")
                    }
                    Button(
                        onClick = onAccept,
                        enabled = enabled,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(text = "Kabul Et")
                    }
                }
            }
        }
    }
}
