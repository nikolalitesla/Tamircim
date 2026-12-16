package com.tamircim.app.ui.business

import com.tamircim.app.data.business.BusinessApplication
import com.tamircim.app.data.business.BusinessApplicationDocument
import com.tamircim.app.data.business.BusinessApplicationDocumentUpload
import com.tamircim.app.data.business.BusinessApplicationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Başvuru ekranı türetilmiş durumlarının iş kuralları. */
class BusinessApplicationUiStateTest {

    private fun application(id: String = "app-1", status: String) = BusinessApplication(
        id = id,
        applicantId = "user-1",
        businessName = "Test Oto",
        address = "Test Mahallesi 1. Sokak",
        city = "İstanbul",
        status = status,
        createdAt = "2026-12-16T10:00:00Z",
        updatedAt = "2026-12-16T10:00:00Z"
    )

    @Test
    fun `acik durumlarin tamami yeni basvuruyu engeller`() {
        val openStatuses = listOf(
            BusinessApplicationStatus.PENDING,
            BusinessApplicationStatus.UNDER_REVIEW,
            BusinessApplicationStatus.ADDITIONAL_DOCUMENTS_REQUIRED
        )
        openStatuses.forEach { status ->
            val state = BusinessApplicationUiState(applications = listOf(application(status = status)))
            assertTrue("Açık durum: $status", state.hasOpenApplication)
            assertFalse("Açık durum: $status", state.hasApprovedApplication)
            assertFalse("Açık durum: $status", state.canCreateNewApplication)
        }
    }

    @Test
    fun `onayli basvuru yeni basvuruyu engeller`() {
        val state = BusinessApplicationUiState(
            applications = listOf(application(status = BusinessApplicationStatus.APPROVED))
        )
        assertFalse(state.hasOpenApplication)
        assertTrue(state.hasApprovedApplication)
        assertFalse(state.canCreateNewApplication)
    }

    @Test
    fun `reddedilmis basvuru sonrasi yeni basvuru acilabilir`() {
        val state = BusinessApplicationUiState(
            applications = listOf(application(status = BusinessApplicationStatus.REJECTED))
        )
        assertFalse(state.hasOpenApplication)
        assertFalse(state.hasApprovedApplication)
        assertTrue(state.canCreateNewApplication)
    }

    @Test
    fun `belgeler basvuruya gore filtrelenir`() {
        val documents = listOf(
            document(id = "doc-1", applicationId = "app-1"),
            document(id = "doc-2", applicationId = "app-2"),
            document(id = "doc-3", applicationId = "app-1")
        )
        val state = BusinessApplicationUiState(documents = documents)
        assertEquals(listOf("doc-1", "doc-3"), state.documentsFor("app-1").map { it.id })
        assertEquals(listOf("doc-2"), state.documentsFor("app-2").map { it.id })
        assertTrue(state.documentsFor("app-3").isEmpty())
    }

    @Test
    fun `resubmit belgeleri basvuruya gore dondurulur`() {
        val upload = BusinessApplicationDocumentUpload(
            fileName = "ek.pdf",
            mimeType = "application/pdf",
            bytes = "%PDF-1.7".toByteArray()
        )
        val state = BusinessApplicationUiState(
            selectedResubmitDocuments = mapOf("app-1" to listOf(upload))
        )
        assertEquals(listOf(upload), state.resubmitDocumentsFor("app-1"))
        assertTrue(state.resubmitDocumentsFor("app-2").isEmpty())
    }

    private fun document(id: String, applicationId: String) = BusinessApplicationDocument(
        id = id,
        applicationId = applicationId,
        fileName = "$id.pdf",
        mimeType = "application/pdf",
        fileSize = 1024L,
        createdAt = "2026-12-16T10:00:00Z"
    )
}
