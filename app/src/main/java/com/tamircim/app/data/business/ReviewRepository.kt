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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Değerlendirme hedefi: işletme veya usta (birbirinden bağımsız). */
sealed interface ReviewTarget {
    val type: String
    val id: String

    data class Business(val businessId: String) : ReviewTarget {
        override val type: String = "business"
        override val id: String = businessId
    }

    data class Mechanic(val mechanicId: String) : ReviewTarget {
        override val type: String = "mechanic"
        override val id: String = mechanicId
    }
}

/** Herkese açık değerlendirme kaydı. */
data class Review(
    val id: String,
    val authorDisplayName: String,
    val rating: Int,
    val comment: String,
    val isHidden: Boolean = false,
    val createdAt: String,
    val updatedAt: String
)

/** Bir işletme veya ustanın görünür değerlendirme özeti. */
data class ReviewRatingSummary(
    val averageRating: Double? = null,
    val reviewCount: Int = 0
)

/** Değerlendirme okuma/yazma işlemleri. Yetkilendirme sunucuda RLS ile sağlanır. */
interface ReviewRepository {
    val isConfigured: Boolean
    val isSignedIn: Boolean
    fun observeSignedIn(): Flow<Boolean>
    suspend fun getReviews(target: ReviewTarget): Result<List<Review>>
    suspend fun getRatingSummary(target: ReviewTarget): Result<ReviewRatingSummary>
    suspend fun getMyReview(target: ReviewTarget): Result<Review?>
    suspend fun submitReview(target: ReviewTarget, rating: Int, comment: String): Result<Unit>
    suspend fun updateReview(reviewId: String, rating: Int, comment: String): Result<Unit>
    suspend fun deleteReview(reviewId: String): Result<Unit>
}

internal object ReviewTables {
    const val REVIEWS = "reviews"
    const val PUBLIC_REVIEWS = "public_reviews"
    const val BUSINESS_RATINGS = "business_ratings"
    const val MECHANIC_RATINGS = "mechanic_ratings"
}

/** Herkese açık görünümden istenen güvenli kolonlar (özel kullanıcı alanı yoktur). */
internal val PUBLIC_REVIEW_COLUMNS: List<String> = listOf(
    "id",
    "author_display_name",
    "rating",
    "comment",
    "created_at",
    "updated_at"
)

/** Kullanıcının kendi kaydını okurken istenen kolonlar (gizli durumu dahil). */
internal val OWN_REVIEW_COLUMNS: List<String> = listOf(
    "id",
    "author_display_name",
    "rating",
    "comment",
    "is_hidden",
    "created_at",
    "updated_at"
)

internal val REVIEW_RATING_COLUMNS: List<String> = listOf(
    "average_rating",
    "review_count"
)

internal fun buildReviewInsertRow(
    userId: String,
    target: ReviewTarget,
    rating: Int,
    comment: String
): JsonObject = buildJsonObject {
    put("author_id", userId)
    when (target) {
        is ReviewTarget.Business -> put("business_id", target.businessId)
        is ReviewTarget.Mechanic -> put("mechanic_id", target.mechanicId)
    }
    put("rating", rating)
    put("comment", comment.trim())
}

internal fun buildReviewUpdateRow(rating: Int, comment: String): JsonObject =
    buildJsonObject {
        put("rating", rating)
        put("comment", comment.trim())
    }

