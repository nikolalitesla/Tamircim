package com.tamircim.app.data.business

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ekip ve usta repository'sinin RPC adlarını ve istek gövdelerini doğrular.
 * Sunucu tarafı yetki kontrolleri RPC'lerde yapılır; burada istemcinin
 * beklenen parametreleri doğru isimlerle gönderdiği kontrol edilir.
 */
class TeamRepositoryRequestTest {

    @Test
    fun rpcNames_matchServerFunctions() {
        assertEquals(
            "invite_business_mechanic_by_email",
            TeamRpcNames.INVITE_MECHANIC_BY_EMAIL
        )
        assertEquals("list_business_team", TeamRpcNames.LIST_BUSINESS_TEAM)
        assertEquals(
            "list_business_pending_invitations",
            TeamRpcNames.LIST_PENDING_INVITATIONS
        )
        assertEquals(
            "remove_business_mechanic",
            TeamRpcNames.REMOVE_BUSINESS_MECHANIC
        )
        assertEquals(
            "cancel_business_invitation",
            TeamRpcNames.CANCEL_BUSINESS_INVITATION
        )
        assertEquals(
            "list_my_pending_business_invitations",
            MechanicRpcNames.LIST_MY_PENDING_INVITATIONS
        )
        assertEquals(
            "respond_business_invitation",
            MechanicRpcNames.RESPOND_INVITATION
        )
    }

    @Test
    fun inviteByEmailRequest_trimsEmailAndUsesExpectedKeys() {
        val body = buildInviteByEmailRequest("biz-1", "  usta@example.com  ")

        assertEquals("biz-1", body["p_business_id"]?.jsonPrimitive?.content)
        assertEquals("usta@example.com", body["p_email"]?.jsonPrimitive?.content)
        assertEquals(2, body.size)
    }

    @Test
    fun memberRequests_useBusinessAndUserKeys() {
        val businessBody = buildBusinessIdRequest("biz-2")
        assertEquals("biz-2", businessBody["p_business_id"]?.jsonPrimitive?.content)

        val removeBody = buildRemoveMechanicRequest("biz-2", "user-3")
        assertEquals("biz-2", removeBody["p_business_id"]?.jsonPrimitive?.content)
        assertEquals("user-3", removeBody["p_user_id"]?.jsonPrimitive?.content)

        val cancelBody = buildCancelInvitationRequest("inv-4")
        assertEquals("inv-4", cancelBody["p_invitation_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun invitationResponseRequest_sendsAcceptFlag() {
        val acceptBody = buildInvitationResponseRequest("inv-5", true)
        assertEquals("inv-5", acceptBody["p_invitation_id"]?.jsonPrimitive?.content)
        assertTrue(acceptBody["p_accept"]!!.jsonPrimitive.boolean)

        val rejectBody = buildInvitationResponseRequest("inv-5", false)
        assertFalse(rejectBody["p_accept"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun mechanicProfileWriteRow_normalizesOptionalFields() {
        val row = buildMechanicProfileWriteRow(
            userId = "user-1",
            input = MechanicProfileUpdate(
                fullName = "Ali Usta",
                bio = "   ",
                experienceYears = null,
                specialties = listOf(" Motor ", "Elektrik", "", "Motor", "Fren")
            )
        )

        assertEquals("user-1", row["user_id"]?.jsonPrimitive?.content)
        assertTrue(row["bio"] is JsonNull)
        assertTrue(row["experience_years"] is JsonNull)
        val specialties = row["specialties"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("Motor", "Elektrik", "Fren"), specialties)
    }

    @Test
    fun mechanicProfileWriteRow_keepsProvidedValues() {
        val row = buildMechanicProfileWriteRow(
            userId = "user-1",
            input = MechanicProfileUpdate(
                fullName = "Ayşe Usta",
                bio = "  Kaporta ustası  ",
                experienceYears = 12,
                specialties = listOf("Kaporta")
            )
        )

        val json = row.jsonObject
        assertEquals("Kaporta ustası", json["bio"]!!.jsonPrimitive.content)
        assertEquals("12", json["experience_years"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("Kaporta"),
            json["specialties"]!!.jsonArray.map { it.jsonPrimitive.content }
        )
    }

    @Test
    fun roleConstants_matchServerValues() {
        assertEquals("business_owner", UserRoles.BUSINESS_OWNER)
        assertEquals("mechanic", UserRoles.MECHANIC)
        assertEquals("owner", BusinessMemberRole.OWNER)
        assertEquals("mechanic", BusinessMemberRole.MECHANIC)
    }
}
