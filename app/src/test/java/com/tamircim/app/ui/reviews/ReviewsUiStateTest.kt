package com.tamircim.app.ui.reviews

import com.tamircim.app.data.business.Review
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gizlenen kendi değerlendirmenin düzenlenebilirlik durumu. */
class ReviewsUiStateTest {

    private fun review(isHidden: Boolean) = Review(
        id = "rev-own",
        authorDisplayName = "Ayşe",
        rating = 4,
        comment = "İyi servis",
        isHidden = isHidden,
        createdAt = "2026-12-15T10:00:00Z",
        updatedAt = "2026-12-15T10:00:00Z"
    )

    @Test
    fun `gizli kendi degerlendirmesi duzenlenemez`() {
        val state = ReviewsUiState(
            isConfigured = true,
            isSignedIn = true,
            myReview = review(isHidden = true)
        )

        assertTrue(state.isEditing)
        assertTrue(state.isOwnReviewHidden)
        assertFalse(state.canEditOwnReview)
    }

    @Test
    fun `gizli olmayan kendi degerlendirmesi duzenlenebilir`() {
        val state = ReviewsUiState(
            isConfigured = true,
            isSignedIn = true,
            myReview = review(isHidden = false)
        )

        assertTrue(state.isEditing)
        assertFalse(state.isOwnReviewHidden)
        assertTrue(state.canEditOwnReview)
    }

    @Test
    fun `kendi degerlendirmesi yokken duzenleme yok`() {
        val state = ReviewsUiState(isConfigured = true, isSignedIn = true)

        assertFalse(state.isEditing)
        assertFalse(state.isOwnReviewHidden)
        assertFalse(state.canEditOwnReview)
    }
}
