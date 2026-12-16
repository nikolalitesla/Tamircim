package com.tamircim.app.ui.business

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamircim.app.data.business.BusinessApplication
import com.tamircim.app.data.business.BusinessApplicationDocument
import com.tamircim.app.data.business.BusinessApplicationDocumentRules
import com.tamircim.app.data.business.BusinessApplicationDocumentUpload
import com.tamircim.app.data.business.BusinessApplicationStatus
import com.tamircim.app.data.business.InvalidBusinessApplicationDocumentException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private val DOCUMENT_PICKER_MIME_TYPES = arrayOf(
    BusinessApplicationDocumentRules.MIME_PDF,
    BusinessApplicationDocumentRules.MIME_JPEG,
    BusinessApplicationDocumentRules.MIME_PNG
)

/**
 * İşletme başvurusu ekranı.
 *
 * Kullanıcının kendi başvurularını (en yeniden eskiye), başvuruya yüklenmiş
 * belgeleri ve yönetici açıklamalarını gösterir. Yeni başvuru formu yalnızca
 * açık veya onaylanmış başvurusu olmayan kullanıcıya gösterilir. Ek belge
 * yükleme alanı yalnızca yönetici ek belge istediğinde görünür. Belge seçimi
 * platformun güvenli belge seçicisi (SAF) ile yapılır.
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var resubmitTargetId by rememberSaveable { mutableStateOf<String?>(null) }

    val newDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                readPickedDocument(context.contentResolver, uri)
                    .onSuccess { viewModel.addSelectedDocument(it) }
                    .onFailure {
                        viewModel.showDocumentReadError(
                            it.message ?: "Seçilen dosya okunamadı. Lütfen tekrar deneyin."
                        )
                    }
            }
        }
    }

    val resubmitDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val targetId = resubmitTargetId
        resubmitTargetId = null
        if (uri != null && targetId != null) {
            scope.launch {
                readPickedDocument(context.contentResolver, uri)
                    .onSuccess { viewModel.addResubmitDocument(targetId, it) }
                    .onFailure {
                        viewModel.showDocumentReadError(
                            it.message ?: "Seçilen dosya okunamadı. Lütfen tekrar deneyin."
                        )
                    }
            }
        }
    }

    // Oturum gerçekten kapandığında başvuru ekranında kalınmaz. Oturumun
    // depodan yüklenmesi sırasında (veya ekran yeniden oluşturulduğunda)
    // geçici "giriş yok" durumu yanlışlıkla ekrandan çıkarmaz.
    LaunchedEffect(uiState.isConfigured, uiState.isAuthResolved, uiState.isSignedIn) {
        if (uiState.isConfigured && uiState.isAuthResolved && !uiState.isSignedIn) {
            onBack()
        }
    }

    BusinessApplicationContent(
        uiState = uiState,
        onBack = onBack,
        onRetry = viewModel::refresh,
        onFormChange = viewModel::updateForm,
        onSubmit = viewModel::submitApplication,
        onPickDocument = { newDocumentLauncher.launch(DOCUMENT_PICKER_MIME_TYPES) },
        onRemoveSelectedDocument = viewModel::removeSelectedDocument,
        onPickResubmitDocument = { applicationId ->
            resubmitTargetId = applicationId
            resubmitDocumentLauncher.launch(DOCUMENT_PICKER_MIME_TYPES)
        },
        onRemoveResubmitDocument = viewModel::removeResubmitDocument,
        onSubmitDocuments = viewModel::submitApplicationDocuments,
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
    onPickDocument: () -> Unit,
    onRemoveSelectedDocument: (Int) -> Unit,
    onPickResubmitDocument: (String) -> Unit,
    onRemoveResubmitDocument: (String, Int) -> Unit,
    onSubmitDocuments: (String) -> Unit,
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

                !uiState.isAuthResolved -> CircularProgressIndicator(
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .size(28.dp)
                )

                !uiState.isSignedIn -> MessageText(
                    text = "Başvuru yapmak için giriş yapmalısınız."
                )

                else -> {
                    ApplicationsSection(
                        uiState = uiState,
                        onRetry = onRetry,
                        onPickResubmitDocument = onPickResubmitDocument,
                        onRemoveResubmitDocument = onRemoveResubmitDocument,
                        onSubmitDocuments = onSubmitDocuments
                    )
                    when {
                        uiState.canCreateNewApplication -> ApplicationFormSection(
                            uiState = uiState,
                            onFormChange = onFormChange,
                            onPickDocument = onPickDocument,
                            onRemoveSelectedDocument = onRemoveSelectedDocument,
                            onSubmit = onSubmit
                        )

                        uiState.hasApprovedApplication -> MessageText(
                            text = "Onaylanmış bir işletme başvurunuz bulunuyor. " +
                                "Yeni başvuru oluşturamazsınız."
                        )

                        else -> MessageText(
                            text = "Açık bir başvurunuz var. Durumunu yukarıdan takip " +
                                "edebilirsiniz; sonuçlandıktan sonra yeni başvuru açabilirsiniz."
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
    onRetry: () -> Unit,
    onPickResubmitDocument: (String) -> Unit,
    onRemoveResubmitDocument: (String, Int) -> Unit,
    onSubmitDocuments: (String) -> Unit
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
                    documents = uiState.documentsFor(application.id),
                    selectedDocuments = uiState.resubmitDocumentsFor(application.id),
                    isBusy = uiState.isDocumentActionInProgress,
                    isActive = uiState.activeApplicationId == application.id,
                    isSubmittingNew = uiState.isSubmitting,
                    onPickDocument = { onPickResubmitDocument(application.id) },
                    onRemoveSelectedDocument = { index ->
                        onRemoveResubmitDocument(application.id, index)
                    },
                    onSubmitDocuments = { onSubmitDocuments(application.id) },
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
    documents: List<BusinessApplicationDocument>,
    selectedDocuments: List<BusinessApplicationDocumentUpload>,
    isBusy: Boolean,
    isActive: Boolean,
    isSubmittingNew: Boolean,
    onPickDocument: () -> Unit,
    onRemoveSelectedDocument: (Int) -> Unit,
    onSubmitDocuments: () -> Unit,
    modifier: Modifier = Modifier
) {
    val actionInProgress = isActive && isBusy
    val controlsEnabled = !isBusy && !isSubmittingNew
    val canUploadAdditionalDocuments =
        application.status == BusinessApplicationStatus.ADDITIONAL_DOCUMENTS_REQUIRED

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

            application.reviewNote?.trim()?.takeIf { it.isNotEmpty() }?.let { note ->
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    color = if (application.status == BusinessApplicationStatus.REJECTED) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    },
                    contentColor = if (application.status == BusinessApplicationStatus.REJECTED) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    },
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = when (application.status) {
                                BusinessApplicationStatus.REJECTED -> "Ret Açıklaması"
                                BusinessApplicationStatus.ADDITIONAL_DOCUMENTS_REQUIRED ->
                                    "Ek Belge Talebi"
                                else -> "Yönetici Açıklaması"
                            },
                            style = MaterialTheme.typography.labelMedium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Başvuru Belgeleri",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            if (documents.isEmpty()) {
                Text(
                    text = "Bu başvuruya henüz belge yüklenmedi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                documents.forEach { document ->
                    UploadedDocumentRow(document = document)
                }
            }

            when (application.status) {
                BusinessApplicationStatus.PENDING -> {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Başvurunuz inceleme bekliyor. Belgeleriniz yönetici " +
                            "tarafından incelenecek.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                BusinessApplicationStatus.UNDER_REVIEW -> {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Başvurunuz yönetici tarafından inceleniyor.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                else -> Unit
            }

            if (canUploadAdditionalDocuments) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "İstenen Ek Belgeler",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Yöneticinin istediği belgeleri ekleyin. Yükleme " +
                        "tamamlandığında başvurunuz yeniden incelemeye gönderilir. " +
                        "PDF, JPEG veya PNG; belge başına en fazla 10 MB.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (selectedDocuments.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    selectedDocuments.forEachIndexed { index, document ->
                        SelectedDocumentRow(
                            fileName = document.fileName,
                            fileSize = document.bytes.size.toLong(),
                            enabled = controlsEnabled,
                            onRemove = { onRemoveSelectedDocument(index) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onPickDocument,
                        enabled = controlsEnabled,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(text = "Belge Seç")
                    }
                    Button(
                        onClick = onSubmitDocuments,
                        enabled = controlsEnabled && selectedDocuments.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(text = "Yükle ve Gönder")
                    }
                }
                if (actionInProgress) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Belgeler işleniyor...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UploadedDocumentRow(document: BusinessApplicationDocument) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = document.fileName,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = BusinessApplicationDocumentRules.formatFileSize(document.fileSize),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SelectedDocumentRow(
    fileName: String,
    fileSize: Long,
    enabled: Boolean,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = fileName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = BusinessApplicationDocumentRules.formatFileSize(fileSize),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(onClick = onRemove, enabled = enabled) {
            Text(text = "Kaldır")
        }
    }
}

@Composable
private fun StatusBadge(status: String) {
    val label: String
    val containerColor = when (status) {
        BusinessApplicationStatus.PENDING -> MaterialTheme.colorScheme.secondaryContainer
        BusinessApplicationStatus.UNDER_REVIEW -> MaterialTheme.colorScheme.tertiaryContainer
        BusinessApplicationStatus.ADDITIONAL_DOCUMENTS_REQUIRED ->
            MaterialTheme.colorScheme.errorContainer
        BusinessApplicationStatus.APPROVED -> MaterialTheme.colorScheme.primaryContainer
        BusinessApplicationStatus.REJECTED -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = when (status) {
        BusinessApplicationStatus.PENDING -> MaterialTheme.colorScheme.onSecondaryContainer
        BusinessApplicationStatus.UNDER_REVIEW -> MaterialTheme.colorScheme.onTertiaryContainer
        BusinessApplicationStatus.ADDITIONAL_DOCUMENTS_REQUIRED ->
            MaterialTheme.colorScheme.onErrorContainer
        BusinessApplicationStatus.APPROVED -> MaterialTheme.colorScheme.onPrimaryContainer
        BusinessApplicationStatus.REJECTED -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    when (status) {
        BusinessApplicationStatus.PENDING -> label = "İnceleme Bekliyor"
        BusinessApplicationStatus.UNDER_REVIEW -> label = "İnceleniyor"
        BusinessApplicationStatus.ADDITIONAL_DOCUMENTS_REQUIRED -> label = "Ek Belge Gerekli"
        BusinessApplicationStatus.APPROVED -> label = "Onaylandı"
        BusinessApplicationStatus.REJECTED -> label = "Reddedildi"
        else -> label = status.ifBlank { "Bilinmiyor" }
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
    onPickDocument: () -> Unit,
    onRemoveSelectedDocument: (Int) -> Unit,
    onSubmit: () -> Unit
) {
    val form = uiState.form
    val enabled = !uiState.isSubmitting && !uiState.isDocumentActionInProgress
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

        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Başvuru Belgeleri",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "İsteğe bağlı olarak bir veya birden fazla PDF, JPEG veya PNG " +
                "belge ekleyebilirsiniz (belge başına en fazla 10 MB). " +
                "Belgeler gizli tutulur ve yalnızca yetkili kişiler erişebilir.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (uiState.selectedDocuments.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            uiState.selectedDocuments.forEachIndexed { index, document ->
                SelectedDocumentRow(
                    fileName = document.fileName,
                    fileSize = document.bytes.size.toLong(),
                    enabled = enabled,
                    onRemove = { onRemoveSelectedDocument(index) }
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = onPickDocument,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = "Belge Ekle")
        }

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

/**
 * Belge seçiciden seçilen dosyayı güvenli biçimde belleğe okur.
 *
 * Tür, uzantıya veya sağlayıcının bildirdiği içerik türüne güvenilmeden
 * dosyanın ilk baytlarından algılanır; boyut okuma sırasında da sınırlanır.
 */
