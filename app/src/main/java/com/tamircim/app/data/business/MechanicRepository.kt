package com.tamircim.app.data.business

import com.tamircim.app.data.auth.SupabaseNotConfiguredException
import com.tamircim.app.data.remote.SupabaseClientProvider
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Davet edilen kullanıcının bekleyen işletme daveti. */
data class PendingMechanicInvitation(
    val id: String,
    val businessId: String,
    val businessName: String,
    val businessCity: String?,
    val businessDistrict: String?,
    val invitedByName: String?,
    val createdAt: String
)

/** Ustanın bağlı olduğu işletme. */
data class LinkedBusiness(
    val id: String,
    val name: String,
    val city: String,
    val district: String?,
    val status: String,
    val role: String
)

/** Kullanıcının kendi usta profil bilgileri. */
data class MechanicProfile(
    val fullName: String? = null,
    val bio: String? = null,
    val experienceYears: Int? = null,
    val specialties: List<String> = emptyList()
)

/** Usta profilinde güncellenebilecek alanlar. */
data class MechanicProfileUpdate(
    val fullName: String,
    val bio: String?,
    val experienceYears: Int?,
    val specialties: List<String>
)

/**
 * Usta davetleri, usta profili ve bağlı işletmeler işlemleri.
 *
 * Yetkilendirme sunucuda RLS ve RPC'lerle sağlanır; kullanıcı yalnızca kendi
 * davetlerini, kendi profilini ve kendi üyeliklerini görebilir/değiştirebilir.
 */
interface MechanicRepository {
    val isConfigured: Boolean
    val isSignedIn: Boolean
    val currentUserId: String?
        get() = null
    fun observeSignedIn(): Flow<Boolean>
    suspend fun getPendingInvitations(): Result<List<PendingMechanicInvitation>>
    suspend fun respondToInvitation(invitationId: String, accept: Boolean): Result<Unit>
    suspend fun getMechanicProfile(): Result<MechanicProfile>
    suspend fun saveMechanicProfile(input: MechanicProfileUpdate): Result<Unit>
    suspend fun getLinkedBusinesses(): Result<List<LinkedBusiness>>
}

internal object MechanicRpcNames {
    const val LIST_MY_PENDING_INVITATIONS = "list_my_pending_business_invitations"
    const val RESPOND_INVITATION = "respond_business_invitation"
}

internal fun buildInvitationResponseRequest(
    invitationId: String,
    accept: Boolean
): JsonObject = buildJsonObject {
    put("p_invitation_id", invitationId)
    put("p_accept", accept)
}

internal fun buildMechanicProfileWriteRow(
    userId: String,
    input: MechanicProfileUpdate
): JsonObject {
    val normalizedBio = input.bio?.trim()?.takeIf { it.isNotEmpty() }
    val normalizedSpecialties = input.specialties
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
    return buildJsonObject {
        put("user_id", JsonPrimitive(userId))
        put("bio", normalizedBio?.let(::JsonPrimitive) ?: JsonNull)
        put(
            "experience_years",
            input.experienceYears?.let(::JsonPrimitive) ?: JsonNull
        )
        put("specialties", buildJsonArray {
            normalizedSpecialties.forEach { specialty -> add(JsonPrimitive(specialty)) }
        })
    }
}

@Serializable
private data class PendingMechanicInvitationRow(
    val id: String,
    @SerialName("business_id") val businessId: String,
    @SerialName("business_name") val businessName: String,
    @SerialName("business_city") val businessCity: String? = null,
    @SerialName("business_district") val businessDistrict: String? = null,
    @SerialName("invited_by_name") val invitedByName: String? = null,
    @SerialName("created_at") val createdAt: String
)

@Serializable
private data class ProfileNameRow(
    @SerialName("full_name") val fullName: String? = null
)

@Serializable
private data class MechanicProfileRow(
    val bio: String? = null,
    @SerialName("experience_years") val experienceYears: Int? = null,
    val specialties: List<String> = emptyList()
)

@Serializable
private data class MyMembershipRow(
    @SerialName("business_id") val businessId: String,
    val role: String,
    @SerialName("created_at") val createdAt: String
)

@Serializable
private data class LinkedBusinessRow(
    val id: String,
    val name: String,
    val city: String,
    val district: String? = null,
    val status: String
)

