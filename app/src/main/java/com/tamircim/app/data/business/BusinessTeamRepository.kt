package com.tamircim.app.data.business

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** İşletme ekibindeki bir üye (owner veya mechanic). */
data class TeamMember(
    val userId: String,
    val fullName: String?,
    val email: String?,
    val role: String,
    val joinedAt: String
)

/** İşletme sahibinin işletmesine gönderdiği bekleyen usta daveti. */
data class PendingTeamInvitation(
    val id: String,
    val businessId: String,
    val invitedUserId: String,
    val invitedFullName: String?,
    val invitedEmail: String?,
    val createdAt: String
)

/**
 * İşletme sahibinin ekip yönetimi işlemleri.
 *
 * Yetkilendirme sunucuda RLS, kolon yetkileri ve SECURITY DEFINER RPC'lerle
 * sağlanır. Bu arayüz testlerde sahte bir uygulamayla değiştirilebilir.
 */
interface BusinessTeamRepository {
    val isConfigured: Boolean
    val isSignedIn: Boolean
    fun observeSignedIn(): Flow<Boolean>
    suspend fun getOwnedBusinesses(): Result<List<ManagedBusiness>>
    suspend fun getTeamMembers(businessId: String): Result<List<TeamMember>>
    suspend fun getPendingInvitations(businessId: String): Result<List<PendingTeamInvitation>>
    suspend fun inviteMechanicByEmail(businessId: String, email: String): Result<Unit>
    suspend fun cancelInvitation(invitationId: String): Result<Unit>
    suspend fun removeMechanic(businessId: String, userId: String): Result<Unit>
}

/** Sunucudaki ekip yönetimi RPC adları. */
internal object TeamRpcNames {
    const val INVITE_MECHANIC_BY_EMAIL = "invite_business_mechanic_by_email"
    const val LIST_BUSINESS_TEAM = "list_business_team"
    const val LIST_PENDING_INVITATIONS = "list_business_pending_invitations"
    const val REMOVE_BUSINESS_MECHANIC = "remove_business_mechanic"
    const val CANCEL_BUSINESS_INVITATION = "cancel_business_invitation"
}

internal fun buildBusinessIdRequest(businessId: String): JsonObject =
    buildJsonObject {
        put("p_business_id", businessId)
    }

internal fun buildInviteByEmailRequest(businessId: String, email: String): JsonObject =
    buildJsonObject {
        put("p_business_id", businessId)
        put("p_email", email.trim())
    }

internal fun buildCancelInvitationRequest(invitationId: String): JsonObject =
    buildJsonObject {
        put("p_invitation_id", invitationId)
    }

internal fun buildRemoveMechanicRequest(businessId: String, userId: String): JsonObject =
    buildJsonObject {
        put("p_business_id", businessId)
        put("p_user_id", userId)
    }
