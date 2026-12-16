package com.tamircim.app.ui.team

import com.tamircim.app.data.business.BusinessMemberRole
import com.tamircim.app.data.business.ManagedBusiness
import com.tamircim.app.data.business.PendingTeamInvitation
import com.tamircim.app.data.business.TeamMember

/** İşletme sahibinin ekip yönetimi ekranının değişmez durumu. */
data class TeamManagementUiState(
    val isConfigured: Boolean = false,
    val isSignedIn: Boolean = false,
    val isLoading: Boolean = false,
    val isLoadingTeam: Boolean = false,
    val isActionInProgress: Boolean = false,
    val businesses: List<ManagedBusiness> = emptyList(),
    val selectedBusinessId: String? = null,
    val teamMembers: List<TeamMember> = emptyList(),
    val pendingInvitations: List<PendingTeamInvitation> = emptyList(),
    val inviteEmail: String = "",
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {

    val selectedBusiness: ManagedBusiness?
        get() = businesses.firstOrNull { it.id == selectedBusinessId }
}

internal fun teamMemberDisplayName(member: TeamMember): String =
    member.fullName?.trim()?.takeIf { it.isNotEmpty() }
        ?: member.email?.trim()?.takeIf { it.isNotEmpty() }
        ?: "İsim bilgisi yok"

internal fun pendingInvitationDisplayName(invitation: PendingTeamInvitation): String =
    invitation.invitedFullName?.trim()?.takeIf { it.isNotEmpty() }
        ?: invitation.invitedEmail?.trim()?.takeIf { it.isNotEmpty() }
        ?: "İsim bilgisi yok"

internal fun teamRoleLabel(role: String): String = when (role) {
    BusinessMemberRole.OWNER -> "İşletme Sahibi"
    BusinessMemberRole.MECHANIC -> "Usta"
    else -> role.ifBlank { "Bilinmeyen rol" }
}

/** Yalnızca usta üyelikleri ekipten çıkarılabilir; işletme sahibi korunur. */
internal fun canRemoveTeamMember(member: TeamMember): Boolean =
    member.role == BusinessMemberRole.MECHANIC

internal fun validateInviteEmail(email: String): String? {
    val trimmed = email.trim()
    return when {
        trimmed.isEmpty() -> "E-posta adresi gerekli."
        trimmed.length > 254 || !INVITE_EMAIL_PATTERN.matches(trimmed) ->
            "Geçerli bir e-posta adresi girin."

        else -> null
    }
}

private val INVITE_EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
