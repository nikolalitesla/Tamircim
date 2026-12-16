package com.tamircim.app.ui.appointments

import com.tamircim.app.data.business.AppointmentRepository
import com.tamircim.app.data.business.BusinessAppointment
import com.tamircim.app.data.business.CustomerAppointment
import com.tamircim.app.data.business.ManagedBusiness
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Müşteri randevuları ViewModel'inin listeleme ve iptal davranışları. */
class AppointmentsViewModelTest {

    private val pending = CustomerAppointment(
        id = "appt-1",
        businessId = "biz-1",
        businessName = "Test Oto",
        businessCity = "İstanbul",
        businessDistrict = "Kadıköy",
        requestedAt = "2026-12-20T11:30:00Z",
        customerNote = "Fren kontrolü",
        status = "pending",
        createdAt = "2026-12-15T10:00:00Z",
        updatedAt = "2026-12-15T10:00:00Z"
    )
    private val approved = pending.copy(id = "appt-2", status = "approved")

    private fun viewModel(fake: FakeAppointmentRepository): AppointmentsViewModel =
        AppointmentsViewModel(
            repository = fake,
            testScope = CoroutineScope(Dispatchers.Unconfined)
        )

    @Test
    fun init_loadsOnlyOwnAppointments() {
        val fake = FakeAppointmentRepository().apply {
            appointments = listOf(pending, approved)
        }
        val viewModel = viewModel(fake)
        val state = viewModel.uiState.value

        assertTrue(state.isSignedIn)
        assertEquals(listOf(pending, approved), state.appointments)
        assertFalse(state.isLoading)
        assertFalse(state.isEmpty)
    }

    @Test
    fun cancelAppointment_pending_updatesStatusAndBlocksDuplicateClicks() {
        val deferred = CompletableDeferred<Result<Unit>>()
        val fake = FakeAppointmentRepository().apply {
            appointments = listOf(pending)
            pendingCancel = deferred
        }
        val viewModel = viewModel(fake)

        viewModel.cancelAppointment("appt-1")
        viewModel.cancelAppointment("appt-1")
        assertEquals(1, fake.cancelCalls)
        assertTrue("appt-1" in viewModel.uiState.value.cancellingIds)

        deferred.complete(Result.success(Unit))

        val state = viewModel.uiState.value
        assertEquals("cancelled", state.appointments.single().status)
        assertFalse("appt-1" in state.cancellingIds)
        assertEquals("Randevu iptal edildi.", state.infoMessage)
    }

    @Test
    fun cancelAppointment_nonPending_isRejectedClientSide() {
        val fake = FakeAppointmentRepository().apply {
            appointments = listOf(approved)
        }
        val viewModel = viewModel(fake)

        viewModel.cancelAppointment("appt-2")

        assertTrue(fake.cancelCalls == 0)
        assertEquals(
            "Yalnızca onay bekleyen randevular iptal edilebilir.",
            viewModel.uiState.value.errorMessage
        )
        assertEquals("approved", viewModel.uiState.value.appointments.single().status)
    }

    @Test
    fun cancelAppointment_failure_keepsStatusAndShowsError() {
        val fake = FakeAppointmentRepository().apply {
            appointments = listOf(pending)
            failCancel = true
        }
        val viewModel = viewModel(fake)

        viewModel.cancelAppointment("appt-1")

        val state = viewModel.uiState.value
        assertEquals("pending", state.appointments.single().status)
        assertEquals(
            "Randevu iptal edilemedi. Lütfen tekrar deneyin.",
            state.errorMessage
        )
        assertFalse("appt-1" in state.cancellingIds)
    }

    @Test
    fun sessionChange_clearsPreviousUsersAppointments() {
        val fake = FakeAppointmentRepository().apply {
            appointments = listOf(pending)
        }
        val viewModel = viewModel(fake)
        assertTrue(viewModel.uiState.value.appointments.isNotEmpty())

        fake.setSignedIn(false)

        val state = viewModel.uiState.value
        assertFalse(state.isSignedIn)
        assertTrue(state.appointments.isEmpty())
        assertTrue(state.cancellingIds.isEmpty())
    }

    @Test
    fun emptyList_stateReportsEmpty() {
        val viewModel = viewModel(FakeAppointmentRepository())
        assertTrue(viewModel.uiState.value.isEmpty)
    }

    private class FakeAppointmentRepository : AppointmentRepository {
        override val isConfigured: Boolean = true
        override val isSignedIn: Boolean
            get() = signedInFlow.value
        private val signedInFlow = MutableStateFlow(true)
        var appointments: List<CustomerAppointment> = emptyList()
        var failCancel: Boolean = false
        var pendingCancel: CompletableDeferred<Result<Unit>>? = null
        var cancelCalls: Int = 0

        fun setSignedIn(value: Boolean) {
            signedInFlow.value = value
        }

        override fun observeSignedIn(): Flow<Boolean> = signedInFlow

        override suspend fun getMyAppointments(): Result<List<CustomerAppointment>> =
            Result.success(appointments)

        override suspend fun createAppointment(
            businessId: String,
            requestedAt: String,
            customerNote: String?
        ): Result<Unit> = Result.success(Unit)

        override suspend fun cancelAppointment(appointmentId: String): Result<Unit> {
            cancelCalls++
            val pending = pendingCancel
            if (pending != null) return pending.await()
            return if (failCancel) {
                Result.failure(IllegalStateException("boom"))
            } else {
                Result.success(Unit)
            }
        }

        override suspend fun getOwnedBusinesses(): Result<List<ManagedBusiness>> =
            Result.success(emptyList())

        override suspend fun getBusinessAppointments(
            businessId: String
        ): Result<List<BusinessAppointment>> = Result.success(emptyList())

        override suspend fun approveAppointment(appointmentId: String): Result<Unit> =
            Result.success(Unit)

        override suspend fun rejectAppointment(appointmentId: String): Result<Unit> =
            Result.success(Unit)

        override suspend fun completeAppointment(appointmentId: String): Result<Unit> =
            Result.success(Unit)
    }
}
