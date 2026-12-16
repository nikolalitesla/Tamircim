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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Uygulamada kontrol edilen kullanıcı rolü adları. */
object UserRoles {
    const val BUSINESS_OWNER = "business_owner"
    const val MECHANIC = "mechanic"
}

/** İşletme üyelik türleri. */
object BusinessMemberRole {
    const val OWNER = "owner"
    const val MECHANIC = "mechanic"
}

/** İşletme durumları (`businesses.status`). */
object BusinessStatus {
    const val PUBLISHED = "published"
    const val SUSPENDED = "suspended"
}

/**
 * Kullanıcının sahip olduğu işletme (`businesses` tablosu).
 *
 * `authenticated` rolüne verilen select kolonlarıyla sınırlıdır;
 * `application_id` istemciye açık olmadığı için burada yer almaz.
 */
@Serializable
data class ManagedBusiness(
    val id: String,
    val name: String,
    val description: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val address: String,
    val city: String,
    val district: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val status: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String
)

/**
 * İşletme sahibinin güncelleyebileceği alanlar.
 *
 * `status`, `application_id`, `id` ve tarih alanları bilinçli olarak yoktur;
 * bunlar veritabanında kolon yetkisi ve trigger ile korunur.
 */
data class BusinessUpdateInput(
    val name: String,
    val description: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val address: String,
    val city: String,
    val district: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

@Serializable
private data class UserRoleRow(
    val role: String
)

@Serializable
private data class BusinessMembershipRow(
    @SerialName("business_id") val businessId: String,
    val role: String
)

@Serializable
private data class BusinessCategoryRow(
    @SerialName("business_id") val businessId: String,
    @SerialName("category_id") val categoryId: String
)

@Serializable
private data class TeamMemberRow(
    @SerialName("user_id") val userId: String,
    @SerialName("full_name") val fullName: String? = null,
    val email: String? = null,
    val role: String,
    @SerialName("joined_at") val joinedAt: String
)

@Serializable
private data class PendingTeamInvitationRow(
    val id: String,
    @SerialName("business_id") val businessId: String,
    @SerialName("invited_user_id") val invitedUserId: String,
    @SerialName("invited_full_name") val invitedFullName: String? = null,
    @SerialName("invited_email") val invitedEmail: String? = null,
    @SerialName("created_at") val createdAt: String
)

/**
 * `authenticated` rolünün SELECT yetkisi bulunan ve istemcinin okuyabildiği
 * `businesses` kolonları.
 *
 * `application_id` bilinçli olarak listede yoktur. PostgREST'te çıplak
 * `select()` / `RETURNING *` tüm kolonları ister ve `application_id` için
 * SELECT yetkisi olmadığından 42501 hatası verir. Bu yüzden güncelleme ve
 * okuma sorguları her zaman bu açık kolon listesini kullanmalıdır.
 */
internal val MANAGED_BUSINESS_COLUMNS: List<String> = listOf(
    "id",
    "name",
    "description",
    "phone",
    "email",
    "address",
    "city",
    "district",
    "latitude",
    "longitude",
    "status",
    "created_at",
    "updated_at"
)

/**
 * İşletme sahibi işlemleri: rol okuma, sahip olunan işletmeleri listeleme ve
 * izin verilen alanların güncellenmesi.
 *
 * Yetkilendirme sunucuda RLS, kolon yetkileri ve trigger ile sağlanır:
 * - `user_roles`: kullanıcı yalnızca kendi rollerini okur.
 * - `business_members`: kullanıcı kendi üyeliklerini okur; yalnızca `owner`
 *   üyelikleri yönetilebilir işletme sayılır.
 * - `businesses`: güncelleme yalnızca `owner` için ve izinli kolonlarla mümkündür.
 */
class BusinessManagementRepository(
    private val client: SupabaseClient? = SupabaseClientProvider.client
) : BusinessTeamRepository {

    private val auth: Auth? = client?.auth
    private val postgrest: Postgrest? = client?.postgrest

    override val isConfigured: Boolean
        get() = client != null

    override val isSignedIn: Boolean
        get() = auth?.currentUserOrNull() != null

    /**
     * Oturumdaki Supabase Auth hesabının e-posta adresi.
     *
     * İşletmenin kayıtlı e-postası boşsa formda başlangıç değeri olarak kullanılır.
     */
    val currentUserEmail: String?
        get() = auth?.currentUserOrNull()?.email

    /** Oturum açık/kapalı durumundaki değişiklikleri yayınlar. */
    override fun observeSignedIn(): Flow<Boolean> {
        val currentAuth = auth ?: return flowOf(false)
        return currentAuth.sessionStatus.map { status ->
            status is SessionStatus.Authenticated
        }
    }

    /** Oturumdaki kullanıcının rollerini döndürür. */
    suspend fun getMyRoles(): Result<Set<String>> =
        runOperation { currentPostgrest, currentAuth ->
            val userId = currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest
                .from("user_roles")
                .select(columns = Columns.list("role")) {
                    filter {
                        eq("user_id", userId)
                    }
                }
                .decodeList<UserRoleRow>()
                .map { it.role }
                .toSet()
        }

    /**
     * Kullanıcının yalnızca `owner` üyeliği bulunan işletmeleri getirir.
     *
     * Üyelikler `role = 'owner'` filtresiyle okunur; işletme kayıtları yalnızca
     * bu üyeliklerdeki kimlikler için istenir. RLS ikinci bir güvenlik katmanıdır.
     */
    override suspend fun getOwnedBusinesses(): Result<List<ManagedBusiness>> =
        runOperation { currentPostgrest, currentAuth ->
            val userId = currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()

            val memberships = currentPostgrest
                .from("business_members")
                .select(columns = Columns.list("business_id", "role")) {
                    filter {
                        eq("user_id", userId)
                        eq("role", BusinessMemberRole.OWNER)
                    }
                    order("created_at", Order.ASCENDING)
                }
                .decodeList<BusinessMembershipRow>()

            val businessIds = memberships
                .filter { it.role == BusinessMemberRole.OWNER }
                .map { it.businessId }
                .distinct()

            if (businessIds.isEmpty()) {
                emptyList()
            } else {
                currentPostgrest
                    .from("businesses")
                    .select(
                        columns = Columns.list(MANAGED_BUSINESS_COLUMNS)
                    ) {
                        filter {
                            isIn("id", businessIds)
                        }
                        order("name", Order.ASCENDING)
                    }
                    .decodeList<ManagedBusiness>()
            }
        }

    /**
     * İşletmenin yalnızca izin verilen alanlarını günceller ve güncel kaydı döndürür.
     *
     * İstemci yalnızca `name, description, phone, email, address, city,
     * district, latitude, longitude` gönderir. `status`, `application_id`,
     * `id` ve tarihler gövdeye eklenmez.
     */
    suspend fun updateBusiness(
        businessId: String,
        input: BusinessUpdateInput
    ): Result<ManagedBusiness> =
        runOperation { currentPostgrest, currentAuth ->
            currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest
                .from("businesses")
                .update({
                    set("name", input.name)
                    if (input.description != null) {
                        set("description", input.description)
                    } else {
                        setToNull("description")
                    }
                    if (input.phone != null) {
                        set("phone", input.phone)
                    } else {
                        setToNull("phone")
                    }
                    if (input.email != null) {
                        set("email", input.email)
                    } else {
                        setToNull("email")
                    }
                    set("address", input.address)
                    set("city", input.city)
                    if (input.district != null) {
                        set("district", input.district)
                    } else {
                        setToNull("district")
                    }
                    if (input.latitude != null) {
                        set("latitude", input.latitude)
                    } else {
                        setToNull("latitude")
                    }
                    if (input.longitude != null) {
                        set("longitude", input.longitude)
                    } else {
                        setToNull("longitude")
                    }
                }) {
                    // RETURNING * yerine yalnızca SELECT yetkisi olan kolonlar
                    // istenir; aksi halde application_id nedeniyle 42501 oluşur.
                    select(columns = Columns.list(MANAGED_BUSINESS_COLUMNS))
                    filter {
                        eq("id", businessId)
                    }
                }
                .decodeSingle<ManagedBusiness>()
        }

    /**
     * Verilen işletmelerin mevcut kategori kimliklerini döndürür.
     *
     * Yalnızca kullanıcının erişebildiği işletmelerin satırları RLS
     * tarafından döndürülür; ekran tarafında sahip olunan işletme
     * kimlikleriyle çağrılır.
     */
    suspend fun getOwnedBusinessCategories(
        businessIds: List<String>
    ): Result<Map<String, Set<String>>> =
        runOperation { currentPostgrest, currentAuth ->
            currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            val distinctBusinessIds = businessIds.distinct()
            if (distinctBusinessIds.isEmpty()) {
                emptyMap()
            } else {
                currentPostgrest
                    .from("business_categories")
                    .select(columns = Columns.list("business_id", "category_id")) {
                        filter {
                            isIn("business_id", distinctBusinessIds)
                        }
                    }
                    .decodeList<BusinessCategoryRow>()
                    .groupBy({ it.businessId }, { it.categoryId })
                    .mapValues { (_, categoryIds) -> categoryIds.toSet() }
            }
        }

    /**
     * İşletmenin kategori listesini atomik olarak değiştirir.
     *
     * Yetki kontrolü hem RPC içinde hem de RLS insert/delete politikalarında
     * yapılır. Yalnızca işletme sahibi kendi işletmesini değiştirebilir.
     */
    suspend fun setBusinessCategories(
        businessId: String,
        categoryIds: Set<String>
    ): Result<Unit> =
        runOperation { currentPostgrest, currentAuth ->
            currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            val requestBody = buildJsonObject {
                put("p_business_id", businessId)
                put(
                    "p_category_ids",
                    buildJsonArray {
                        categoryIds.sorted().forEach { id -> add(JsonPrimitive(id)) }
                    }
                )
            }
            currentPostgrest.rpc("set_business_categories", requestBody)
            Unit
        }

    override suspend fun getTeamMembers(
        businessId: String
    ): Result<List<TeamMember>> =
        runOperation { currentPostgrest, currentAuth ->
            currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest
                .rpc(TeamRpcNames.LIST_BUSINESS_TEAM, buildBusinessIdRequest(businessId))
                .decodeList<TeamMemberRow>()
                .map { row ->
                    TeamMember(
                        userId = row.userId,
                        fullName = row.fullName,
                        email = row.email,
                        role = row.role,
                        joinedAt = row.joinedAt
                    )
                }
        }

    override suspend fun getPendingInvitations(
        businessId: String
    ): Result<List<PendingTeamInvitation>> =
        runOperation { currentPostgrest, currentAuth ->
            currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest
                .rpc(
                    TeamRpcNames.LIST_PENDING_INVITATIONS,
                    buildBusinessIdRequest(businessId)
                )
                .decodeList<PendingTeamInvitationRow>()
                .map { row ->
                    PendingTeamInvitation(
                        id = row.id,
                        businessId = row.businessId,
                        invitedUserId = row.invitedUserId,
                        invitedFullName = row.invitedFullName,
                        invitedEmail = row.invitedEmail,
                        createdAt = row.createdAt
                    )
                }
        }

    override suspend fun inviteMechanicByEmail(
        businessId: String,
        email: String
    ): Result<Unit> = runOperation { currentPostgrest, currentAuth ->
        currentAuth.currentUserOrNull()?.id
            ?: throw NotSignedInException()
        currentPostgrest.rpc(
            TeamRpcNames.INVITE_MECHANIC_BY_EMAIL,
            buildInviteByEmailRequest(businessId, email)
        )
        Unit
    }

    override suspend fun cancelInvitation(
        invitationId: String
    ): Result<Unit> = runOperation { currentPostgrest, currentAuth ->
        currentAuth.currentUserOrNull()?.id
            ?: throw NotSignedInException()
        currentPostgrest.rpc(
            TeamRpcNames.CANCEL_BUSINESS_INVITATION,
            buildCancelInvitationRequest(invitationId)
        )
        Unit
    }

    override suspend fun removeMechanic(
        businessId: String,
        userId: String
    ): Result<Unit> = runOperation { currentPostgrest, currentAuth ->
        currentAuth.currentUserOrNull()?.id
            ?: throw NotSignedInException()
        currentPostgrest.rpc(
            TeamRpcNames.REMOVE_BUSINESS_MECHANIC,
            buildRemoveMechanicRequest(businessId, userId)
        )
        Unit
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
