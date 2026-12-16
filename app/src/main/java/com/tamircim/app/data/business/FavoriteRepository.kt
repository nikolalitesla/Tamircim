package com.tamircim.app.data.business

import com.tamircim.app.data.auth.SupabaseNotConfiguredException
import com.tamircim.app.data.remote.SupabaseClientProvider
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Favori işletmeler için `public_businesses` görünümünden okunan güvenli kolonlar. */
internal val FAVORITE_BUSINESS_COLUMNS: List<String> = listOf(
    "id",
    "name",
    "description",
    "address",
    "city",
    "district",
    "latitude",
    "longitude",
    "category_ids",
    "category_names"
)

internal fun buildFavoriteInsertRow(
    userId: String,
    businessId: String
): JsonObject = buildJsonObject {
    put("user_id", userId)
    put("business_id", businessId)
}

/**
 * Kullanıcının favori işletmeleri işlemleri.
 *
 * Yetkilendirme sunucuda RLS ile sağlanır: kullanıcı yalnızca kendi favori
 * satırlarını görür, ekler ve silebilir; favori ekleme yalnızca yayındaki
 * işletmeler için mümkündür. Arayüz testlerde sahte uygulamayla değiştirilebilir.
 */
interface FavoriteRepository {
    val isConfigured: Boolean
    val isSignedIn: Boolean
    fun observeSignedIn(): Flow<Boolean>
    suspend fun getFavoriteBusinessIds(): Result<Set<String>>
    suspend fun getFavoriteBusinesses(): Result<List<BusinessSummary>>
    suspend fun isFavorite(businessId: String): Result<Boolean>
    suspend fun addFavorite(businessId: String): Result<Unit>
    suspend fun removeFavorite(businessId: String): Result<Unit>
}

@Serializable
private data class FavoriteBusinessIdRow(
    @SerialName("business_id") val businessId: String
)

class SupabaseFavoriteRepository(
    private val client: SupabaseClient? = SupabaseClientProvider.client
) : FavoriteRepository {

    private val auth: Auth? = client?.auth
    private val postgrest: Postgrest? = client?.postgrest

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

    override suspend fun getFavoriteBusinessIds(): Result<Set<String>> =
        runOperation { currentPostgrest, currentAuth ->
            val userId = currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            fetchFavoriteIds(currentPostgrest, userId).toSet()
        }

    override suspend fun getFavoriteBusinesses(): Result<List<BusinessSummary>> =
        runOperation { currentPostgrest, currentAuth ->
            val userId = currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            val favoriteIds = fetchFavoriteIds(currentPostgrest, userId)
            if (favoriteIds.isEmpty()) {
                emptyList()
            } else {
                currentPostgrest
                    .from("public_businesses")
                    .select(columns = Columns.list(FAVORITE_BUSINESS_COLUMNS)) {
                        filter {
                            isIn("id", favoriteIds)
                        }
                        order("name", Order.ASCENDING)
                    }
                    .decodeList<BusinessSummary>()
            }
        }

    override suspend fun isFavorite(businessId: String): Result<Boolean> =
        runOperation { currentPostgrest, currentAuth ->
            val userId = currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest
                .from("business_favorites")
                .select(columns = Columns.list("business_id")) {
                    filter {
                        eq("user_id", userId)
                        eq("business_id", businessId)
                    }
                }
                .decodeList<FavoriteBusinessIdRow>()
                .isNotEmpty()
        }

    override suspend fun addFavorite(businessId: String): Result<Unit> =
        runOperation { currentPostgrest, currentAuth ->
            val userId = currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            try {
                currentPostgrest
                    .from("business_favorites")
                    .insert(
                        buildJsonArray {
                            add(buildFavoriteInsertRow(userId, businessId))
                        }
                    )
            } catch (exception: PostgrestRestException) {
                // Aynı favori zaten varsa (ör. ağ tekrarı / çift tıklama) bu
                // benzersizlik ihlali başarı sayılır.
                if (exception.code != UNIQUE_VIOLATION_CODE) throw exception
            }
            Unit
        }

    override suspend fun removeFavorite(businessId: String): Result<Unit> =
        runOperation { currentPostgrest, currentAuth ->
            val userId = currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest
                .from("business_favorites")
                .delete {
                    filter {
                        eq("user_id", userId)
                        eq("business_id", businessId)
                    }
                }
            Unit
        }

    private suspend fun fetchFavoriteIds(
        currentPostgrest: Postgrest,
        userId: String
    ): List<String> = currentPostgrest
        .from("business_favorites")
        .select(columns = Columns.list("business_id")) {
            filter {
                eq("user_id", userId)
            }
            order("created_at", Order.DESCENDING)
        }
        .decodeList<FavoriteBusinessIdRow>()
        .map { it.businessId }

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

    private companion object {
        const val UNIQUE_VIOLATION_CODE = "23505"
    }
}
