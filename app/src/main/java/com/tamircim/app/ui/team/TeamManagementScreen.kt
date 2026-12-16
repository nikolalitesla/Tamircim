package com.tamircim.app.ui.team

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamircim.app.data.business.PendingTeamInvitation
import com.tamircim.app.data.business.TeamMember
import com.tamircim.app.ui.components.ProfileMessageText
import com.tamircim.app.ui.components.ProfileStatusMessages
import com.tamircim.app.ui.components.ProfileSubScreenHeader

/**
 * İşletme sahibinin seçili işletmesinin ekibini ve bekleyen davetlerini
 * yönettiği ekran.
 *
 * Yalnızca kullanıcının sahip olduğu işletmeler seçilebilir. Ekip üyeleri,
 * bekleyen davetler, davet gönderme/iptal ve usta çıkarma işlemleri sunucuda
 * sahiplik kontrolünden geçer.
 */
@Composable
fun TeamManagementScreen(
    onBack: () -> Unit,
    initialBusinessId: String? = null,
    modifier: Modifier = Modifier,
    viewModel: TeamManagementViewModel = viewModel(
        factory = TeamManagementViewModel.Factory
    )
) {
    val uiState by viewModel.uiState.collectAsState()
    var memberToRemove by remember { mutableStateOf<TeamMember?>(null) }

    // Ekip ve bekleyen davet verilerini güncel tutmak için ekrana her girişte senkronize ol.
    // Ekran kompozisyona girince bir kez çalışır; recomposition tekrar istek üretmez.
    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    LaunchedEffect(initialBusinessId) {
        viewModel.preferBusiness(initialBusinessId)
    }
    LaunchedEffect(uiState.isConfigured, uiState.isSignedIn) {
        if (uiState.isConfigured && !uiState.isSignedIn) onBack()
    }

    TeamManagementContent(
        uiState = uiState,
        onBack = onBack,
        onRetry = viewModel::refresh,
        onSelectBusiness = viewModel::selectBusiness,
        onInviteEmailChange = viewModel::updateInviteEmail,
        onInvite = viewModel::inviteMechanic,
        onCancelInvitation = viewModel::cancelInvitation,
        onRequestRemoveMember = { memberToRemove = it },
        modifier = modifier
    )

    val pendingRemoval = memberToRemove
    if (pendingRemoval != null) {
        AlertDialog(
            onDismissRequest = {
                if (!uiState.isActionInProgress) memberToRemove = null
            },
            title = { Text(text = "Üyeliği Sonlandır") },
            text = {
                Text(
                    text = "${teamMemberDisplayName(pendingRemoval)} adlı ustanın " +
                        "bu işletmedeki üyeliği sonlandırılacak. Bu işlem geri alınamaz."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        memberToRemove = null
                        viewModel.removeMechanic(pendingRemoval)
                    },
                    enabled = !uiState.isActionInProgress
                ) {
                    Text(text = "Sonlandır")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { memberToRemove = null },
                    enabled = !uiState.isActionInProgress
                ) {
                    Text(text = "Vazgeç")
                }
            }
        )
    }
}

