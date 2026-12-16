package com.tamircim.app.ui.common

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tamircim.app.data.business.AppointmentStatus

/** Randevu durumunu Türkçe etiketiyle renkli bir rozet olarak gösterir. */
@Composable
internal fun AppointmentStatusBadge(
    status: String,
    modifier: Modifier = Modifier
) {
    val label: String
    val containerColor: androidx.compose.ui.graphics.Color
    val contentColor: androidx.compose.ui.graphics.Color
    when (status.trim().lowercase()) {
        AppointmentStatus.PENDING -> {
            label = AppointmentStatus.label(status)
            containerColor = MaterialTheme.colorScheme.primaryContainer
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        }

        AppointmentStatus.APPROVED -> {
            label = AppointmentStatus.label(status)
            containerColor = MaterialTheme.colorScheme.secondaryContainer
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        }

        AppointmentStatus.REJECTED -> {
            label = AppointmentStatus.label(status)
            containerColor = MaterialTheme.colorScheme.errorContainer
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        }

        AppointmentStatus.COMPLETED -> {
            label = AppointmentStatus.label(status)
            containerColor = MaterialTheme.colorScheme.tertiaryContainer
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
        }

        else -> {
            label = AppointmentStatus.label(status)
            containerColor = MaterialTheme.colorScheme.surfaceVariant
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small,
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
