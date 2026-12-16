package com.tamircim.app.ui.appointmentmanagement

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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** İşletme sahibi randevu yönetimi ViewModel'inin davranışları. */
class BusinessAppointmentsViewModelTest {

    private val business1 = ManagedBusiness(
        id = "biz-1",
        name = "Test Oto",
        address = "Adres 1",
        city = "İstanbul",
        district = "Kadıköy",
        status = "published",
        createdAt = "2026-12-15T10:00:00Z",
        updatedAt = "2026-12-15T10:00:00Z"
    )
    private val business2 = business1.copy(id = "biz-2", name = "İkinci Oto")

    private val pending = BusinessAppointment(
        id = "appt-1",
        businessId = "biz-1",
        customerId = "user-1",
        customerFullName = "Ayşe Yılmaz",
        customerEmail = "ayse@example.com",
        customerPhone = "05551112233",
        requestedAt = "2026-12-20T11:30:00Z",
        customerNote = "Yağ değişimi",
        status = "pending",
        createdAt = "2026-12-15T10:00:00Z",
        updatedAt = "2026-12-15T10:00:00Z"
    )
    private val approved = pending.copy(id = "appt-2", status = "approved")
    private val rejected = pending.copy(id = "appt-3", status = "rejected")

    private fun viewModel(
        fake: FakeAppointmentRepository
    ): BusinessAppointmentsViewModel = BusinessAppointmentsViewModel(
        repository = fake,
        testScope = CoroutineScope(Dispatchers.Unconfined)
    )

    @Test
    fun init_loadsOwnedBusinessesAndTheirAppointments() {
        val fake = FakeAppointmentRepository().apply {
            businesses = listOf(business1)
            appointmentsByBusiness["biz-1"] = listOf(pending, approved)
        }
        val viewModel = viewModel(fake)
        val state = viewModel.uiState.value

        assertTrue(state.isSignedIn)
        assertEquals(listOf(business1), state.businesses)
        assertEquals("biz-1", state.selectedBusinessId)
        assertEquals(listOf(pending, approved), state.appointments)
        assertEquals("Ayşe Yılmaz", customerDisplayName(state.appointments.first()))
        assertFalse(state.isLoading)
        assertFalse(state.isLoadingAppointments)
    }

    @Test
    fun preferBusiness_selectsRequestedOwnedBusiness() {
        val fake = FakeAppointmentRepository().apply {
            businesses = listOf(business1, business2)
            appointmentsByBusiness["biz-1"] = listOf(pending)
            appointmentsByBusiness["biz-2"] = listOf(
                pending.copy(id = "appt-9", businessId = "biz-2")
            )
        }
        val viewModel = viewModel(fake)
        viewModel.preferBusiness("biz-2")

        val state = viewModel.uiState.value
        assertEquals("biz-2", state.selectedBusinessId)
        assertEquals(listOf("appt-9"), state.appointments.map { it.id })
    }

    @Test
    fun selectBusiness_unowned_isRejectedClientSide() {
        val fake = FakeAppointmentRepository().apply {
            businesses = listOf(business1)
            appointmentsByBusiness["biz-1"] = listOf(pending)
        }
        val viewModel = viewModel(fake)

        viewModel.selectBusiness("biz-baska")

        assertEquals("biz-1", viewModel.uiState.value.selectedBusinessId)
        assertEquals(
            "Bu işletmenin randevularını yönetme yetkiniz yok.",
            viewModel.uiState.value.errorMessage
        )
    }

    @Test
    fun statusFilter_filtersLocally() {
        val fake = FakeAppointmentRepository().apply {
            businesses = listOf(business1)
            appointmentsByBusiness["biz-1"] = listOf(pending, approved, rejected)
        }
        val viewModel = viewModel(fake)
        viewModel.selectStatusFilter("approved")

        assertEquals(listOf(approved), viewModel.uiState.value.filteredAppointments)
        viewModel.selectStatusFilter(null)
        assertEquals(3, viewModel.uiState.value.filteredAppointments.size)
    }

    @Test
    fun approvePending_updatesStatusAndBlocksDuplicateClicks() {
        val deferred = CompletableDeferred<Result<Unit>>()
        val fake = FakeAppointmentRepository().apply {
            businesses = listOf(business1)
            appointmentsByBusiness["biz-1"] = listOf(pending)
            pendingAction = deferred
        }
        val viewModel = viewModel(fake)

        viewModel.approveAppointment("appt-1")
        viewModel.approveAppointment("appt-1")
        assertEquals(1, fake.approveCalls)
        assertTrue(viewModel.uiState.value.isActionInProgress)

        deferred.complete(Result.success(Unit))

        val state = viewModel.uiState.value
        assertEquals("approved", state.appointments.single().status)
        assertFalse(state.isActionInProgress)
        assertNull(state.activeActionAppointmentId)
        assertEquals("Randevu onaylandı.", state.infoMessage)
    }

    @Test
    fun rejectPending_updatesStatusToRejected() {
        val fake = FakeAppointmentRepository().apply {
            businesses = listOf(business1)
            appointmentsByBusiness["biz-1"] = listOf(pending)
        }
        val viewModel = viewModel(fake)

        viewModel.rejectAppointment("appt-1")

        assertEquals(listOf("appt-1"), fake.rejectedIds)
        assertEquals("rejected", viewModel.uiState.value.appointments.single().status)
        assertEquals("Randevu reddedildi.", viewModel.uiState.value.infoMessage)
    }

