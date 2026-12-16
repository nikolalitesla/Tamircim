package com.tamircim.app.ui.businessdetail

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Detay ekranındaki favori ekle/çıkar düğmesi ve geri bildirim mesajları. */
@Composable
internal fun FavoriteToggleButton(
    isFavorite: Boolean,
    isBusy: Boolean,
    errorMessage: String?,
    infoMessage: String?,
    onToggle: () -> Unit
) {
    OutlinedButton(
        onClick = onToggle,
        enabled = !isBusy,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = when {
                isBusy -> "İşleniyor..."
                isFavorite -> "Favorilerden Çıkar"
                else -> "Favorilere Ekle"
            }
        )
    }
    if (errorMessage != null) {
        Spacer(modifier = Modifier.height(8.dp))
        DetailFeedbackText(text = errorMessage, isError = true)
    }
    if (infoMessage != null) {
        Spacer(modifier = Modifier.height(8.dp))
        DetailFeedbackText(text = infoMessage, isError = false)
    }
}

/** İşletme detayından tarih, saat ve açıklama ile randevu talebi formu. */
@Composable
internal fun AppointmentRequestCard(
    isSignedIn: Boolean,
    form: AppointmentRequestForm,
    isCreatingAppointment: Boolean,
    errorMessage: String?,
    successMessage: String?,
    onSignIn: () -> Unit,
    onFormChange: ((AppointmentRequestForm) -> AppointmentRequestForm) -> Unit,
    onCreateAppointment: () -> Unit
) {
    androidx.compose.material3.Card(modifier = Modifier.fillMaxWidth()) {
        androidx.compose.foundation.layout.Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Randevu Talep Et",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (!isSignedIn) {
                Text(
                    text = "Randevu talebi oluşturmak için giriş yapın.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = onSignIn,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Giriş Yap")
                }
                return@Column
            }

            val enabled = !isCreatingAppointment
            OutlinedTextField(
                value = form.date,
                onValueChange = { value ->
                    onFormChange { it.copy(date = value) }
                },
                label = { Text(text = "Tarih (GG.AA.YYYY)") },
                placeholder = { Text(text = "Örn. 20.12.2026") },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = form.time,
                onValueChange = { value ->
                    onFormChange { it.copy(time = value) }
                },
                label = { Text(text = "Saat (SS:DD)") },
                placeholder = { Text(text = "Örn. 14:30") },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = form.note,
                onValueChange = { value ->
                    onFormChange { it.copy(note = value) }
                },
                label = { Text(text = "Açıklama (isteğe bağlı)") },
                minLines = 3,
                maxLines = 5,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "En fazla 1000 karakter. Tarih ve saat cihazınızın yerel saatine göredir.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (errorMessage != null) {
                Spacer(modifier = Modifier.height(8.dp))
                DetailFeedbackText(text = errorMessage, isError = true)
            }
            if (successMessage != null) {
                Spacer(modifier = Modifier.height(8.dp))
                DetailFeedbackText(text = successMessage, isError = false)
            }

            Spacer(modifier = Modifier.height(12.dp))
            if (isCreatingAppointment) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(24.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
            Button(
                onClick = onCreateAppointment,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (isCreatingAppointment) {
                        "Gönderiliyor..."
                    } else {
                        "Randevu Talebi Gönder"
                    }
                )
            }
        }
    }
}

@Composable
private fun DetailFeedbackText(
    text: String,
    isError: Boolean
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (isError) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.primary
        },
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}