@Serializable
private data class PublicReviewRow(
    val id: String,
    @SerialName("author_display_name") val authorDisplayName: String,
    val rating: Int,
    val comment: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String
) {
    fun toModel(): Review = Review(
        id = id,
        authorDisplayName = authorDisplayName,
        rating = rating,
        comment = comment,
        isHidden = false,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

@Serializable
private data class OwnReviewRow(
    val id: String,
    @SerialName("author_display_name") val authorDisplayName: String,
    val rating: Int,
    val comment: String,
    @SerialName("is_hidden") val isHidden: Boolean = false,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String
) {
    fun toModel(): Review = Review(
        id = id,
        authorDisplayName = authorDisplayName,
        rating = rating,
        comment = comment,
        isHidden = isHidden,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

@Serializable
private data class ReviewRatingRow(
    @SerialName("average_rating") val averageRating: Double? = null,
    @SerialName("review_count") val reviewCount: Long = 0
)

class SupabaseReviewRepository(
    private val client: SupabaseClient? = SupabaseClientProvider.client
) : ReviewRepository {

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

    override suspend fun getReviews(target: ReviewTarget): Result<List<Review>> =
        runOperation { currentPostgrest ->
            currentPostgrest
                .from(ReviewTables.PUBLIC_REVIEWS)
                .select(columns = Columns.list(PUBLIC_REVIEW_COLUMNS)) {
                    filter {
                        eq("target_type", target.type)
                        eq("target_id", target.id)
                    }
                    order("created_at", Order.DESCENDING)
                }
                .decodeList<PublicReviewRow>()
                .map { it.toModel() }
        }

    override suspend fun getRatingSummary(
        target: ReviewTarget
    ): Result<ReviewRatingSummary> = runOperation { currentPostgrest ->
        val table: String
        val targetColumn: String
        when (target) {
            is ReviewTarget.Business -> {
                table = ReviewTables.BUSINESS_RATINGS
                targetColumn = "business_id"
            }

            is ReviewTarget.Mechanic -> {
                table = ReviewTables.MECHANIC_RATINGS
                targetColumn = "mechanic_id"
            }
        }
        val row = currentPostgrest
            .from(table)
            .select(columns = Columns.list(REVIEW_RATING_COLUMNS)) {
                filter {
                    eq(targetColumn, target.id)
                }
            }
            .decodeList<ReviewRatingRow>()
            .firstOrNull()
        ReviewRatingSummary(
            averageRating = row?.averageRating,
            reviewCount = row?.reviewCount?.toInt() ?: 0
        )
    }

    override suspend fun getMyReview(target: ReviewTarget): Result<Review?> =
        runOperation { currentPostgrest, currentAuth ->
            val userId = currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest
                .from(ReviewTables.REVIEWS)
                .select(columns = Columns.list(OWN_REVIEW_COLUMNS)) {
                    filter {
                        eq("author_id", userId)
                        when (target) {
                            is ReviewTarget.Business -> eq("business_id", target.businessId)
                            is ReviewTarget.Mechanic -> eq("mechanic_id", target.mechanicId)
                        }
                    }
                }
                .decodeList<OwnReviewRow>()
                .firstOrNull()
                ?.toModel()
        }

    override suspend fun submitReview(
        target: ReviewTarget,
        rating: Int,
        comment: String
    ): Result<Unit> = runOperation { currentPostgrest, currentAuth ->
        val userId = currentAuth.currentUserOrNull()?.id
            ?: throw NotSignedInException()
        currentPostgrest
            .from(ReviewTables.REVIEWS)
            .insert(
                buildJsonArray {
                    add(buildReviewInsertRow(userId, target, rating, comment))
                }
            )
        Unit
    }

    override suspend fun updateReview(
        reviewId: String,
        rating: Int,
        comment: String
    ): Result<Unit> = runOperation { currentPostgrest, currentAuth ->
        val userId = currentAuth.currentUserOrNull()?.id
            ?: throw NotSignedInException()
        currentPostgrest
            .from(ReviewTables.REVIEWS)
            .update({
                set("rating", rating)
                set("comment", comment.trim())
            }) {
                filter {
                    eq("id", reviewId)
                    eq("author_id", userId)
                }
            }
        Unit
    }

    override suspend fun deleteReview(reviewId: String): Result<Unit> =
        runOperation { currentPostgrest, currentAuth ->
            val userId = currentAuth.currentUserOrNull()?.id
                ?: throw NotSignedInException()
            currentPostgrest
                .from(ReviewTables.REVIEWS)
                .delete {
                    filter {
                        eq("id", reviewId)
                        eq("author_id", userId)
                    }
                }
            Unit
        }

    private suspend fun <T> runOperation(
        block: suspend (Postgrest) -> T
    ): Result<T> {
        val currentPostgrest = postgrest
        if (client == null || currentPostgrest == null) {
            return Result.failure(SupabaseNotConfiguredException())
        }
        return try {
            Result.success(block(currentPostgrest))
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception)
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
