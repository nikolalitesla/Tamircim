package com.tamircim.app.ui.mechanic

import com.tamircim.app.data.business.PendingMechanicInvitation

/** Usta davetleri ekranının değişmez durumu. */
data class MechanicInvitationsUiState(
    val isConfigured: Boolean = false,
    val isSignedIn: Boolean = false,
    val isLoading: Boolean = false,
    val respondingInvitationId: String? = null,
    val invitations: List<PendingMechanicInvitation> = emptyList(),
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {

    val isResponding: Boolean
        get() = respondingInvitationId != null

    val showEmptyState: Boolean
        get() = !isLoading && invitations.isEmpty() && errorMessage == null
}

internal fun invitationBusinessLocation(invitation: PendingMechanicInvitation): String =
    listOfNotNull(
        invitation.businessCity?.trim()?.takeIf { it.isNotEmpty() },
        invitation.businessDistrict?.trim()?.takeIf { it.isNotEmpty() }
    ).joinToString(" / ")

internal fun invitationInviterLabel(invitation: PendingMechanicInvitation): String? =
    invitation.invitedByName?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { "Davet eden: $it" }