    @Test
    fun completeApproved_updatesStatusToCompleted() {
        val fake = FakeAppointmentRepository().apply {
            businesses = listOf(business1)
            appointmentsByBusiness["biz-1"] = listOf(approved)
        }
        val viewModel = viewModel(fake)

        viewModel.completeAppointment("appt-2")

        assertEquals(listOf("appt-2"), fake.completedIds)
        assertEquals("completed", viewModel.uiState.value.appointments.single().status)
        assertEquals(
            "Randevu tamamlandı olarak işaretlendi.",
            viewModel.uiState.value.infoMessage
        )
    }

    @Test
    fun invalidStatusTransitions_areRejectedClientSide() {
        val fake = FakeAppointmentRepository().apply {
            businesses = listOf(business1)
            appointmentsByBusiness["biz-1"] = listOf(approved, pending)
        }
        val viewModel = viewModel(fake)

        viewModel.approveAppointment("appt-2")
        assertEquals(
            "Yalnızca onay bekleyen randevular onaylanabilir.",
            viewModel.uiState.value.errorMessage
        )
        viewModel.clearMessages()
        viewModel.completeAppointment("appt-1")
        assertEquals(
            "Yalnızca onaylanmış randevular tamamlanabilir.",
            viewModel.uiState.value.errorMessage
        )
        assertEquals(0, fake.approveCalls)
        assertEquals(0, fake.completeCalls)
    }

    @Test
    fun actionFailure_showsErrorAndUnlocks() {
        val fake = FakeAppointmentRepository().apply {
            businesses = listOf(business1)
            appointmentsByBusiness["biz-1"] = listOf(pending)
            failApprove = true
        }
        val viewModel = viewModel(fake)

        viewModel.approveAppointment("appt-1")

        val state = viewModel.uiState.value
        assertEquals("pending", state.appointments.single().status)
        assertEquals(
            "Randevu onaylanamadı. Lütfen tekrar deneyin.",
            state.errorMessage
        )
        assertFalse(state.isActionInProgress)
    }

    @Test
    fun sessionChange_clearsBusinessesAndAppointments() {
        val fake = FakeAppointmentRepository().apply {
            businesses = listOf(business1)
            appointmentsByBusiness["biz-1"] = listOf(pending)
        }
        val viewModel = viewModel(fake)
        assertTrue(viewModel.uiState.value.appointments.isNotEmpty())

        fake.setSignedIn(false)

        val state = viewModel.uiState.value
        assertFalse(state.isSignedIn)
        assertTrue(state.businesses.isEmpty())
        assertTrue(state.appointments.isEmpty())
        assertNull(state.selectedBusinessId)
    }

    @Test
    fun uiState_blankCustomerNameFallsBackToGenericLabel() {
        val anonymous = pending.copy(customerFullName = "   ")
        assertEquals("Müşteri", customerDisplayName(anonymous))
    }

    private class FakeAppointmentRepository : AppointmentRepository {
        override val isConfigured: Boolean = true
        override val isSignedIn: Boolean
            get() = signedInFlow.value
        private val signedInFlow = MutableStateFlow(true)
        var businesses: List<ManagedBusiness> = emptyList()
        val appointmentsByBusiness = mutableMapOf<String, List<BusinessAppointment>>()
        var pendingAction: CompletableDeferred<Result<Unit>>? = null
        var failApprove: Boolean = false
        var approveCalls: Int = 0
        var completeCalls: Int = 0
        val rejectedIds = mutableListOf<String>()
        val completedIds = mutableListOf<String>()

        fun setSignedIn(value: Boolean) {
            signedInFlow.value = value
        }

        override fun observeSignedIn(): Flow<Boolean> = signedInFlow

        override suspend fun getMyAppointments(): Result<List<CustomerAppointment>> =
            Result.success(emptyList())

        override suspend fun createAppointment(
            businessId: String,
            requestedAt: String,
            customerNote: String?
        ): Result<Unit> = Result.success(Unit)

        override suspend fun cancelAppointment(appointmentId: String): Result<Unit> =
            Result.success(Unit)

        override suspend fun getOwnedBusinesses(): Result<List<ManagedBusiness>> =
            Result.success(businesses)

        override suspend fun getBusinessAppointments(
            businessId: String
        ): Result<List<BusinessAppointment>> =
            Result.success(appointmentsByBusiness[businessId].orEmpty())

        override suspend fun approveAppointment(appointmentId: String): Result<Unit> {
            approveCalls++
            pendingAction?.let { return it.await() }
            return if (failApprove) {
                Result.failure(IllegalStateException("boom"))
            } else {
                Result.success(Unit)
            }
        }

        override suspend fun rejectAppointment(appointmentId: String): Result<Unit> {
            rejectedIds.add(appointmentId)
            return Result.success(Unit)
        }

        override suspend fun completeAppointment(appointmentId: String): Result<Unit> {
            completeCalls++
            completedIds.add(appointmentId)
            return Result.success(Unit)
        }
    }
}
