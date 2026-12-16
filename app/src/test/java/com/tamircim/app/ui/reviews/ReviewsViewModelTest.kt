package com.tamircim.app.ui.reviews

import com.tamircim.app.data.business.Review
import com.tamircim.app.data.business.ReviewRatingSummary
import com.tamircim.app.data.business.ReviewRepository
import com.tamircim.app.data.business.ReviewTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Değerlendirme bölümü ViewModel'inin yükleme, yazma, düzenleme ve silme davranışları. */
class ReviewsViewModelTest {

    private val target = ReviewTarget.Business("biz-1")
    private val ownReview = Review(
        id = "rev-own",
        authorDisplayName = "Ayşe",
        rating = 5,
        comment = "Harika servis",
        createdAt = "2026-12-15T10:00:00Z",
        updatedAt = "2026-12-15T10:00:00Z"
    )
    private val otherReview = Review(
        id = "rev-other",
        authorDisplayName = "Mehmet",
        rating = 4,
        comment = "İyi iş",
        createdAt = "2026-12-14T10:00:00Z",
        updatedAt = "2026-12-14T10:00:00Z"
    )

    private fun viewModel(fake: FakeReviewRepository): ReviewsViewModel =
        ReviewsViewModel(
            target = target,
            repository = fake,
            testScope = CoroutineScope(Dispatchers.Unconfined)
        )

    @Test
    fun init_signedIn_loadsReviewsSummaryAndOwnReview() {
        val fake = FakeReviewRepository().apply {
            reviews = listOf(ownReview, otherReview)
            summary = ReviewRatingSummary(averageRating = 4.5, reviewCount = 2)
            myReview = ownReview
        }
        val viewModel = viewModel(fake)
        val state = viewModel.uiState.value

        assertTrue(state.isSignedIn)
        assertFalse(state.isLoading)
        assertEquals(listOf(ownReview, otherReview), state.reviews)
        assertEquals(4.5, state.averageRating!!, 0.001)
        assertEquals(2, state.reviewCount)
        assertEquals(ownReview, state.myReview)
        assertTrue(state.isEditing)
        assertEquals(5, state.selectedRating)
        assertEquals("Harika servis", state.comment)
        assertNull(state.errorMessage)
    }

    @Test
    fun init_signedOut_loadsPublicReviewsAndRequiresSignInToWrite() {
        val fake = FakeReviewRepository(initialSignedIn = false).apply {
            reviews = listOf(otherReview)
            summary = ReviewRatingSummary(averageRating = 4.0, reviewCount = 1)
        }
        val viewModel = viewModel(fake)
        val state = viewModel.uiState.value

        assertFalse(state.isSignedIn)
        assertEquals(listOf(otherReview), state.reviews)
        assertNull(state.myReview)
        assertFalse(state.isEmpty)

        viewModel.submitReview()
        assertEquals(
            "Değerlendirme yapmak için giriş yapmalısınız.",
            viewModel.uiState.value.actionErrorMessage
        )
        assertTrue(fake.submitCalls.isEmpty())
    }

    @Test
    fun submitReview_validatesRatingAndComment() {
        val fake = FakeReviewRepository()
        val viewModel = viewModel(fake)

        viewModel.submitReview()
        assertEquals(
            "Lütfen 1 ile 5 arasında bir yıldız seçin.",
            viewModel.uiState.value.ratingError
        )
        assertEquals(
            "Lütfen yorumunuzu yazın.",
            viewModel.uiState.value.commentError
        )
        assertTrue(fake.submitCalls.isEmpty())

        viewModel.updateSelectedRating(4)
        viewModel.updateComment("   ")
        viewModel.submitReview()
        assertNull(viewModel.uiState.value.ratingError)
        assertEquals(
            "Lütfen yorumunuzu yazın.",
            viewModel.uiState.value.commentError
        )

        viewModel.updateComment("a".repeat(MAX_REVIEW_COMMENT_LENGTH + 1))
        viewModel.submitReview()
        assertEquals(
            "Yorum en fazla 1000 karakter olabilir.",
            viewModel.uiState.value.commentError
        )
        assertTrue(fake.submitCalls.isEmpty())
    }

