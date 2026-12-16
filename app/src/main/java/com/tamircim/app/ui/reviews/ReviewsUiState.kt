package com.tamircim.app.ui.reviews

import com.tamircim.app.data.business.Review
import java.util.Locale

const val MAX_REVIEW_COMMENT_LENGTH = 1000

/** Değerlendirme bölümünün değişmez (immutable) ekran durumu. */
data class ReviewsUiState(
    val isConfigured: Boolean = false,
    val isSignedIn: Boolean = false,
    val isLoading: Boolean = false,
    val reviews: List<Review> = emptyList(),
    val averageRating: Double? = null,
    val reviewCount: Int = 0,
    val myReview: Review? = null,
    val selectedRating: Int = 0,
    val comment: String = "",
    val ratingError: String? = null,
    val commentError: String? = null,
    val errorMessage: String? = null,
    val isSubmitting: Boolean = false,
    val actionErrorMessage: String? = null,
    val infoMessage: String? = null
) {
    val hasRatingSummary: Boolean
        get() = reviewCount > 0 && averageRating != null

    val isEmpty: Boolean
        get() = !isLoading && errorMessage == null && reviews.isEmpty()

    val isEditing: Boolean
        get() = myReview != null

    /** Kullanıcının kendi değerlendirmesi yönetici tarafından gizlendi mi? */
    val isOwnReviewHidden: Boolean
        get() = myReview?.isHidden == true

    /** Gizlenen değerlendirme düzenlenemez; yalnızca silinebilir. */
    val canEditOwnReview: Boolean
        get() = myReview != null && !isOwnReviewHidden
}

internal data class ReviewInputValidation(
    val ratingError: String? = null,
    val commentError: String? = null
) {
    val isValid: Boolean
        get() = ratingError == null && commentError == null
}

internal fun validateReviewInput(rating: Int, comment: String): ReviewInputValidation {
    val ratingError = if (rating !in 1..5) {
        "Lütfen 1 ile 5 arasında bir yıldız seçin."
    } else {
        null
    }
    val trimmedComment = comment.trim()
    val commentError = when {
        trimmedComment.isEmpty() -> "Lütfen yorumunuzu yazın."
        trimmedComment.length > MAX_REVIEW_COMMENT_LENGTH ->
            "Yorum en fazla $MAX_REVIEW_COMMENT_LENGTH karakter olabilir."
        else -> null
    }
    return ReviewInputValidation(
        ratingError = ratingError,
        commentError = commentError
    )
}

/** Ortalama puanı Türkçe biçimde (virgüllü, tek ondalık) gösterir. */
fun formatAverageRating(averageRating: Double?): String {
    if (averageRating == null) return "—"
    return String.format(Locale.forLanguageTag("tr-TR"), "%.1f", averageRating)
}

/** Puanı 5 yıldızlı metin olarak gösterir. */
fun formatStarRating(rating: Int): String {
    val normalized = rating.coerceIn(0, 5)
    return "★".repeat(normalized) + "☆".repeat(5 - normalized)
}
