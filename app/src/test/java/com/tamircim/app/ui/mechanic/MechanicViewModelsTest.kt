package com.tamircim.app.ui.mechanic

import com.tamircim.app.data.business.LinkedBusiness
import com.tamircim.app.data.business.MechanicProfile
import com.tamircim.app.data.business.MechanicProfileUpdate
import com.tamircim.app.data.business.MechanicRepository
import com.tamircim.app.data.business.PendingMechanicInvitation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Usta davetleri ve usta profili ViewModel davranışlarını doğrular. */
class MechanicViewModelsTest {

    private val invitation = PendingMechanicInvitation(
        id = "inv-1",
        businessId = "biz-1",
        businessName = "Test Oto",
        businessCity = "İstanbul",
        businessDistrict = "Kadıköy",
        invitedByName = "Mehmet",
        createdAt = "2026-12-15T10:00:00Z"
    )

    private val linkedBusiness = LinkedBusiness(
        id = "biz-1",
        name = "Test Oto",
        city = "İstanbul",
        district = "Kadıköy",
        status = "published",
        role = "mechanic"
    )

    private fun scope() = CoroutineScope(Dispatchers.Unconfined)

    private fun invitationsViewModel(fake: FakeMechanicRepository) =
        MechanicInvitationsViewModel(repository = fake, testScope = scope())

    private fun profileViewModel(fake: FakeMechanicRepository) =
        MechanicProfileViewModel(repository = fake, testScope = scope())

    @Test
    fun invitations_init_loadsPendingInvitations() {
        val fake = FakeMechanicRepository().apply { invitations = listOf(invitation) }
        val viewModel = invitationsViewModel(fake)

        assertEquals(listOf(invitation), viewModel.uiState.value.invitations)
        assertFalse(viewModel.uiState.value.isLoading)
        assertFalse(viewModel.uiState.value.showEmptyState)
    }

    @Test
    fun invitations_accept_callsRepositoryAndRemovesInvitation() {
        val fake = FakeMechanicRepository().apply { invitations = listOf(invitation) }
        val viewModel = invitationsViewModel(fake)
        viewModel.respond("inv-1", accept = true)

        assertEquals(listOf("inv-1" to true), fake.responses)
        assertTrue(viewModel.uiState.value.invitations.isEmpty())
        assertEquals(
            "Davet kabul edildi. Artık işletmenin ekibindesiniz.",
            viewModel.uiState.value.infoMessage
        )
        assertFalse(viewModel.uiState.value.isResponding)
    }

    @Test
    fun invitations_reject_reportsRejectedMessage() {
        val fake = FakeMechanicRepository().apply { invitations = listOf(invitation) }
        val viewModel = invitationsViewModel(fake)
        viewModel.respond("inv-1", accept = false)

        assertEquals(listOf("inv-1" to false), fake.responses)
        assertTrue(viewModel.uiState.value.invitations.isEmpty())
        assertEquals("Davet reddedildi.", viewModel.uiState.value.infoMessage)
    }

    @Test
    fun invitations_unknownIdAndFailure_keepInvitationAndShowError() {
        val fake = FakeMechanicRepository().apply { invitations = listOf(invitation) }
        val viewModel = invitationsViewModel(fake)

        viewModel.respond("bilinmeyen", accept = true)
        assertEquals(0, fake.responses.size)
        assertTrue(viewModel.uiState.value.errorMessage != null)

        viewModel.clearMessages()
        fake.failRespond = true
        viewModel.respond("inv-1", accept = true)
        assertEquals(listOf(invitation), viewModel.uiState.value.invitations)
        assertEquals(
            "Davet yanıtlanamadı. Lütfen tekrar deneyin.",
            viewModel.uiState.value.errorMessage
        )
        assertFalse(viewModel.uiState.value.isResponding)
    }

    @Test
    fun profile_init_loadsProfileFieldsAndLinkedBusinesses() {
        val fake = FakeMechanicRepository().apply {
            profile = MechanicProfile(
                fullName = "Ali Usta",
                bio = "Motor ustası",
                experienceYears = 7,
                specialties = listOf("Motor", "Elektrik")
            )
            linkedBusinesses = listOf(linkedBusiness)
        }
        val viewModel = profileViewModel(fake)
        val state = viewModel.uiState.value

        assertEquals("Ali Usta", state.fullName)
        assertEquals("Motor ustası", state.bio)
        assertEquals("7", state.experienceYears)
        assertEquals("Motor, Elektrik", state.specialtiesText)
        assertEquals(listOf(linkedBusiness), state.linkedBusinesses)
        assertFalse(state.isLoading)
        assertNull(state.errorMessage)
    }