    @Test
    fun submitReview_newReview_callsRepositoryAndUpdatesUiImmediately() {
        val fake = FakeReviewRepository()
        val viewModel = viewModel(fake)

        viewModel.updateSelectedRating(5)
        viewModel.updateComment("  Harika servis  ")
        viewModel.submitReview()

        assertEquals(1, fake.submitCalls.size)
        assertEquals(target, fake.submitCalls.first().first)
        assertEquals(5, fake.submitCalls.first().second)
        assertEquals("Harika servis", fake.submitCalls.first().third)

        val state = viewModel.uiState.value
        assertFalse(state.isSubmitting)
        assertEquals("Değerlendirmeniz kaydedildi.", state.infoMessage)
        assertNull(state.actionErrorMessage)
        assertEquals(5, state.selectedRating)
        assertEquals("Harika servis", state.comment)
        assertEquals("Harika servis", state.myReview?.comment)
        assertEquals(1, state.reviewCount)
        assertEquals(5.0, state.averageRating!!, 0.001)
        assertEquals(1, state.reviews.size)
    }

    @Test
    fun submitReview_existingReview_updatesInsteadOfCreatingDuplicate() {
        val fake = FakeReviewRepository().apply {
            reviews = listOf(ownReview, otherReview)
            summary = ReviewRatingSummary(averageRating = 4.5, reviewCount = 2)
            myReview = ownReview
        }
        val viewModel = viewModel(fake)

        viewModel.updateSelectedRating(4)
        viewModel.updateComment("Yeni yorum")
        viewModel.submitReview()

        assertTrue(fake.submitCalls.isEmpty())
        assertEquals(1, fake.updateCalls.size)
        assertEquals("rev-own", fake.updateCalls.first().first)
        assertEquals(4, fake.updateCalls.first().second)
        assertEquals("Yeni yorum", fake.updateCalls.first().third)

        val state = viewModel.uiState.value
        assertEquals("Değerlendirmeniz güncellendi.", state.infoMessage)
        assertEquals("Yeni yorum", state.myReview?.comment)
        assertEquals(1, state.reviews.count { it.id == "rev-own" })
        assertEquals(2, state.reviewCount)
        assertEquals(4.0, state.averageRating!!, 0.001)
    }

    @Test
    fun deleteReview_removesOwnReviewAndRefreshesSummary() {
        val fake = FakeReviewRepository().apply {
            reviews = listOf(ownReview, otherReview)
            summary = ReviewRatingSummary(averageRating = 4.5, reviewCount = 2)
            myReview = ownReview
        }
        val viewModel = viewModel(fake)

        viewModel.deleteReview()

        assertEquals(listOf("rev-own"), fake.deleteCalls)
        val state = viewModel.uiState.value
        assertNull(state.myReview)
        assertEquals(0, state.selectedRating)
        assertEquals("", state.comment)
        assertEquals("Değerlendirmeniz silindi.", state.infoMessage)
        assertEquals(listOf(otherReview), state.reviews)
        assertEquals(1, state.reviewCount)
        assertEquals(4.0, state.averageRating!!, 0.001)
    }

    @Test
    fun loadFailure_showsErrorMessageAndAllowsRetry() {
        val fake = FakeReviewRepository().apply { failLoad = true }
        val viewModel = viewModel(fake)

        assertEquals(
            "Değerlendirmeler yüklenemedi. Lütfen tekrar deneyin.",
            viewModel.uiState.value.errorMessage
        )
        assertFalse(viewModel.uiState.value.isLoading)
        assertFalse(viewModel.uiState.value.isEmpty)

        fake.failLoad = false
        fake.reviews = listOf(otherReview)
        fake.summary = ReviewRatingSummary(averageRating = 4.0, reviewCount = 1)
        viewModel.refresh()
        assertNull(viewModel.uiState.value.errorMessage)
        assertEquals(listOf(otherReview), viewModel.uiState.value.reviews)
    }

    @Test
    fun submitFailure_showsFriendlyErrorAndStopsSubmitting() {
        val fake = FakeReviewRepository().apply { failSubmit = true }
        val viewModel = viewModel(fake)
        viewModel.updateSelectedRating(3)
        viewModel.updateComment("Deneme")

        viewModel.submitReview()

        val state = viewModel.uiState.value
        assertFalse(state.isSubmitting)
        assertNull(state.infoMessage)
        assertEquals(
            "Değerlendirme kaydedilemedi. Lütfen tekrar deneyin.",
            state.actionErrorMessage
        )
        assertNull(state.myReview)
    }