class SupabaseMechanicRepository(
    private val client: SupabaseClient? = SupabaseClientProvider.client
) : MechanicRepository {

    private val auth: Auth? = client?.auth
    private val postgrest: Postgrest? = client?.postgrest

    override val isConfigured: Boolean
        get() = client != null

    override val isSignedIn: Boolean
        get() = auth?.currentUserOrNull() != null

    override val currentUserId: String?
        get() = auth?.currentUserOrNull()?.id

    override fun observeSignedIn(): Flow<Boolean> {
        val currentAuth = auth ?: return flowOf(false)
        return currentAuth.sessionStatus.map { status ->
            status is SessionStatus.Authenticated
        }
    }

    override suspend fun getPendingInvitations(): Result<List<PendingMechanicInvitation>> =
        runOperation { currentPostgrest, currentAuth ->
            currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest
                .rpc(MechanicRpcNames.LIST_MY_PENDING_INVITATIONS, buildJsonObject {})
                .decodeList<PendingMechanicInvitationRow>()
                .map { row ->
                    PendingMechanicInvitation(
                        id = row.id,
                        businessId = row.businessId,
                        businessName = row.businessName,
                        businessCity = row.businessCity,
                        businessDistrict = row.businessDistrict,
                        invitedByName = row.invitedByName,
                        createdAt = row.createdAt
                    )
                }
        }

    override suspend fun respondToInvitation(
        invitationId: String,
        accept: Boolean
    ): Result<Unit> = runOperation { currentPostgrest, currentAuth ->
        currentAuth.currentUserOrNull()?.id
            ?: throw NotSignedInException()
        currentPostgrest.rpc(
            MechanicRpcNames.RESPOND_INVITATION,
            buildInvitationResponseRequest(invitationId, accept)
        )
        Unit
    }

    override suspend fun getMechanicProfile(): Result<MechanicProfile> =
        runOperation { currentPostgrest, currentAuth ->
            val userId = currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()

            val profileRows = currentPostgrest
                .from("profiles")
                .select(columns = Columns.list("full_name")) {
                    filter {
                        eq("id", userId)
                    }
                }
                .decodeList<ProfileNameRow>()

            val mechanicRows = currentPostgrest
                .from("mechanic_profiles")
                .select(columns = Columns.list("bio", "experience_years", "specialties")) {
                    filter {
                        eq("user_id", userId)
                    }
                }
                .decodeList<MechanicProfileRow>()

            val profile = profileRows.firstOrNull()
            val mechanic = mechanicRows.firstOrNull()
            MechanicProfile(
                fullName = profile?.fullName,
                bio = mechanic?.bio,
                experienceYears = mechanic?.experienceYears,
                specialties = mechanic?.specialties.orEmpty()
            )
        }

    override suspend fun saveMechanicProfile(
        input: MechanicProfileUpdate
    ): Result<Unit> = runOperation { currentPostgrest, currentAuth ->
        val userId = currentAuth.currentUserOrNull()?.id
            ?: throw NotSignedInException()
        val normalizedFullName = input.fullName.trim()
        val normalizedInput = input.copy(
            fullName = normalizedFullName,
            bio = input.bio?.trim()?.takeIf { it.isNotEmpty() },
            specialties = input.specialties
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        )

        currentPostgrest
            .from("profiles")
            .update({
                set("full_name", normalizedFullName)
            }) {
                filter {
                    eq("id", userId)
                }
            }

        currentPostgrest
            .from("mechanic_profiles")
            .upsert(
                buildJsonArray {
                    add(buildMechanicProfileWriteRow(userId, normalizedInput))
                }
            ) {
                onConflict = "user_id"
            }
        Unit
    }

    override suspend fun getLinkedBusinesses(): Result<List<LinkedBusiness>> =
        runOperation { currentPostgrest, currentAuth ->
            val userId = currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()

            val memberships = currentPostgrest
                .from("business_members")
                .select(columns = Columns.list("business_id", "role", "created_at")) {
                    filter {
                        eq("user_id", userId)
                    }
                    order("created_at", Order.ASCENDING)
                }
                .decodeList<MyMembershipRow>()

            val businessIds = memberships.map { it.businessId }.distinct()
            if (businessIds.isEmpty()) {
                emptyList()
            } else {
                val businessesById = currentPostgrest
                    .from("businesses")
                    .select(columns = Columns.list("id", "name", "city", "district", "status")) {
                        filter {
                            isIn("id", businessIds)
                        }
                    }
                    .decodeList<LinkedBusinessRow>()
                    .associateBy { it.id }

                memberships.mapNotNull { membership ->
                    businessesById[membership.businessId]?.let { business ->
                        LinkedBusiness(
                            id = business.id,
                            name = business.name,
                            city = business.city,
                            district = business.district,
                            status = business.status,
                            role = membership.role
                        )
                    }
                }.distinctBy { it.id }
            }
        }

    private suspend fun <T> runOperation(
        block: suspend (Postgrest, Auth) -> T
    ): Result<T> {
        val currentPostgrest = postgrest
        val currentAuth = auth
        if (client == null || currentPostgrest == null || currentAuth == null) {
            return Result.failure(SupabaseNotConfiguredException())
        }
        return try {
            Result.success(block(currentPostgrest, currentAuth))
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }
}
