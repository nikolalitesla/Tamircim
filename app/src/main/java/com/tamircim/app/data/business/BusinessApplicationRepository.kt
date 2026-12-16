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
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

/** Veritabanındaki başvuru durumları. */
object BusinessApplicationStatus {
    const val PENDING = "pending"
    const val UNDER_REVIEW = "under_review"
    const val ADDITIONAL_DOCUMENTS_REQUIRED = "additional_documents_required"
    const val APPROVED = "approved"
    const val REJECTED = "rejected"

    /** Aynı anda yalnızca biri açık olabilecek başvuru durumları. */
    val OPEN_STATUSES: Set<String> = setOf(
        PENDING,
        UNDER_REVIEW,
        ADDITIONAL_DOCUMENTS_REQUIRED
    )

    /** Başvuru sahibinin içerik/belge ekleyebileceği durumlar. */
    val EDITABLE_STATUSES: Set<String> = setOf(
        PENDING,
        ADDITIONAL_DOCUMENTS_REQUIRED
    )

    fun isOpen(status: String): Boolean = status in OPEN_STATUSES

    fun isEditable(status: String): Boolean = status in EDITABLE_STATUSES
}

/**
 * Kullanıcının kendi işletme başvurusu (`my_business_applications` görünümü).
 *
 * Görünümde admin alanları (admin_note, reviewed_by, reviewed_at) yoktur;
 * ek belge talebi/ret açıklaması güvenli biçimde `review_note` olarak gelir.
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
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("review_note") val reviewNote: String? = null
)

/** Başvuruya yüklenmiş bir doğrulama belgesinin istemciye açık metadata'sı. */
@Serializable
data class BusinessApplicationDocument(
    val id: String,
    @SerialName("application_id") val applicationId: String,
    @SerialName("file_name") val fileName: String,
    @SerialName("mime_type") val mimeType: String,
    @SerialName("file_size") val fileSize: Long,
    @SerialName("created_at") val createdAt: String
)

