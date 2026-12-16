package com.tamircim.app.data.business

import com.tamircim.app.data.auth.SupabaseNotConfiguredException
import com.tamircim.app.data.remote.SupabaseClientProvider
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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Keşif listesinde gösterilen işletme özeti.
 *
 * Yalnızca herkese açık alanlar kullanılır; telefon ve e-posta gibi iletişim
 * bilgileri istenmez. Kategori bilgisi `search_public_businesses` RPC'sinden
 * güvenli biçimde gelir.
 */
@Serializable
data class BusinessSummary(
    val id: String,
    val name: String,
    val description: String? = null,
    val address: String,
    val city: String,
    val district: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerialName("category_ids") val categoryIds: List<String> = emptyList(),
    @SerialName("category_names") val categoryNames: List<String> = emptyList()
)

/**
 * İşletme detay ekranında gösterilen veri.
 *
 * `phone` ve `email` yalnızca oturum açmış kullanıcılar için doldurulur;
 * anonim sorgularda bu alanlar hiç istenmediği için `null` kalır.
 */
data class BusinessDetail(
    val id: String,
    val name: String,
    val description: String?,
    val phone: String?,
    val email: String?,
    val address: String,
    val city: String,
    val district: String?,
    val latitude: Double?,
    val longitude: Double?,
    val status: String,
    val createdAt: String,
    val updatedAt: String,
    val contactVisible: Boolean,
    val categoryIds: List<String> = emptyList(),
    val categoryNames: List<String> = emptyList()
)

/** İstenen işletme bulunamadığında veya yayında olmadığında dönen hata. */
class BusinessNotFoundException : NoSuchElementException(
    "İşletme bulunamadı."
)

/**
 * Anonim detay sorgusunda `public_businesses` görünümünden istenen kolonlar.
 * Telefon ve e-posta bilinçli olarak yoktur; arama ve kategori verileri de dahil.
 */
internal val PUBLIC_DETAIL_COLUMNS: List<String> = listOf(
    "id",
    "name",
    "description",
    "address",
    "city",
    "district",
    "latitude",
    "longitude",
    "status",
    "created_at",
    "updated_at",
    "category_ids",
    "category_names"
)

/**
 * Oturum açmış kullanıcı için `businesses` tablosundan ayrıca istenen
 * iletişim kolonları. Bu sorgu yalnızca oturum açıkken çalıştırılır.
 *
 * `category_ids` ve `category_names` yalnızca `public_businesses`
 * görünümünde bulunur; `businesses` tablosunda olmadıkları için burada
 * istenirse PostgREST 42703 (undefined column) döndürür.
 */
internal val AUTHENTICATED_DETAIL_COLUMNS: List<String> = listOf(
    "phone",
    "email"
)

@Serializable
private data class PublicBusinessDetailRow(
    val id: String,
    val name: String,
    val description: String? = null,
    val address: String,
    val city: String,
    val district: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val status: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("category_ids") val categoryIds: List<String> = emptyList(),
    @SerialName("category_names") val categoryNames: List<String> = emptyList()
) {
    fun toDetail(
        contact: BusinessContactRow?,
        contactVisible: Boolean
    ): BusinessDetail = BusinessDetail(
        id = id,
        name = name,
        description = description,
        phone = if (contactVisible) contact?.phone else null,
        email = if (contactVisible) contact?.email else null,
        address = address,
        city = city,
        district = district,
        latitude = latitude,
        longitude = longitude,
        status = status,
        createdAt = createdAt,
        updatedAt = updatedAt,
        contactVisible = contactVisible,
        categoryIds = categoryIds,
        categoryNames = categoryNames
    )
}

@Serializable
private data class BusinessContactRow(
    val phone: String? = null,
    val email: String? = null
)

/**
 * Yayınlanmış işletmelerin ve hizmet kategorilerinin okunması.
 *
 * `public_businesses` görünümü `security_invoker = true` olduğu için alttaki
 * tablonun RLS politikası geçerlidir; anonim kullanıcı yalnızca yayındaki
 * (`status = 'published'`) işletmeleri görür ve iletişim kolonlarına erişemez.
 * Oturum açmış kullanıcı detay sorgusunda iletişim alanlarını `businesses`
 * tablosundan alır; bu erişim RLS ve sütun bazlı GRANT ile korunur.
 */
