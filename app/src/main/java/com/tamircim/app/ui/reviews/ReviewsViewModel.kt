package com.tamircim.app.ui.reviews

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tamircim.app.data.business.ReviewTarget
import com.tamircim.app.data.business.ReviewRepository
import com.tamircim.app.data.business.SupabaseReviewRepository
import com.tamircim.app.ui.common.toUserMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Bir işletme veya ustanın değerlendirme listesi, puan özeti ve kullanıcının
 * kendi değerlendirmesini yazma/düzenleme/silme işlemlerini yönetir.
 *
 * Herkese açık liste oturum olmadan da yüklenir. Oturum kapanınca kullanıcıya
 * ait form ve kendi değerlendirmesi temizlenir; liste korunur.
 */
class ReviewsViewModel(
    private val target: ReviewTarget,
    private val repository: ReviewRepository = SupabaseReviewRepository(),
    private val testScope: CoroutineScope? = null
) : ViewModel() {

    private val workScope: CoroutineScope
        get() = testScope ?: viewModelScope

    private val _uiState = MutableStateFlow(
        ReviewsUiState(
            isConfigured = repository.isConfigured,
            isSignedIn = repository.isSignedIn
        )
    )
    val uiState: StateFlow<ReviewsUiState> = _uiState.asStateFlow()

    init {
        if (repository.isConfigured) {
            workScope.launch {
                repository.observeSignedIn().collect { signedIn ->
                    _uiState.update { current ->
                        if (signedIn) {
                            current.copy(isSignedIn = true)
                        } else {
                            current.copy(
                                isSignedIn = false,
                                myReview = null,
                                selectedRating = 0,
                                comment = "",
                                ratingError = null,
                                commentError = null,
                                isSubmitting = false,
                                actionErrorMessage = null,
                                infoMessage = null
                            )
                        }
                    }
                    loadInternal(showLoading = true)
                }
            }
        }
    }

    /** Listeyi, puan özetini ve kullanıcının kendi değerlendirmesini yeniler. */
    fun refresh() {
        if (!repository.isConfigured) return
        workScope.launch { loadInternal(showLoading = true) }
    }

    fun updateSelectedRating(rating: Int) {
        if (_uiState.value.isSubmitting) return
        _uiState.update {
            it.copy(
                selectedRating = rating.coerceIn(1, 5),
                ratingError = null,
                actionErrorMessage = null,
                infoMessage = null
            )
        }
    }

    fun updateComment(value: String) {
        if (_uiState.value.isSubmitting) return
        _uiState.update {
            it.copy(
                comment = value,
                commentError = null,
                actionErrorMessage = null,
                infoMessage = null
            )
        }
    }

    fun clearMessages() {
        _uiState.update {
            it.copy(
                actionErrorMessage = null,
                infoMessage = null,
                errorMessage = null
            )
        }
    }

    /** Yeni değerlendirme oluşturur veya kullanıcının mevcut değerlendirmesini günceller. */
    fun submitReview() {
        val state = _uiState.value
        if (!state.isSignedIn) {
            _uiState.update {
                it.copy(
                    actionErrorMessage = "Değerlendirme yapmak için giriş yapmalısınız.",
                    infoMessage = null
                )
            }
            return
        }
        if (state.isSubmitting) return

        val validation = validateReviewInput(state.selectedRating, state.comment)
        if (!validation.isValid) {
            _uiState.update {
                it.copy(
                    ratingError = validation.ratingError,
                    commentError = validation.commentError,
                    actionErrorMessage = null,
                    infoMessage = null
                )
            }
            return
        }

        val rating = state.selectedRating
        val trimmedComment = state.comment.trim()
        val existingReview = state.myReview

        workScope.launch {
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    ratingError = null,
                    commentError = null,
                    actionErrorMessage = null,
                    infoMessage = null
                )
            }

            val result = if (existingReview == null) {
                repository.submitReview(target, rating, trimmedComment)
            } else {
                repository.updateReview(existingReview.id, rating, trimmedComment)
            }

            if (!_uiState.value.isSignedIn) return@launch

            if (result.isSuccess) {
                loadInternal(showLoading = false)
                if (!_uiState.value.isSignedIn) return@launch
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        ratingError = null,
                        commentError = null,
                        actionErrorMessage = null,
                        infoMessage = if (existingReview == null) {
                            "Değerlendirmeniz kaydedildi."
                        } else {
                            "Değerlendirmeniz güncellendi."
                        }
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        actionErrorMessage = result.exceptionOrNull().toUserMessage(
                            "Değerlendirme kaydedilemedi. Lütfen tekrar deneyin."
                        ),
                        infoMessage = null
                    )
                }
            }
        }
    }

    /** Kullanıcının kendi değerlendirmesini siler. */
    fun deleteReview() {
        val state = _uiState.value
        if (!state.isSignedIn) {
            _uiState.update {
                it.copy(
                    actionErrorMessage = "Değerlendirme silmek için giriş yapmalısınız.",
                    infoMessage = null
                )
            }
            return
        }
        if (state.isSubmitting) return
        val myReview = state.myReview ?: return

        workScope.launch {
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    actionErrorMessage = null,
                    infoMessage = null
                )
            }

            val result = repository.deleteReview(myReview.id)

            if (!_uiState.value.isSignedIn) return@launch

            if (result.isSuccess) {
                loadInternal(showLoading = false)
                if (!_uiState.value.isSignedIn) return@launch
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        myReview = null,
                        selectedRating = 0,
                        comment = "",
                        ratingError = null,
                        commentError = null,
                        actionErrorMessage = null,
                        infoMessage = "Değerlendirmeniz silindi."
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        actionErrorMessage = result.exceptionOrNull().toUserMessage(
                            "Değerlendirme silinemedi. Lütfen tekrar deneyin."
                        ),
                        infoMessage = null
                    )
                }
            }
        }
    }

    private suspend fun loadInternal(showLoading: Boolean) {
        val signedInAtStart = repository.isSignedIn
        if (showLoading) {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        }

        val reviewsResult = repository.getReviews(target)
        val summaryResult = repository.getRatingSummary(target)
        val myReviewResult = if (signedInAtStart) {
            repository.getMyReview(target)
        } else {
            null
        }

        if (_uiState.value.isSignedIn != signedInAtStart) return

        val reviewsError = if (reviewsResult.isFailure) {
            reviewsResult.exceptionOrNull().toUserMessage(
                "Değerlendirmeler yüklenemedi. Lütfen tekrar deneyin."
            )
        } else {
            null
        }
        val summaryError = if (summaryResult.isFailure) {
            summaryResult.exceptionOrNull().toUserMessage(
                "Puan bilgisi yüklenemedi. Lütfen tekrar deneyin."
            )
        } else {
            null
        }
        val myReviewError = if (myReviewResult?.isFailure == true) {
            myReviewResult.exceptionOrNull().toUserMessage(
                "Değerlendirmeniz yüklenemedi. Lütfen tekrar deneyin."
            )
        } else {
            null
        }

        val summary = summaryResult.getOrNull()
        val myReviewSucceeded = myReviewResult?.isSuccess == true
        val loadedMyReview = myReviewResult?.getOrNull()

        _uiState.update { current ->
            val reviews = if (reviewsResult.isSuccess) {
                reviewsResult.getOrDefault(emptyList())
            } else {
                current.reviews
            }
            val averageRating = if (summaryResult.isSuccess) {
                summary?.averageRating
            } else {
                current.averageRating
            }
            val reviewCount = if (summaryResult.isSuccess) {
                summary?.reviewCount ?: 0
            } else {
                current.reviewCount
            }
            val myReview = when {
                !signedInAtStart -> null
                myReviewSucceeded -> loadedMyReview
                else -> current.myReview
            }
            val selectedRating = when {
                !signedInAtStart -> 0
                myReviewSucceeded -> loadedMyReview?.rating ?: 0
                else -> current.selectedRating
            }
            val comment = when {
                !signedInAtStart -> ""
                myReviewSucceeded -> loadedMyReview?.comment.orEmpty()
                else -> current.comment
            }
            current.copy(
                isLoading = false,
                reviews = reviews,
                averageRating = averageRating,
                reviewCount = reviewCount,
                myReview = myReview,
                selectedRating = selectedRating,
                comment = comment,
                ratingError = null,
                commentError = null,
                errorMessage = reviewsError ?: summaryError ?: myReviewError
            )
        }
    }

    companion object {
        /** Compose `viewModel(key = ..., factory = ...)` için hedefe özel fabrika. */
        fun factory(target: ReviewTarget): ViewModelProvider.Factory = viewModelFactory {
            initializer { ReviewsViewModel(target = target) }
        }
    }
}