    @Test
    fun sessionChange_clearsOwnFormButKeepsPublicReviews() {
        val fake = FakeReviewRepository().apply {
            reviews = listOf(ownReview, otherReview)
            summary = ReviewRatingSummary(averageRating = 4.5, reviewCount = 2)
            myReview = ownReview
        }
        val viewModel = viewModel(fake)
        assertTrue(viewModel.uiState.value.isSignedIn)

        fake.setSignedIn(false)

        val state = viewModel.uiState.value
        assertFalse(state.isSignedIn)
        assertNull(state.myReview)
        assertEquals(0, state.selectedRating)
        assertEquals("", state.comment)
        assertEquals(listOf(ownReview, otherReview), state.reviews)
    }

    @Test
    fun ratingAndStarFormatting_areTurkishFriendly() {
        assertEquals("4,5", formatAverageRating(4.5))
        assertEquals("—", formatAverageRating(null))
        assertEquals("★★★☆☆", formatStarRating(3))
        assertEquals("★★★★★", formatStarRating(8))
    }

    private class FakeReviewRepository(
        initialSignedIn: Boolean = true
    ) : ReviewRepository {
        override val isConfigured: Boolean = true
        private val signedInFlow = MutableStateFlow(initialSignedIn)
        override val isSignedIn: Boolean
            get() = signedInFlow.value
        var reviews: List<Review> = emptyList()
        var summary: ReviewRatingSummary = ReviewRatingSummary()
        var myReview: Review? = null
        var failLoad: Boolean = false
        var failSubmit: Boolean = false
        var failUpdate: Boolean = false
        var failDelete: Boolean = false
        val submitCalls = mutableListOf<Triple<ReviewTarget, Int, String>>()
        val updateCalls = mutableListOf<Triple<String, Int, String>>()
        val deleteCalls = mutableListOf<String>()
        private var nextId = 1

        fun setSignedIn(value: Boolean) {
            signedInFlow.value = value
        }

        override fun observeSignedIn(): Flow<Boolean> = signedInFlow

        override suspend fun getReviews(target: ReviewTarget): Result<List<Review>> =
            if (failLoad) {
                Result.failure(IllegalStateException("boom"))
            } else {
                Result.success(reviews)
            }

        override suspend fun getRatingSummary(
            target: ReviewTarget
        ): Result<ReviewRatingSummary> =
            if (failLoad) {
                Result.failure(IllegalStateException("boom"))
            } else {
                Result.success(summary)
            }

        override suspend fun getMyReview(target: ReviewTarget): Result<Review?> =
            if (failLoad) {
                Result.failure(IllegalStateException("boom"))
            } else {
                Result.success(myReview)
            }

        override suspend fun submitReview(
            target: ReviewTarget,
            rating: Int,
            comment: String
        ): Result<Unit> {
            submitCalls.add(Triple(target, rating, comment))
            if (failSubmit) return Result.failure(IllegalStateException("boom"))
            val created = Review(
                id = "rev-new-${nextId++}",
                authorDisplayName = "Ayşe",
                rating = rating,
                comment = comment,
                createdAt = "2026-12-15T12:00:00Z",
                updatedAt = "2026-12-15T12:00:00Z"
            )
            myReview = created
            reviews = listOf(created) + reviews
            recalculateSummary()
            return Result.success(Unit)
        }

        override suspend fun updateReview(
            reviewId: String,
            rating: Int,
            comment: String
        ): Result<Unit> {
            updateCalls.add(Triple(reviewId, rating, comment))
            if (failUpdate) return Result.failure(IllegalStateException("boom"))
            val updated = myReview?.takeIf { it.id == reviewId }?.copy(
                rating = rating,
                comment = comment,
                updatedAt = "2026-12-15T12:30:00Z"
            )
            if (updated != null) {
                myReview = updated
                reviews = reviews.map { if (it.id == reviewId) updated else it }
                recalculateSummary()
            }
            return Result.success(Unit)
        }

        override suspend fun deleteReview(reviewId: String): Result<Unit> {
            deleteCalls.add(reviewId)
            if (failDelete) return Result.failure(IllegalStateException("boom"))
            if (myReview?.id == reviewId) myReview = null
            reviews = reviews.filterNot { it.id == reviewId }
            recalculateSummary()
            return Result.success(Unit)
        }

        private fun recalculateSummary() {
            val count = reviews.size
            summary = ReviewRatingSummary(
                averageRating = if (count == 0) null else reviews.sumOf { it.rating } / count.toDouble(),
                reviewCount = count
            )
        }
    }
}