private suspend fun readPickedDocument(
    contentResolver: ContentResolver,
    uri: Uri
): Result<BusinessApplicationDocumentUpload> = withContext(Dispatchers.IO) {
    try {
        var displayName: String? = null
        var reportedSize: Long? = null
        contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    displayName = cursor.getString(nameIndex)
                }
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    reportedSize = cursor.getLong(sizeIndex)
                }
            }
        }
        val size = reportedSize
        if (size != null && size > BusinessApplicationDocumentRules.MAX_FILE_SIZE_BYTES) {
            throw InvalidBusinessApplicationDocumentException(
                "Her belge en fazla 10 MB olabilir."
            )
        }
        val bytes = contentResolver.openInputStream(uri)?.use { input ->
            readAtMost(input, BusinessApplicationDocumentRules.MAX_FILE_SIZE_BYTES)
        } ?: throw InvalidBusinessApplicationDocumentException("Seçilen dosya açılamadı.")
        if (bytes.isEmpty()) {
            throw InvalidBusinessApplicationDocumentException("Boş bir dosya yüklenemez.")
        }
        val mimeType = BusinessApplicationDocumentRules.detectMimeType(bytes)
            ?: throw InvalidBusinessApplicationDocumentException(
                "Yalnızca PDF, JPEG veya PNG belgeler yükleyebilirsiniz."
            )
        val extension = BusinessApplicationDocumentRules.extensionForMimeType(mimeType)
        val rawName = displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "belge.$extension"
        Result.success(
            BusinessApplicationDocumentUpload(
                fileName = rawName,
                mimeType = mimeType,
                bytes = bytes
            )
        )
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: InvalidBusinessApplicationDocumentException) {
        Result.failure(error)
    } catch (_: Throwable) {
        Result.failure(
            InvalidBusinessApplicationDocumentException(
                "Seçilen dosya okunamadı. Lütfen tekrar deneyin."
            )
        )
    }
}

private fun readAtMost(input: java.io.InputStream, maxBytes: Long): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) {
            throw InvalidBusinessApplicationDocumentException(
                "Her belge en fazla 10 MB olabilir."
            )
        }
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}
