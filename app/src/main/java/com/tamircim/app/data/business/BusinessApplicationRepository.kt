package com.tamircim.app.data.business

import com.tamircim.app.data.auth.SupabaseNotConfiguredException
import com.tamircim.app.data.remote.SupabaseClientProvider
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Veritabanındaki başvuru durumları. */
object BusinessApplicationStatus {
    const val PENDING = "pending"
    const val APPROVED = "approved"
    const val REJECTED = "rejected"
}

/**
 * Kullanıcının kendi işletme başvurusu (`my_business_applications` görünümü).
 *
 * Görünümde admin alanları (admin_note, reviewed_by, reviewed_at) yoktur.
 */
@Serializable
data class BusinessApplication(
    val id: String,
    @SerialName("applicant_id") val applicantId: String,
    @SerialName("business_name") val businessName: String,
    val description: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val address: String,
    val city: String,
    val district: String? = null,
    val status: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String
)

/**
 * Yeni başvuru formunun alanları.
 *
 * `applicant_id`, `status` ve admin alanları burada YOKTUR; `applicant_id`
 * oturumdaki kullanıcıdan alınır, diğerlerini sunucu belirler.
 */
@Serializable
data class BusinessApplicationInput(
    @SerialName("business_name") val businessName: String,
    val description: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val address: String,
    val city: String,
    val district: String? = null
)

/** Veritabanına yazılan tam gövde: form alanları + oturumdaki kullanıcı kimliği. */
@Serializable
private data class BusinessApplicationInsert(
    @SerialName("applicant_id") val applicantId: String,
    @SerialName("business_name") val businessName: String,
    val description: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val address: String,
    val city: String,
    val district: String? = null
)

/** Başvuru işlemleri için oturum açılmamışsa oluşan hata. */
class NotSignedInException : IllegalStateException(
    "Başvuru için oturum açmalısınız."
)

/**
 * İşletme başvurularının okunması ve oluşturulması.
 *
 * Başvurular kullanıcıya özeldir; tüm işlemler oturum açmış kullanıcı gerektirir.
 * Yetkilendirme sunucuda RLS ve tetikleyici ile zorlanır.
 */
class BusinessApplicationRepository(
    private val client: SupabaseClient? = SupabaseClientProvider.client
) {

    private val auth: Auth? = client?.auth
    private val postgrest: Postgrest? = client?.postgrest

    val isConfigured: Boolean
        get() = client != null

    val isSignedIn: Boolean
        get() = auth?.currentUserOrNull() != null

    /** Oturum açık/kapalı durumundaki değişiklikleri yayınlar. */
    fun observeSignedIn(): Flow<Boolean> {
        val currentAuth = auth ?: return flowOf(false)
        return currentAuth.sessionStatus.map { status ->
            status is SessionStatus.Authenticated
        }
    }

    /** Kullanıcının kendi başvurularını en yeniden eskiye getirir. */
    suspend fun getMyApplications(): Result<List<BusinessApplication>> =
        runOperation { currentPostgrest, _ ->
            currentPostgrest
                .from("my_business_applications")
                .select {
                    order("created_at", Order.DESCENDING)
                }
                .decodeList<BusinessApplication>()
        }

    /** Yeni başvuru oluşturur. */
    suspend fun submitApplication(input: BusinessApplicationInput): Result<Unit> =
        runOperation { currentPostgrest, currentAuth ->
            val userId = currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest
                .from("business_applications")
                .insert(
                    BusinessApplicationInsert(
                        applicantId = userId,
                        businessName = input.businessName,
                        description = input.description,
                        phone = input.phone,
                        email = input.email,
                        address = input.address,
                        city = input.city,
                        district = input.district
                    )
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
