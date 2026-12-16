package com.tamircim.app.ui.team

import com.tamircim.app.data.business.BusinessTeamRepository
import com.tamircim.app.data.business.ManagedBusiness
import com.tamircim.app.data.business.PendingTeamInvitation
import com.tamircim.app.data.business.TeamMember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ekip yönetimi ViewModel'inin yükleme, davet, iptal ve çıkarma davranışları. */
class TeamManagementViewModelTest {

    private val business = ManagedBusiness(
        id = "biz-1",
        name = "Test Oto",
        address = "Test Mahallesi 1. Sokak",
        city = "İstanbul",
        district = "Kadıköy",
        status = "published",
        createdAt = "2026-12-15T10:00:00Z",
        updatedAt = "2026-12-15T10:00:00Z"
    )

    private val owner = TeamMember(
        userId = "owner-1",
        fullName = "İşletme Sahibi",
        email = "owner@example.com",
        role = "owner",
        joinedAt = "2026-12-15T10:00:00Z"
    )

    private val mechanic = TeamMember(
        userId = "mech-1",
        fullName = "Ali Usta",
        email = "ali@example.com",
        role = "mechanic",
        joinedAt = "2026-12-15T11:00:00Z"
    )

    private val pendingInvitation = PendingTeamInvitation(
        id = "inv-1",
        businessId = "biz-1",
        invitedUserId = "invited-1",
        invitedFullName = "Veli Usta",
        invitedEmail = "veli@example.com",
        createdAt = "2026-12-15T12:00:00Z"
    )

