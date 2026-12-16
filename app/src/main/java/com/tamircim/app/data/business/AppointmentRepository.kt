package com.tamircim.app.data.business

import com.tamircim.app.data.auth.SupabaseNotConfiguredException
import com.tamircim.app.data.remote.SupabaseClientProvider
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

/** Randevu durumları (`appointments.status`). */
object AppointmentStatus {
    const val PENDING = "pending"
    const val APPROVED = "approved"
    const val REJECTED = "rejected"
    const val CANCELLED = "cancelled"
    const val COMPLETED = "completed"

    private fun normalize(status: String): String =
        status.trim().lowercase(Locale.ROOT)

    /** Durumun Türkçe kullanıcı etiketi. */
    fun label(status: String): String = when (normalize(status)) {
        PENDING -> "Onay Bekliyor"
        APPROVED -> "Onaylandı"
        REJECTED -> "Reddedildi"
        CANCELLED -> "İptal Edildi"
        COMPLETED -> "Tamamlandı"
        else -> status.ifBlank { "Bilinmiyor" }
    }

    /** Müşteri yalnızca henüz onaylanmamış (bekleyen) randevusunu iptal edebilir. */
    fun canCustomerCancel(status: String): Boolean = normalize(status) == PENDING

    /** İşletme sahibi yalnızca bekleyen randevuyu onaylayabilir/reddedebilir. */
    fun canOwnerReview(status: String): Boolean = normalize(status) == PENDING

    /** İşletme sahibi yalnızca onaylanmış randevuyu tamamlayabilir. */
    fun canOwnerComplete(status: String): Boolean = normalize(status) == APPROVED
}

/** Giriş yapan müşterinin kendi randevu kaydı. */
data class CustomerAppointment(
    val id: String,
    val businessId: String,
    val businessName: String,
    val businessCity: String?,
    val businessDistrict: String?,
    val requestedAt: String,
    val customerNote: String?,
    val status: String,
    val createdAt: String,
    val updatedAt: String
)

/** İşletme sahibinin kendi işletmesine ait randevu kaydı. */
data class BusinessAppointment(
    val id: String,
    val businessId: String,
    val customerId: String,
    val customerFullName: String?,
    val customerEmail: String?,
    val customerPhone: String?,
    val requestedAt: String,
    val customerNote: String?,
    val status: String,
    val createdAt: String,
    val updatedAt: String
)

/**
 * Müşteri randevuları ve işletme sahibi randevu yönetimi işlemleri.
 *
 * Yetkilendirme sunucuda RLS ve SECURITY DEFINER RPC'lerle sağlanır:
 * - Müşteri yalnızca kendi randevularını görür, oluşturur ve bekleyeni iptal eder.
 * - İşletme sahibi yalnızca sahip olduğu işletmenin randevularını görür ve
 *   durum akışına uygun işlemler yapar.
 * - Müşteri iletişim bilgileri yalnızca ilgili işletmenin sahibine döner.
 */
interface AppointmentRepository {
    val isConfigured: Boolean
    val isSignedIn: Boolean
    fun observeSignedIn(): Flow<Boolean>
    suspend fun getMyAppointments(): Result<List<CustomerAppointment>>
    suspend fun createAppointment(
        businessId: String,
        requestedAt: String,
        customerNote: String?
    ): Result<Unit>
    suspend fun cancelAppointment(appointmentId: String): Result<Unit>
    suspend fun getOwnedBusinesses(): Result<List<ManagedBusiness>>
    suspend fun getBusinessAppointments(businessId: String): Result<List<BusinessAppointment>>
    suspend fun approveAppointment(appointmentId: String): Result<Unit>
    suspend fun rejectAppointment(appointmentId: String): Result<Unit>
    suspend fun completeAppointment(appointmentId: String): Result<Unit>
}

internal object AppointmentRpcNames {
    const val CREATE = "create_appointment"
    const val LIST_MINE = "list_my_appointments"
    const val CANCEL = "cancel_appointment"
    const val LIST_BUSINESS = "list_business_appointments"
    const val APPROVE = "approve_appointment"
    const val REJECT = "reject_appointment"
    const val COMPLETE = "complete_appointment"
}

internal fun buildAppointmentCreateRequest(
    businessId: String,
    requestedAt: String,
    customerNote: String?
): JsonObject {
    val normalizedNote = customerNote?.trim()?.takeIf { it.isNotEmpty() }
    return buildJsonObject {
        put("p_business_id", businessId)
        put("p_requested_at", requestedAt)
        put(
            "p_customer_note",
            normalizedNote?.let(::JsonPrimitive) ?: JsonNull
        )
    }
}

internal fun buildAppointmentIdRequest(appointmentId: String): JsonObject =
    buildJsonObject {
        put("p_appointment_id", appointmentId)
    }

