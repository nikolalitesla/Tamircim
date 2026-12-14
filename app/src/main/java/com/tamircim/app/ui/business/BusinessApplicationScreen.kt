package com.tamircim.app.ui.business

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamircim.app.data.business.BusinessApplication
import com.tamircim.app.data.business.BusinessApplicationStatus

/**
 * İşletme başvurusu ekranı.
 *
 * Kullanıcının kendi başvurularını (en yeniden eskiye) listeler ve bekleyen
 * başvurusu yoksa yeni başvuru formunu gösterir. Başvurular kullanıcıya
 * özeldir; oturum yoksa ekran kapanır.
 */
@Composable
fun BusinessApplicationScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BusinessApplicationViewModel = viewModel(
        factory = BusinessApplicationViewModel.Factory
    )
) {
    val uiState by viewModel.uiState.collectAsState()

    // Oturum kapanırsa başvuru ekranında kalınmaz.
    LaunchedEffect(uiState.isConfigured, uiState.isSignedIn) {
        if (uiState.isConfigured && !uiState.isSignedIn) onBack()
    }

    BusinessApplicationContent(
        uiState = uiState,
        onBack = onBack,
        onRetry = viewModel::refresh,
        onFormChange = viewModel::updateForm,
        onSubmit = viewModel::submitApplication,
        modifier = modifier
    )
}

@Composable
private fun BusinessApplicationContent(
    uiState: BusinessApplicationUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onFormChange: ((BusinessApplicationForm) -> BusinessApplicationForm) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            ScreenHeader(onBack = onBack)

            when {
                !uiState.isConfigured -> MessageText(
                    text = "Supabase bağlantı bilgileri tanımlı değil. Uygulama " +
                        "yöneticisi local.properties dosyasına gerekli değerleri eklemelidir.",
                    isError = true
                )

                !uiState.isSignedIn -> MessageText(
                    text = "Başvuru yapmak için giriş yapmalısınız."
                )

                else -> {
                    ApplicationsSection(
                        uiState = uiState,
                        onRetry = onRetry
                    )
                    if (!uiState.hasPendingApplication) {
                        ApplicationFormSection(
                            uiState = uiState,
                            onFormChange = onFormChange,
                            onSubmit = onSubmit
                        )
                    } else {
                        MessageText(
                            text = "Bekleyen başvurunuz inceleniyor. Sonuçlandıktan sonra " +
                                "yeni bir başvuru oluşturabilirsiniz."
                        )
                    }
                }
            }

            StatusMessages(
                errorMessage = uiState.errorMessage,
                infoMessage = uiState.infoMessage
            )
        }
    }
}

@Composable
private fun ScreenHeader(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, top = 16.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = onBack) {
            Text(text = "Geri")
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "İşletme Başvurusu",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
private fun ApplicationsSection(
    uiState: BusinessApplicationUiState,
    onRetry: () -> Unit
) {
    Text(
        text = "Başvurularım",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(start = 24.dp, top = 16.dp, end = 24.dp)
    )
    Spacer(modifier = Modifier.height(8.dp))

    when {
        uiState.isLoading && uiState.applications.isEmpty() -> {
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(start = 24.dp, top = 8.dp)
                    .size(28.dp)
            )
        }

        uiState.applications.isEmpty() -> {
            MessageText(text = "Henüz başvurunuz yok.")
        }

        else -> {
            uiState.applications.forEach { application ->
                ApplicationCard(
                    application = application,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                )
            }
        }
    }

    if (uiState.errorMessage != null && uiState.applications.isEmpty() && !uiState.isLoading) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Button(onClick = onRetry) {
                Text(text = "Tekrar Dene")
            }
        }
    }
}

@Composable
private fun ApplicationCard(
    application: BusinessApplication,
    modifier: Modifier = Modifier
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = application.businessName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                StatusBadge(status = application.status)
            }
            val location = listOfNotNull(
                application.district?.takeIf { it.isNotBlank() },
                application.city.takeIf { it.isNotBlank() }
            ).joinToString(", ")
            if (location.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = location,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Tarih: " + application.createdAt.take(10),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatusBadge(status: String) {
    val label: String
    val containerColor: androidx.compose.ui.graphics.Color
    val contentColor: androidx.compose.ui.graphics.Color
    when (status) {
        BusinessApplicationStatus.PENDING -> {
            label = "İnceleniyor"
            containerColor = MaterialTheme.colorScheme.secondaryContainer
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        }

        BusinessApplicationStatus.APPROVED -> {
            label = "Onaylandı"
            containerColor = MaterialTheme.colorScheme.primaryContainer
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        }

        BusinessApplicationStatus.REJECTED -> {
            label = "Reddedildi"
            containerColor = MaterialTheme.colorScheme.errorContainer
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        }

        else -> {
            // Bilinmeyen/ileride eklenecek durumlarda uygulama çökmez.
            label = status.ifBlank { "Bilinmiyor" }
            containerColor = MaterialTheme.colorScheme.surfaceVariant
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun ApplicationFormSection(
    uiState: BusinessApplicationUiState,
    onFormChange: ((BusinessApplicationForm) -> BusinessApplicationForm) -> Unit,
    onSubmit: () -> Unit
) {
    val form = uiState.form
    val enabled = !uiState.isSubmitting
    Text(
        text = "Yeni Başvuru",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp)
    )
    Spacer(modifier = Modifier.height(8.dp))
    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        OutlinedTextField(
            value = form.businessName,
            onValueChange = { value -> onFormChange { it.copy(businessName = value) } },
            label = { Text(text = "İşletme adı") },
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = form.description,
            onValueChange = { value -> onFormChange { it.copy(description = value) } },
            label = { Text(text = "Açıklama (isteğe bağlı)") },
            minLines = 3,
            maxLines = 5,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = form.phone,
            onValueChange = { value -> onFormChange { it.copy(phone = value) } },
            label = { Text(text = "Telefon (isteğe bağlı)") },
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Phone,
                imeAction = ImeAction.Next
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = form.email,
            onValueChange = { value -> onFormChange { it.copy(email = value) } },
            label = { Text(text = "E-posta (isteğe bağlı)") },
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = form.address,
            onValueChange = { value -> onFormChange { it.copy(address = value) } },
            label = { Text(text = "Adres") },
            minLines = 2,
            maxLines = 3,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = form.city,
            onValueChange = { value -> onFormChange { it.copy(city = value) } },
            label = { Text(text = "İl") },
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = form.district,
            onValueChange = { value -> onFormChange { it.copy(district = value) } },
            label = { Text(text = "İlçe (isteğe bağlı)") },
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(20.dp))
        if (uiState.isSubmitting) {
            CircularProgressIndicator(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(24.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
        }
        Button(
            onClick = onSubmit,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = "Başvuruyu Gönder")
        }
    }
}

@Composable
private fun MessageText(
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
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp)
    )
}

@Composable
private fun StatusMessages(
    errorMessage: String?,
    infoMessage: String?
) {
    if (errorMessage != null) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        )
    }
    if (infoMessage != null) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = infoMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        )
    }
}