    private fun viewModel(fake: FakeBusinessTeamRepository): TeamManagementViewModel =
        TeamManagementViewModel(repository = fake, testScope = kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined))

    @Test
    fun init_loadsOwnedBusinessTeamAndPendingInvitations() {
        val fake = FakeBusinessTeamRepository().apply {
            businesses = listOf(business)
            members = listOf(owner, mechanic)
            invitations = listOf(pendingInvitation)
        }
        val viewModel = viewModel(fake)
        val state = viewModel.uiState.value

        assertEquals(listOf(business), state.businesses)
        assertEquals("biz-1", state.selectedBusinessId)
        assertEquals(listOf(owner, mechanic), state.teamMembers)
        assertEquals(listOf(pendingInvitation), state.pendingInvitations)
        assertFalse(state.isLoading)
        assertFalse(state.isLoadingTeam)
        assertNull(state.errorMessage)
    }

    @Test
    fun invite_invalidEmail_doesNotCallRepository() {
        val fake = FakeBusinessTeamRepository().apply { businesses = listOf(business) }
        val viewModel = viewModel(fake)
        viewModel.updateInviteEmail("hatalı-eposta")
        viewModel.inviteMechanic()

        assertEquals(0, fake.inviteCalls)
        assertEquals("Geçerli bir e-posta adresi girin.", viewModel.uiState.value.errorMessage)
    }

    @Test
    fun invite_validEmail_trimsSendsAndRefreshesList() {
        val fake = FakeBusinessTeamRepository().apply {
            businesses = listOf(business)
            invitations = mutableListOf()
        }
        val viewModel = viewModel(fake)
        viewModel.updateInviteEmail("  yeni@example.com  ")
        fake.nextInvitations = listOf(pendingInvitation)
        viewModel.inviteMechanic()

        assertEquals(listOf("biz-1" to "yeni@example.com"), fake.inviteRequests)
        val state = viewModel.uiState.value
        assertEquals("", state.inviteEmail)
        assertEquals(listOf(pendingInvitation), state.pendingInvitations)
        assertEquals("Usta daveti gönderildi.", state.infoMessage)
        assertNull(state.errorMessage)
        assertFalse(state.isActionInProgress)
    }

    @Test
    fun invite_repositoryFailure_keepsEmailAndShowsFallbackError() {
        val fake = FakeBusinessTeamRepository().apply {
            businesses = listOf(business)
            failInvitations = true
        }
        val viewModel = viewModel(fake)
        viewModel.updateInviteEmail("usta@example.com")
        viewModel.inviteMechanic()

        val state = viewModel.uiState.value
        assertEquals("usta@example.com", state.inviteEmail)
        assertEquals("Davet gönderilemedi. Lütfen tekrar deneyin.", state.errorMessage)
        assertFalse(state.isActionInProgress)
    }

    @Test
    fun cancelInvitation_callsRepositoryAndRemovesInvitation() {
        val fake = FakeBusinessTeamRepository().apply {
            businesses = listOf(business)
            invitations = listOf(pendingInvitation)
        }
        val viewModel = viewModel(fake)
        viewModel.cancelInvitation("inv-1")

        assertEquals(listOf("inv-1"), fake.cancelledInvitations)
        assertTrue(viewModel.uiState.value.pendingInvitations.isEmpty())
        assertEquals("Davet iptal edildi.", viewModel.uiState.value.infoMessage)
    }

    @Test
    fun removeMechanic_removesOnlyMechanicAndBlocksOwner() {
        val fake = FakeBusinessTeamRepository().apply {
            businesses = listOf(business)
            members = listOf(owner, mechanic)
        }
        val viewModel = viewModel(fake)

        viewModel.removeMechanic(owner)
        assertEquals(0, fake.removeCalls.size)
        assertEquals("İşletme sahibi ekipten çıkarılamaz.", viewModel.uiState.value.errorMessage)

        viewModel.clearMessages()
        viewModel.removeMechanic(mechanic)
        assertEquals(listOf("biz-1" to "mech-1"), fake.removeCalls)
        assertEquals(listOf(owner), viewModel.uiState.value.teamMembers)
        assertEquals("Usta ekipten çıkarıldı.", viewModel.uiState.value.infoMessage)
    }

    @Test
    fun unknownInvitationAndUnownedBusiness_areRejectedClientSide() {
        val fake = FakeBusinessTeamRepository().apply { businesses = listOf(business) }
        val viewModel = viewModel(fake)

        viewModel.cancelInvitation("baska-davet")
        assertTrue(viewModel.uiState.value.errorMessage != null)
        assertEquals(0, fake.cancelledInvitations.size)

        viewModel.clearMessages()
        viewModel.selectBusiness("baska-isletme")
        assertEquals("biz-1", viewModel.uiState.value.selectedBusinessId)
        assertEquals(
            "Bu işletmenin ekibini yönetme yetkiniz yok.",
            viewModel.uiState.value.errorMessage
        )
    }

    @Test
    fun repositoryFailureOnTeamLoad_showsError() {
        val fake = FakeBusinessTeamRepository().apply {
            businesses = listOf(business)
            failTeam = true
        }
        val viewModel = viewModel(fake)
        val state = viewModel.uiState.value
        assertEquals(
            "Ekip üyeleri yüklenemedi. Lütfen tekrar deneyin.",
            state.errorMessage
        )
        assertFalse(state.isLoadingTeam)
    }

    private class FakeBusinessTeamRepository : BusinessTeamRepository {
        override val isConfigured: Boolean = true
        override val isSignedIn: Boolean = true
        var businesses: List<ManagedBusiness> = emptyList()
        var members: List<TeamMember> = emptyList()
        var invitations: List<PendingTeamInvitation> = emptyList()
        var nextInvitations: List<PendingTeamInvitation> = emptyList()
        var failTeam: Boolean = false
        var failInvitations: Boolean = false
        val inviteRequests = mutableListOf<Pair<String, String>>()
        val cancelledInvitations = mutableListOf<String>()
        val removeCalls = mutableListOf<Pair<String, String>>()
        var inviteCalls: Int = 0

        override fun observeSignedIn(): Flow<Boolean> = flowOf(true)

        override suspend fun getOwnedBusinesses(): Result<List<ManagedBusiness>> =
            Result.success(businesses)

        override suspend fun getTeamMembers(businessId: String): Result<List<TeamMember>> =
            if (failTeam) {
                Result.failure(IllegalStateException("boom"))
            } else {
                Result.success(members)
            }

        override suspend fun getPendingInvitations(
            businessId: String
        ): Result<List<PendingTeamInvitation>> =
            if (failInvitations) {
                Result.failure(IllegalStateException("boom"))
            } else {
                Result.success(nextInvitations.ifEmpty { invitations })
            }

        override suspend fun inviteMechanicByEmail(
            businessId: String,
            email: String
        ): Result<Unit> {
            inviteCalls++
            if (failInvitations) {
                return Result.failure(IllegalStateException("boom"))
            }
            inviteRequests.add(businessId to email)
            return Result.success(Unit)
        }

        override suspend fun cancelInvitation(invitationId: String): Result<Unit> {
            cancelledInvitations.add(invitationId)
            return Result.success(Unit)
        }

        override suspend fun removeMechanic(
            businessId: String,
            userId: String
        ): Result<Unit> {
            removeCalls.add(businessId to userId)
            return Result.success(Unit)
        }
    }
}