internal fun buildBusinessAppointmentListRequest(businessId: String): JsonObject =
    buildJsonObject {
        put("p_business_id", businessId)
    }

@Serializable
private data class CustomerAppointmentRow(
    val id: String,
    @SerialName("business_id") val businessId: String,
    @SerialName("business_name") val businessName: String,
    @SerialName("business_city") val businessCity: String? = null,
    @SerialName("business_district") val businessDistrict: String? = null,
    @SerialName("requested_at") val requestedAt: String,
    @SerialName("customer_note") val customerNote: String? = null,
    val status: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String
) {
    fun toModel(): CustomerAppointment = CustomerAppointment(
        id = id,
        businessId = businessId,
        businessName = businessName,
        businessCity = businessCity,
        businessDistrict = businessDistrict,
        requestedAt = requestedAt,
        customerNote = customerNote,
        status = status,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

@Serializable
private data class BusinessAppointmentRow(
    val id: String,
    @SerialName("business_id") val businessId: String,
    @SerialName("customer_id") val customerId: String,
    @SerialName("customer_full_name") val customerFullName: String? = null,
    @SerialName("customer_email") val customerEmail: String? = null,
    @SerialName("customer_phone") val customerPhone: String? = null,
    @SerialName("requested_at") val requestedAt: String,
    @SerialName("customer_note") val customerNote: String? = null,
    val status: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String
) {
    fun toModel(): BusinessAppointment = BusinessAppointment(
        id = id,
        businessId = businessId,
        customerId = customerId,
        customerFullName = customerFullName,
        customerEmail = customerEmail,
        customerPhone = customerPhone,
        requestedAt = requestedAt,
        customerNote = customerNote,
        status = status,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

class SupabaseAppointmentRepository(
    private val client: SupabaseClient? = SupabaseClientProvider.client
) : AppointmentRepository {

    private val auth: Auth? = client?.auth
    private val postgrest: Postgrest? = client?.postgrest
    private val businessManagementRepository: BusinessManagementRepository =
        BusinessManagementRepository(client)

    override val isConfigured: Boolean
        get() = client != null

    override val isSignedIn: Boolean
        get() = auth?.currentUserOrNull() != null

    override fun observeSignedIn(): Flow<Boolean> {
        val currentAuth = auth ?: return flowOf(false)
        return currentAuth.sessionStatus.map { status ->
            status is SessionStatus.Authenticated
        }
    }

    override suspend fun getMyAppointments(): Result<List<CustomerAppointment>> =
        runOperation { currentPostgrest, currentAuth ->
            currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest
                .rpc(AppointmentRpcNames.LIST_MINE, buildJsonObject {})
                .decodeList<CustomerAppointmentRow>()
                .map { it.toModel() }
        }

    override suspend fun createAppointment(
        businessId: String,
        requestedAt: String,
        customerNote: String?
    ): Result<Unit> = runOperation { currentPostgrest, currentAuth ->
        currentAuth.currentUserOrNull()?.id
            ?: throw NotSignedInException()
        currentPostgrest.rpc(
            AppointmentRpcNames.CREATE,
            buildAppointmentCreateRequest(businessId, requestedAt, customerNote)
        )
        Unit
    }

    override suspend fun cancelAppointment(appointmentId: String): Result<Unit> =
        runOperation { currentPostgrest, currentAuth ->
            currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest.rpc(
                AppointmentRpcNames.CANCEL,
                buildAppointmentIdRequest(appointmentId)
            )
            Unit
        }

    override suspend fun getOwnedBusinesses(): Result<List<ManagedBusiness>> =
        businessManagementRepository.getOwnedBusinesses()

    override suspend fun getBusinessAppointments(
        businessId: String
    ): Result<List<BusinessAppointment>> =
        runOperation { currentPostgrest, currentAuth ->
            currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest
                .rpc(
                    AppointmentRpcNames.LIST_BUSINESS,
                    buildBusinessAppointmentListRequest(businessId)
                )
                .decodeList<BusinessAppointmentRow>()
                .map { it.toModel() }
        }

    override suspend fun approveAppointment(appointmentId: String): Result<Unit> =
        runOperation { currentPostgrest, currentAuth ->
            currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest.rpc(
                AppointmentRpcNames.APPROVE,
                buildAppointmentIdRequest(appointmentId)
            )
            Unit
        }

    override suspend fun rejectAppointment(appointmentId: String): Result<Unit> =
        runOperation { currentPostgrest, currentAuth ->
            currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest.rpc(
                AppointmentRpcNames.REJECT,
                buildAppointmentIdRequest(appointmentId)
            )
            Unit
        }

    override suspend fun completeAppointment(appointmentId: String): Result<Unit> =
        runOperation { currentPostgrest, currentAuth ->
            currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest.rpc(
                AppointmentRpcNames.COMPLETE,
                buildAppointmentIdRequest(appointmentId)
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