class BusinessRepository(
    private val postgrest: Postgrest? = SupabaseClientProvider.client?.postgrest,
    private val auth: Auth? = SupabaseClientProvider.client?.auth
) {

    val isConfigured: Boolean
        get() = postgrest != null

    val isSignedIn: Boolean
        get() = auth?.currentUserOrNull() != null

    /** Oturum açık/kapalı durumundaki değişiklikleri yayınlar. */
    fun observeSignedIn(): Flow<Boolean> {
        val currentAuth = auth ?: return flowOf(false)
        return currentAuth.sessionStatus.map { status ->
            status is SessionStatus.Authenticated
        }
    }

    /** Hizmet kategorilerini sıralı biçimde getirir (herkese açık). */
    suspend fun getServiceCategories(): Result<List<ServiceCategory>> {
        val currentPostgrest = postgrest
            ?: return Result.failure(SupabaseNotConfiguredException())
        return try {
            val categories = currentPostgrest
                .from("service_categories")
                .select(columns = Columns.list("id", "slug", "name", "sort_order")) {
                    order("sort_order", Order.ASCENDING)
                    order("name", Order.ASCENDING)
                }
                .decodeList<ServiceCategory>()
            Result.success(categories)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }

    /**
     * Yayındaki işletmeleri arama ve kategori filtreleriyle getirir.
     *
     * Arama işletme adı ve şehir üzerinde, Türkçe karakterler normalize
     * edilerek yapılır. Birden fazla kategori seçildiyse seçilen
     * kategorilerden en az birine sahip işletmeler döner.
     */
    suspend fun getPublishedBusinesses(
        searchQuery: String? = null,
        categoryIds: Set<String> = emptySet()
    ): Result<List<BusinessSummary>> {
        val currentPostgrest = postgrest
            ?: return Result.failure(SupabaseNotConfiguredException())
        return try {
            val parameters = buildBusinessSearchParameters(searchQuery, categoryIds)
            val requestBody = buildJsonObject {
                put("p_query", parameters.query?.let(::JsonPrimitive) ?: JsonNull)
                put(
                    "p_category_ids",
                    buildJsonArray {
                        parameters.categoryIds.forEach { id -> add(JsonPrimitive(id)) }
                    }
                )
            }
            val businesses = currentPostgrest
                .rpc("search_public_businesses", requestBody)
                .decodeList<BusinessSummary>()
            Result.success(businesses)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }

    /**
     * Tek bir yayınlanmış işletmenin detayını getirir.
     *
     * Herkese açık alanlar ve kategoriler `public_businesses` görünümünden
     * okunur. Telefon ve e-posta yalnızca oturum açmış kullanıcı için ayrı bir
     * sorguyla `businesses` tablosundan alınır. İşletme yayında değilse veya
     * erişilemiyorsa [BusinessNotFoundException] döner.
     */
    suspend fun getBusinessDetail(businessId: String): Result<BusinessDetail> {
        val currentPostgrest = postgrest
            ?: return Result.failure(SupabaseNotConfiguredException())
        return try {
            val publicRow = currentPostgrest
                .from("public_businesses")
                .select(columns = Columns.list(PUBLIC_DETAIL_COLUMNS)) {
                    filter {
                        eq("id", businessId)
                        eq("status", BusinessStatus.PUBLISHED)
                    }
                }
                .decodeSingleOrNull<PublicBusinessDetailRow>()
                ?: return Result.failure(BusinessNotFoundException())

            val signedIn = isSignedIn
            val contact = if (signedIn) {
                currentPostgrest
                    .from("businesses")
                    .select(columns = Columns.list(AUTHENTICATED_DETAIL_COLUMNS)) {
                        filter {
                            eq("id", businessId)
                            eq("status", BusinessStatus.PUBLISHED)
                        }
                    }
                    .decodeSingleOrNull<BusinessContactRow>()
            } else {
                null
            }

            Result.success(publicRow.toDetail(contact = contact, contactVisible = signedIn))
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }
}