@Composable
private fun TeamManagementContent(
    uiState: TeamManagementUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onSelectBusiness: (String) -> Unit,
    onInviteEmailChange: (String) -> Unit,
    onInvite: () -> Unit,
    onCancelInvitation: (String) -> Unit,
    onRequestRemoveMember: (TeamMember) -> Unit,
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
            ProfileSubScreenHeader(title = "Ekip Yönetimi", onBack = onBack)

            when {
                !uiState.isConfigured -> ProfileMessageText(
                    text = "Supabase bağlantı bilgileri tanımlı değil. Uygulama " +
                        "yöneticisi local.properties dosyasına gerekli değerleri eklemelidir.",
                    isError = true
                )

                !uiState.isSignedIn -> ProfileMessageText(
                    text = "Ekip yönetimi için giriş yapmalısınız."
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
                        "Başvurunuz onaylandığında işletmenizin ekibini buradan yönetebilirsiniz."
                )

                else -> {
                    ProfileStatusMessages(
                        errorMessage = uiState.errorMessage,
                        infoMessage = uiState.infoMessage
                    )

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

                    if (uiState.errorMessage != null && selectedBusiness != null) {
                        TextButton(
                            onClick = onRetry,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text(text = "Yenile")
                        }
                    }

                    TeamMembersSection(
                        uiState = uiState,
                        onRequestRemoveMember = onRequestRemoveMember
                    )
                    PendingInvitationsSection(
                        uiState = uiState,
                        onCancelInvitation = onCancelInvitation
                    )
                    InviteMechanicSection(
                        uiState = uiState,
                        onInviteEmailChange = onInviteEmailChange,
                        onInvite = onInvite
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BusinessSelector(
    uiState: TeamManagementUiState,
    onSelectBusiness: (String) -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) {
        Text(
            text = "İşletme Seçin",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(4.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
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
}

@Composable
private fun TeamMembersSection(
    uiState: TeamManagementUiState,
    onRequestRemoveMember: (TeamMember) -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(
            text = "Ekip Üyeleri",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(8.dp))
        when {
            uiState.isLoadingTeam && uiState.teamMembers.isEmpty() -> {
                CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(24.dp)
                )
            }

            uiState.teamMembers.isEmpty() -> ProfileMessageText(
                text = "Bu işletmede henüz ekip üyesi bulunmuyor."
            )

            else -> {
                uiState.teamMembers.forEach { member ->
                    TeamMemberCard(
                        member = member,
                        isActionInProgress = uiState.isActionInProgress,
                        onRequestRemove = { onRequestRemoveMember(member) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun TeamMemberCard(
    member: TeamMember,
    isActionInProgress: Boolean,
    onRequestRemove: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = teamMemberDisplayName(member),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = teamRoleLabel(member.role),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            val secondaryEmail = member.email
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.takeIf { !member.fullName.isNullOrBlank() }
            if (secondaryEmail != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = secondaryEmail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (member.joinedAt.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Katılım: ${member.joinedAt.take(10)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (canRemoveTeamMember(member)) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onRequestRemove,
                    enabled = !isActionInProgress,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Ekipten Çıkar")
                }
            }
        }
    }
}

@Composable
private fun PendingInvitationsSection(
    uiState: TeamManagementUiState,
    onCancelInvitation: (String) -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(
            text = "Bekleyen Davetler",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (uiState.pendingInvitations.isEmpty()) {
            ProfileMessageText(text = "Bekleyen davet bulunmuyor.")
        } else {
            uiState.pendingInvitations.forEach { invitation ->
                PendingInvitationCard(
                    invitation = invitation,
                    isActionInProgress = uiState.isActionInProgress,
                    onCancel = { onCancelInvitation(invitation.id) }
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun PendingInvitationCard(
    invitation: PendingTeamInvitation,
    isActionInProgress: Boolean,
    onCancel: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = pendingInvitationDisplayName(invitation),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            val secondaryEmail = invitation.invitedEmail
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.takeIf { !invitation.invitedFullName.isNullOrBlank() }
            if (secondaryEmail != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = secondaryEmail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (invitation.createdAt.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Gönderim: ${invitation.createdAt.take(10)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onCancel,
                enabled = !isActionInProgress,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = "Daveti İptal Et")
            }
        }
    }
}

@Composable
private fun InviteMechanicSection(
    uiState: TeamManagementUiState,
    onInviteEmailChange: (String) -> Unit,
    onInvite: () -> Unit
) {
    val enabled = !uiState.isActionInProgress && uiState.selectedBusiness != null
    Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(
            text = "Usta Daveti Gönder",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Kayıtlı kullanıcının e-posta adresini girin. Kullanıcı daveti " +
                "kabul ettiğinde işletmenizin ekibine usta olarak katılır.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = uiState.inviteEmail,
            onValueChange = onInviteEmailChange,
            label = { Text(text = "E-posta adresi") },
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Done
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        Button(
            onClick = onInvite,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = if (uiState.isActionInProgress) "İşlem sürüyor..." else "Davet Gönder")
        }
    }
}
