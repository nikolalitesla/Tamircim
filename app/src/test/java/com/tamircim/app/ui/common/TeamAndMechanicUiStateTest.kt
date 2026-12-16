package com.tamircim.app.ui.common

import com.tamircim.app.data.business.PendingMechanicInvitation
import com.tamircim.app.data.business.PendingTeamInvitation
import com.tamircim.app.data.business.TeamMember
import com.tamircim.app.ui.auth.AuthUiState
import com.tamircim.app.ui.mechanic.MechanicInvitationsUiState
import com.tamircim.app.ui.mechanic.invitationBusinessLocation
import com.tamircim.app.ui.mechanic.invitationInviterLabel
import com.tamircim.app.ui.team.canRemoveTeamMember
import com.tamircim.app.ui.team.pendingInvitationDisplayName
import com.tamircim.app.ui.team.teamMemberDisplayName
import com.tamircim.app.ui.team.teamRoleLabel
import com.tamircim.app.ui.team.validateInviteEmail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ekip ve usta ekranlarının durum/etiket kurallarını doğrular. */
class TeamAndMechanicUiStateTest {

    @Test
    fun teamMemberDisplayName_usesFullNameThenEmailFallback() {
        val named = TeamMember(
            userId = "u1",
            fullName = "Ali Usta",
            email = "ali@example.com",
            role = "mechanic",
            joinedAt = "2026-12-15T10:00:00Z"
        )
        assertEquals("Ali Usta", teamMemberDisplayName(named))
        assertEquals(
            "ali@example.com",
            teamMemberDisplayName(named.copy(fullName = "   "))
        )
        assertEquals(
            "İsim bilgisi yok",
            teamMemberDisplayName(named.copy(fullName = null, email = ""))
        )
    }

    @Test
    fun pendingInvitationDisplayName_usesFullNameThenEmailFallback() {
        val invitation = PendingTeamInvitation(
            id = "inv-1",
            businessId = "b1",
            invitedUserId = "u2",
            invitedFullName = null,
            invitedEmail = "veli@example.com",
            createdAt = "2026-12-15T10:00:00Z"
        )
        assertEquals("veli@example.com", pendingInvitationDisplayName(invitation))
        assertEquals(
            "Veli Usta",
            pendingInvitationDisplayName(invitation.copy(invitedFullName = "Veli Usta"))
        )
    }

    @Test
    fun roleLabels_areTurkishAndOwnerCannotBeRemoved() {
        assertEquals("İşletme Sahibi", teamRoleLabel("owner"))
        assertEquals("Usta", teamRoleLabel("mechanic"))
        val owner = TeamMember("u1", "Sahip", null, "owner", "2026-12-15")
        val mechanic = owner.copy(userId = "u2", role = "mechanic")
        assertFalse(canRemoveTeamMember(owner))
        assertTrue(canRemoveTeamMember(mechanic))
    }

    @Test
    fun inviteEmailValidation_rejectsEmptyAndMalformed() {
        assertEquals("E-posta adresi gerekli.", validateInviteEmail("   "))
        assertEquals(
            "Geçerli bir e-posta adresi girin.",
            validateInviteEmail("gecersiz")
        )
        assertEquals(
            "Geçerli bir e-posta adresi girin.",
            validateInviteEmail("a@b")
        )
        assertNull(validateInviteEmail("  usta@example.com  "))
    }

    @Test
    fun invitationLocationAndInviterLabel_handleMissingFields() {
        val invitation = PendingMechanicInvitation(
            id = "inv-1",
            businessId = "b1",
            businessName = "Test Oto",
            businessCity = "İstanbul",
            businessDistrict = "Kadıköy",
            invitedByName = "Mehmet",
            createdAt = "2026-12-15T10:00:00Z"
        )
        assertEquals("İstanbul / Kadıköy", invitationBusinessLocation(invitation))
        assertEquals("Davet eden: Mehmet", invitationInviterLabel(invitation))
        assertEquals(
            "",
            invitationBusinessLocation(invitation.copy(businessCity = null, businessDistrict = " "))
        )
        assertNull(invitationInviterLabel(invitation.copy(invitedByName = "  ")))
    }

    @Test
    fun invitationsState_emptyStateOnlyWhenNotLoadingAndNoError() {
        val empty = MechanicInvitationsUiState(isSignedIn = true)
        assertTrue(empty.showEmptyState)

        assertFalse(empty.copy(isLoading = true).showEmptyState)
        assertFalse(empty.copy(errorMessage = "Hata").showEmptyState)
        assertFalse(
            empty.copy(
                invitations = listOf(
                    PendingMechanicInvitation(
                        id = "i1",
                        businessId = "b1",
                        businessName = "Test Oto",
                        businessCity = null,
                        businessDistrict = null,
                        invitedByName = null,
                        createdAt = "2026-12-15"
                    )
                )
            ).showEmptyState
        )
    }

    @Test
    fun authRoles_exposeOwnerAndMechanicFlags() {
        val anonymous = AuthUiState()
        assertFalse(anonymous.isBusinessOwner)
        assertFalse(anonymous.isMechanic)

        val mechanic = AuthUiState(roles = setOf("mechanic"))
        assertFalse(mechanic.isBusinessOwner)
        assertTrue(mechanic.isMechanic)

        val owner = AuthUiState(roles = setOf("business_owner"))
        assertTrue(owner.isBusinessOwner)
        assertFalse(owner.isMechanic)
    }
}
