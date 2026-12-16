package com.tamircim.app.data.business

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Randevu ve favori repository'lerinin RPC adlarını, istek gövdelerini ve
 * güvenli kolon listelerini doğrular.
 */
class AppointmentRepositoryRequestTest {

    @Test
    fun rpcNames_matchServerFunctions() {
        assertEquals("create_appointment", AppointmentRpcNames.CREATE)
        assertEquals("list_my_appointments", AppointmentRpcNames.LIST_MINE)
        assertEquals("cancel_appointment", AppointmentRpcNames.CANCEL)
        assertEquals("list_business_appointments", AppointmentRpcNames.LIST_BUSINESS)
        assertEquals("approve_appointment", AppointmentRpcNames.APPROVE)
        assertEquals("reject_appointment", AppointmentRpcNames.REJECT)
        assertEquals("complete_appointment", AppointmentRpcNames.COMPLETE)
    }

    @Test
    fun createRequest_trimsNoteAndUsesExpectedKeys() {
        val body = buildAppointmentCreateRequest(
            businessId = "biz-1",
            requestedAt = "2026-12-20T11:30:00Z",
            customerNote = "  Fren kontrolü  "
        )

        assertEquals("biz-1", body["p_business_id"]?.jsonPrimitive?.content)
        assertEquals(
            "2026-12-20T11:30:00Z",
            body["p_requested_at"]?.jsonPrimitive?.content
        )
        assertEquals("Fren kontrolü", body["p_customer_note"]?.jsonPrimitive?.content)
        assertEquals(3, body.size)
    }

    @Test
    fun createRequest_blankNoteBecomesJsonNull() {
        val body = buildAppointmentCreateRequest(
            businessId = "biz-1",
            requestedAt = "2026-12-20T11:30:00Z",
            customerNote = "   "
        )

        assertTrue(body["p_customer_note"] is JsonNull)
    }

    @Test
    fun appointmentIdRequest_usesAppointmentKey() {
        val body = buildAppointmentIdRequest("appt-9")
        assertEquals("appt-9", body["p_appointment_id"]?.jsonPrimitive?.content)
        assertEquals(1, body.size)
    }

    @Test
    fun businessAppointmentListRequest_usesBusinessKey() {
        val body = buildBusinessAppointmentListRequest("biz-2")
        assertEquals("biz-2", body["p_business_id"]?.jsonPrimitive?.content)
        assertEquals(1, body.size)
    }

    @Test
    fun statusLabels_areTurkish() {
        assertEquals("Onay Bekliyor", AppointmentStatus.label("pending"))
        assertEquals("Onaylandı", AppointmentStatus.label("approved"))
        assertEquals("Reddedildi", AppointmentStatus.label("rejected"))
        assertEquals("İptal Edildi", AppointmentStatus.label("cancelled"))
        assertEquals("Tamamlandı", AppointmentStatus.label("completed"))
        assertEquals("Bilinmiyor", AppointmentStatus.label(""))
    }

    @Test
    fun statusTransitions_matchWorkflowRules() {
        assertTrue(AppointmentStatus.canCustomerCancel("pending"))
        assertFalse(AppointmentStatus.canCustomerCancel("approved"))
        assertFalse(AppointmentStatus.canCustomerCancel("completed"))
        assertFalse(AppointmentStatus.canCustomerCancel("cancelled"))

        assertTrue(AppointmentStatus.canOwnerReview("pending"))
        assertFalse(AppointmentStatus.canOwnerReview("approved"))

        assertTrue(AppointmentStatus.canOwnerComplete("approved"))
        assertFalse(AppointmentStatus.canOwnerComplete("pending"))
    }

    @Test
    fun favoriteColumns_excludePrivateContactFields() {
        assertTrue(FAVORITE_BUSINESS_COLUMNS.contains("id"))
        assertTrue(FAVORITE_BUSINESS_COLUMNS.contains("category_names"))
        assertFalse(FAVORITE_BUSINESS_COLUMNS.contains("phone"))
        assertFalse(FAVORITE_BUSINESS_COLUMNS.contains("email"))
        assertFalse(FAVORITE_BUSINESS_COLUMNS.contains("status"))
    }

    @Test
    fun favoriteInsertRow_usesUserAndBusinessKeys() {
        val row = buildFavoriteInsertRow("user-1", "biz-3")
        assertEquals("user-1", row["user_id"]?.jsonPrimitive?.content)
        assertEquals("biz-3", row["business_id"]?.jsonPrimitive?.content)
        assertEquals(2, row.size)
    }

    @Test
    fun unknownRequest_hasNoUnexpectedKeys() {
        val body = buildJsonObject { put("p_test", "x") }
        assertEquals(1, body.size)
    }
}