/** Yüklenmek üzere seçilmiş doğrulama belgesi. */
data class BusinessApplicationDocumentUpload(
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray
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

@Serializable
private data class InsertedApplicationRow(
    val id: String
)

@Serializable
private data class BusinessApplicationDocumentInsert(
    @SerialName("application_id") val applicationId: String,
    @SerialName("uploaded_by") val uploadedBy: String,
    @SerialName("storage_path") val storagePath: String,
    @SerialName("file_name") val fileName: String,
    @SerialName("mime_type") val mimeType: String,
    @SerialName("file_size") val fileSize: Long
)

/** Başvuru işlemleri için oturum açılmamışsa oluşan hata. */
class NotSignedInException : IllegalStateException(
    "Başvuru için oturum açmalısınız."
)

/** Belge türü/boyutu/adı istemci kurallarına uymuyorsa oluşan hata. */
class InvalidBusinessApplicationDocumentException(message: String) : IllegalArgumentException(message)

/** Başvuru oluşturulduktan sonra veya sonradan belge yüklenemediğinde oluşan hata. */
class ApplicationDocumentUploadException(cause: Throwable) : Exception(
    "Başvuru belgeleri yüklenemedi.",
    cause
)

private data class PreparedDocumentUpload(
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray
)

/**
 * İşletme başvurularının, belgelerin ve belge yüklemelerinin yönetimi.
 *
 * Başvurular ve belgeler kullanıcıya özeldir; tüm işlemler oturum açmış
 * kullanıcı gerektirir. Yetkilendirme sunucuda RLS, tetikleyici, sütun
 * yetkileri ve SECURITY DEFINER RPC'lerle zorlanır. Belgeler private Storage
 * bucket'ına kullanıcı/başvuru klasörü altında yüklenir; herkese açık URL
 * üretilmez veya veritabanına yazılmaz.
 */
class BusinessApplicationRepository(
    private val client: SupabaseClient? = SupabaseClientProvider.client
) {

    private val auth: Auth? = client?.auth
    private val postgrest: Postgrest? = client?.postgrest
    private val storage: Storage? = client?.storage

    val isConfigured: Boolean
        get() = client != null

    val isSignedIn: Boolean
        get() = auth?.currentUserOrNull() != null

    /**
     * Oturum açık/kapalı durumundaki değişiklikleri yayınlar.
     *
     * Oturum depodan yüklenirken (`Initializing`) yanlışlıkla "çıkış yapılmış"
     * sinyali üretilmez; ilk kesin oturum durumu beklenir.
     */
    fun observeSignedIn(): Flow<Boolean> {
        val currentAuth = auth ?: return flowOf(false)
        return currentAuth.sessionStatus
            .filter { status -> status !is SessionStatus.Initializing }
            .map { status -> status is SessionStatus.Authenticated }
    }

    /** Kullanıcının kendi başvurularını en yeniden eskiye getirir. */
    suspend fun getMyApplications(): Result<List<BusinessApplication>> =
        runOperation { currentPostgrest, _, _ ->
            currentPostgrest
                .from("my_business_applications")
                .select(
                    columns = Columns.list(
                        "id",
                        "applicant_id",
                        "business_name",
                        "description",
                        "phone",
                        "email",
                        "address",
                        "city",
                        "district",
                        "status",
                        "created_at",
                        "updated_at",
                        "review_note"
                    )
                ) {
                    order("created_at", Order.DESCENDING)
                }
                .decodeList<BusinessApplication>()
        }

    /** Kullanıcının tüm başvurularına yüklenmiş belgelerin metadata'sını getirir. */
    suspend fun getMyDocuments(): Result<List<BusinessApplicationDocument>> =
        runOperation { currentPostgrest, _, _ ->
            currentPostgrest
                .from("my_business_application_documents")
                .select(
                    columns = Columns.list(
                        "id",
                        "application_id",
                        "file_name",
                        "mime_type",
                        "file_size",
                        "created_at"
                    )
                ) {
                    order("created_at", Order.ASCENDING)
                }
                .decodeList<BusinessApplicationDocument>()
        }

    /**
     * Yeni başvuru oluşturur ve seçilen doğrulama belgelerini yükler.
     *
     * Önce tüm belgeler doğrulanır. Başvuru kaydı oluşturulduktan sonra
     * belge yüklenirken hata olursa [ApplicationDocumentUploadException]
     * döner; böylece arayüz başvurunun oluştuğunu bilip listeyi yeniler.
     */
    suspend fun submitApplication(
        input: BusinessApplicationInput,
        documents: List<BusinessApplicationDocumentUpload> = emptyList()
    ): Result<Unit> = runOperation { currentPostgrest, currentAuth, currentStorage ->
        val userId = currentAuth.currentUserOrNull()?.id
            ?: throw NotSignedInException()
        val preparedDocuments = prepareDocuments(documents)

        val inserted = currentPostgrest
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
            ) {
                select(Columns.list("id"))
            }
            .decodeSingle<InsertedApplicationRow>()

        if (preparedDocuments.isNotEmpty()) {
            uploadDocumentsPrepared(
                currentPostgrest = currentPostgrest,
                currentStorage = currentStorage,
                userId = userId,
                applicationId = inserted.id,
                documents = preparedDocuments
            )
        }
        Unit
    }

    /** Mevcut açık başvuruya yeni doğrulama belgeleri yükler. */
    suspend fun uploadDocuments(
        applicationId: String,
        documents: List<BusinessApplicationDocumentUpload>
    ): Result<Unit> = runOperation { currentPostgrest, currentAuth, currentStorage ->
        val userId = currentAuth.currentUserOrNull()?.id
            ?: throw NotSignedInException()
        val preparedDocuments = prepareDocuments(documents)
        if (preparedDocuments.isEmpty()) {
            throw InvalidBusinessApplicationDocumentException(
                "Yüklenecek belge seçilmedi."
            )
        }
        uploadDocumentsPrepared(
            currentPostgrest = currentPostgrest,
            currentStorage = currentStorage,
            userId = userId,
            applicationId = applicationId,
            documents = preparedDocuments
        )
        Unit
    }

    /** Ek belge istenen başvuruyu yeniden incelemeye gönderir. */
    suspend fun resubmitApplication(applicationId: String): Result<Unit> =
        runOperation { currentPostgrest, _, _ ->
            currentPostgrest.rpc(
                "resubmit_business_application",
                buildJsonObject {
                    put("p_application_id", applicationId)
                }
            )
            Unit
        }

    private fun prepareDocuments(
        documents: List<BusinessApplicationDocumentUpload>
    ): List<PreparedDocumentUpload> = documents.map { document ->
        val sanitizedName = BusinessApplicationDocumentRules.sanitizeFileName(
            document.fileName,
            document.mimeType
        )
        val validationError = BusinessApplicationDocumentRules.validateDocument(
            fileName = sanitizedName,
            mimeType = document.mimeType,
            sizeBytes = document.bytes.size.toLong()
        )
        if (validationError != null) {
            throw InvalidBusinessApplicationDocumentException(validationError)
        }
        PreparedDocumentUpload(
            fileName = sanitizedName,
            mimeType = document.mimeType,
            bytes = document.bytes
        )
    }

    private suspend fun uploadDocumentsPrepared(
        currentPostgrest: Postgrest,
        currentStorage: Storage,
        userId: String,
        applicationId: String,
        documents: List<PreparedDocumentUpload>
    ) {
        val bucket = currentStorage.from(BusinessApplicationDocumentRules.BUCKET_ID)
        for (document in documents) {
            val extension = BusinessApplicationDocumentRules.extensionForMimeType(
                document.mimeType
            )
            val storagePath = "$userId/$applicationId/${UUID.randomUUID()}.$extension"
            try {
                bucket.upload(storagePath, document.bytes) {
                    upsert = false
                    contentType = ContentType.parse(document.mimeType)
                }
                currentPostgrest
                    .from("business_application_documents")
                    .insert(
                        BusinessApplicationDocumentInsert(
                            applicationId = applicationId,
                            uploadedBy = userId,
                            storagePath = storagePath,
                            fileName = document.fileName,
                            mimeType = document.mimeType,
                            fileSize = document.bytes.size.toLong()
                        )
                    )
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                throw ApplicationDocumentUploadException(exception)
            }
        }
    }

    private suspend fun <T> runOperation(
        block: suspend (Postgrest, Auth, Storage) -> T
    ): Result<T> {
        val currentPostgrest = postgrest
        val currentAuth = auth
        val currentStorage = storage
        if (
            client == null ||
            currentPostgrest == null ||
            currentAuth == null ||
            currentStorage == null
        ) {
            return Result.failure(SupabaseNotConfiguredException())
        }
        return try {
            Result.success(block(currentPostgrest, currentAuth, currentStorage))
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }
}
