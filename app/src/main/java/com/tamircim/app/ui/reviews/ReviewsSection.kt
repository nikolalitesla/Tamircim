package com.tamircim.app.ui.reviews

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamircim.app.data.business.AppointmentDateTime
import com.tamircim.app.data.business.Review
import com.tamircim.app.data.business.ReviewTarget

/**
 * İşletme detay ve usta profili ekranlarında kullanılan ortak değerlendirme
 * bölümü: ortalama puan, yıldızlı yorum listesi ve yazma/düzenleme/silme formu.
 */
@Composable
fun ReviewsSection(
    viewModel: ReviewsViewModel,
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()

    ReviewsSectionContent(
        uiState = uiState,
        onSignIn = onSignIn,
        onRetry = viewModel::refresh,
        onRatingChange = viewModel::updateSelectedRating,
        onCommentChange = viewModel::updateComment,
        onSubmit = viewModel::submitReview,
        onDelete = viewModel::deleteReview,
        modifier = modifier
    )
}

/** Usta profil ekranının değerlendirme bölümü için hedefe özel ViewModel üretir. */
@Composable
fun MechanicReviewsSection(
    mechanicId: String,
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier
) {
    val viewModel: ReviewsViewModel = viewModel(
        key = "reviews_mechanic_$mechanicId",
        factory = ReviewsViewModel.factory(ReviewTarget.Mechanic(mechanicId))
    )
    ReviewsSection(
        viewModel = viewModel,
        onSignIn = onSignIn,
        modifier = modifier
    )
}

@Composable
private fun ReviewsSectionContent(
    uiState: ReviewsUiState,
    onSignIn: () -> Unit,
    onRetry: () -> Unit,
    onRatingChange: (Int) -> Unit,
    onCommentChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "Değerlendirmeler",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (!uiState.isConfigured) {
            SectionMessageText(
                text = "Değerlendirmeler şu anda yüklenemiyor. " +
                    "Supabase bağlantı bilgileri tanımlı değil.",
                isError = true
            )
            return@Column
        }

        RatingSummaryCard(uiState = uiState)

        Spacer(modifier = Modifier.height(12.dp))
        ReviewFormCard(
            uiState = uiState,
            onSignIn = onSignIn,
            onRatingChange = onRatingChange,
            onCommentChange = onCommentChange,
            onSubmit = onSubmit,
            onDelete = onDelete
        )

        Spacer(modifier = Modifier.height(12.dp))
        when {
            uiState.isLoading && uiState.reviews.isEmpty() -> CircularProgressIndicator(
                modifier = Modifier
                    .padding(top = 12.dp)
                    .align(Alignment.CenterHorizontally)
                    .size(28.dp)
            )

            uiState.errorMessage != null && uiState.reviews.isEmpty() -> {
                SectionMessageText(text = uiState.errorMessage, isError = true)
                OutlinedButton(
                    onClick = onRetry,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(text = "Tekrar Dene")
                }
            }

            uiState.isEmpty -> {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Henüz değerlendirme yok.",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Bu işletme veya usta için ilk değerlendirmeyi siz yazabilirsiniz.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            else -> {
                if (uiState.errorMessage != null) {
                    SectionMessageText(text = uiState.errorMessage, isError = true)
                    OutlinedButton(
                        onClick = onRetry,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(text = "Tekrar Dene")
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
                uiState.reviews.forEach { review ->
                    ReviewCard(
                        review = review,
                        isOwnReview = uiState.myReview?.id == review.id
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun RatingSummaryCard(uiState: ReviewsUiState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Ortalama Puan",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            if (uiState.hasRatingSummary) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "★",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${formatAverageRating(uiState.averageRating)} / 5",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "(${uiState.reviewCount} değerlendirme)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Text(
                    text = "Henüz değerlendirme yok.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ReviewFormCard(
    uiState: ReviewsUiState,
    onSignIn: () -> Unit,
    onRatingChange: (Int) -> Unit,
    onCommentChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = when {
                    uiState.isOwnReviewHidden -> "Değerlendirmeniz"
                    uiState.isEditing -> "Değerlendirmenizi Düzenleyin"
                    else -> "Değerlendirme Yap"
                },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))

            if (!uiState.isSignedIn) {
                Text(
                    text = "Değerlendirme yapmak için giriş yapmanız gerekir.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = onSignIn) {
                    Text(text = "Giriş Yap")
                }
                return@Column
            }

            if (uiState.isOwnReviewHidden) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Değerlendirmeniz yönetici moderasyonu tarafından gizlendiği " +
                        "için herkese açık listede görünmüyor. Gizlenen bir değerlendirme " +
                        "düzenlenemez; dilerseniz silebilirsiniz.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                ReviewActionMessages(uiState = uiState)
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onDelete,
                    enabled = !uiState.isSubmitting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Değerlendirmeyi Sil")
                }
                return@Column
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Puanınız",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                for (star in 1..5) {
                    TextButton(
                        onClick = { onRatingChange(star) },
                        enabled = !uiState.isSubmitting,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                    ) {
                        Text(
                            text = if (star <= uiState.selectedRating) "★" else "☆",
                            style = MaterialTheme.typography.headlineSmall,
                            color = if (star <= uiState.selectedRating) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
            Text(
                text = if (uiState.selectedRating > 0) {
                    "Seçilen puan: ${uiState.selectedRating} / 5"
                } else {
                    "Yıldız seçin"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            uiState.ratingError?.let { message ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = uiState.comment,
                onValueChange = onCommentChange,
                label = { Text(text = "Yorumunuz") },
                minLines = 3,
                maxLines = 6,
                enabled = !uiState.isSubmitting,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Deneyiminizi paylaşın.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${uiState.comment.length} / $MAX_REVIEW_COMMENT_LENGTH",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            uiState.commentError?.let { message ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            ReviewActionMessages(uiState = uiState)

            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onSubmit,
                enabled = !uiState.isSubmitting,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = when {
                        uiState.isSubmitting -> "Kaydediliyor..."
                        uiState.isEditing -> "Değerlendirmeyi Güncelle"
                        else -> "Değerlendirmeyi Gönder"
                    }
                )
            }
            if (uiState.isEditing) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onDelete,
                    enabled = !uiState.isSubmitting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Değerlendirmeyi Sil")
                }
            }
        }
    }
}

@Composable
private fun ReviewActionMessages(uiState: ReviewsUiState) {
    uiState.actionErrorMessage?.let { message ->
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error
        )
    }
    uiState.infoMessage?.let { message ->
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun ReviewCard(
    review: Review,
    isOwnReview: Boolean
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = review.authorDisplayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isOwnReview) {
                        Text(
                            text = "Sizin değerlendirmeniz",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Text(
                    text = formatStarRating(review.rating),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "${review.rating} / 5",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = review.comment,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = AppointmentDateTime.formatForDisplay(review.createdAt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SectionMessageText(
    text: String,
    isError: Boolean = false
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (isError) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    )
}