    @Test
    fun profile_save_invalidForm_doesNotCallRepository() {
        val fake = FakeMechanicRepository()
        val viewModel = profileViewModel(fake)
        viewModel.updateFullName("   ")
        viewModel.save()

        assertEquals(0, fake.savedUpdates.size)
        assertEquals("Ad soyad gerekli.", viewModel.uiState.value.errorMessage)
    }

    @Test
    fun profile_save_validForm_sendsNormalizedUpdateAndShowsSuccess() {
        val fake = FakeMechanicRepository()
        val viewModel = profileViewModel(fake)
        viewModel.updateFullName("  Ali Usta  ")
        viewModel.updateBio("  Kısa tanıtım  ")
        viewModel.updateExperienceYears(" 5 ")
        viewModel.updateSpecialtiesText("Motor, Elektrik; Motor")
        viewModel.save()

        assertEquals(1, fake.savedUpdates.size)
        val update = fake.savedUpdates.single()
        assertEquals("Ali Usta", update.fullName)
        assertEquals("Kısa tanıtım", update.bio)
        assertEquals(5, update.experienceYears)
        assertEquals(listOf("Motor", "Elektrik"), update.specialties)

        val state = viewModel.uiState.value
        assertEquals("Ali Usta", state.fullName)
        assertEquals("5", state.experienceYears)
        assertEquals("Motor, Elektrik", state.specialtiesText)
        assertEquals("Usta profiliniz güncellendi.", state.infoMessage)
        assertFalse(state.isSaving)
    }

    @Test
    fun profile_saveFailure_keepsFormAndShowsError() {
        val fake = FakeMechanicRepository().apply { failSave = true }
        val viewModel = profileViewModel(fake)
        viewModel.updateFullName("Ali Usta")
        viewModel.save()

        val state = viewModel.uiState.value
        assertEquals("Ali Usta", state.fullName)
        assertEquals(
            "Usta profiliniz kaydedilemedi. Lütfen tekrar deneyin.",
            state.errorMessage
        )
        assertFalse(state.isSaving)
    }

    @Test
    fun profile_loadFailure_reportsProfileError() {
        val fake = FakeMechanicRepository().apply { failLoad = true }
        val viewModel = profileViewModel(fake)
        val state = viewModel.uiState.value

        assertEquals(
            "Usta profiliniz yüklenemedi. Lütfen tekrar deneyin.",
            state.errorMessage
        )
        assertFalse(state.isLoading)
    }

    private class FakeMechanicRepository : MechanicRepository {
        override val isConfigured: Boolean = true
        override val isSignedIn: Boolean = true
        var invitations: List<PendingMechanicInvitation> = emptyList()
        var profile: MechanicProfile = MechanicProfile()
        var linkedBusinesses: List<LinkedBusiness> = emptyList()
        var failRespond: Boolean = false
        var failSave: Boolean = false
        var failLoad: Boolean = false
        val responses = mutableListOf<Pair<String, Boolean>>()
        val savedUpdates = mutableListOf<MechanicProfileUpdate>()

        override fun observeSignedIn(): Flow<Boolean> = flowOf(true)

        override suspend fun getPendingInvitations(): Result<List<PendingMechanicInvitation>> =
            Result.success(invitations)

        override suspend fun respondToInvitation(
            invitationId: String,
            accept: Boolean
        ): Result<Unit> {
            if (failRespond) return Result.failure(IllegalStateException("boom"))
            responses.add(invitationId to accept)
            return Result.success(Unit)
        }

        override suspend fun getMechanicProfile(): Result<MechanicProfile> =
            if (failLoad) {
                Result.failure(IllegalStateException("boom"))
            } else {
                Result.success(profile)
            }

        override suspend fun saveMechanicProfile(
            input: MechanicProfileUpdate
        ): Result<Unit> {
            if (failSave) return Result.failure(IllegalStateException("boom"))
            savedUpdates.add(input)
            return Result.success(Unit)
        }

        override suspend fun getLinkedBusinesses(): Result<List<LinkedBusiness>> =
            Result.success(linkedBusinesses)
    }
}
