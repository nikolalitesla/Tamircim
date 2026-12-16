package com.tamircim.app.ui.businessowner

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamircim.app.data.business.BusinessStatus
import com.tamircim.app.data.business.ManagedBusiness
import com.tamircim.app.data.business.ServiceCategory

/**
 * İşletme sahibinin kendi işletme bilgilerini görüntülediği ve düzenlediği ekran.
 *
 * Yalnızca `owner` üyeliği bulunan işletmeler listelenir; güncelleme formu
 * izin verilen alanlarla sınırlıdır. Yetkilendirme sunucuda RLS ve kolon
 * yetkileriyle sağlanır.
 */
@Composable
fun BusinessOwnerScreen(
    onBack: () -> Unit,
    onOpenTeamManagement: (String) -> Unit = {},
    onOpenAppointmentManagement: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: BusinessOwnerViewModel = viewModel(
        factory = BusinessOwnerViewModel.Factory
    )
) {
    val uiState by viewModel.uiState.collectAsState()
    // İşletme verilerini güncel tutmak için ekrana her girişte senkronize ol.
    // Ekran kompozisyona girince bir kez çalışır; recomposition tekrar istek üretmez.
    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    // Oturum kapanırsa işletme yönetimi ekranında kalınmaz.
    LaunchedEffect(uiState.isConfigured, uiState.isSignedIn) {
        if (uiState.isConfigured && !uiState.isSignedIn) onBack()
    }

    BusinessOwnerContent(
        uiState = uiState,
        onBack = onBack,
        onRetry = viewModel::refresh,
        onStartEdit = viewModel::startEdit,
        onCancelEdit = viewModel::cancelEdit,
        onFormChange = viewModel::updateForm,
        onToggleCategory = viewModel::toggleCategory,
        onSave = viewModel::save,
        onOpenTeamManagement = onOpenTeamManagement,
        onOpenAppointmentManagement = onOpenAppointmentManagement,
        modifier = modifier
    )
}

@Composable
private fun BusinessOwnerContent(
    uiState: BusinessOwnerUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onStartEdit: (ManagedBusiness) -> Unit,
    onCancelEdit: () -> Unit,
    onFormChange: ((BusinessForm) -> BusinessForm) -> Unit,
    onToggleCategory: (String) -> Unit,
    onSave: () -> Unit,
    onOpenTeamManagement: (String) -> Unit,
    onOpenAppointmentManagement: (String) -> Unit,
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
                    text = "İşletme bilgilerinizi görmek için giriş yapmalısınız."
                )

                uiState.isLoading && uiState.businesses.isEmpty() -> {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(top = 24.dp)
                            .align(Alignment.CenterHorizontally)
                            .size(28.dp)
                    )
                }

                uiState.errorMessage != null && uiState.businesses.isEmpty() -> {
                    MessageText(text = uiState.errorMessage, isError = true)
                    Button(
                        onClick = onRetry,
                        modifier = Modifier
                            .padding(horizontal = 24.dp)
                            .align(Alignment.CenterHorizontally)
                    ) {
                        Text(text = "Tekrar Dene")
                    }
                }

                uiState.businesses.isEmpty() -> MessageText(
                    text = "Henüz yönetebileceğiniz bir işletme bulunmuyor. " +
                        "Başvurunuz onaylandığında işletmeniz burada görünecek."
                )

                else -> {
                    if (uiState.editingBusinessId == null) {
                        StatusMessages(
                            errorMessage = uiState.errorMessage,
                            infoMessage = uiState.infoMessage
                        )
                        if (!uiState.isCategoryDataReady) {
                            TextButton(
                                onClick = onRetry,
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text(text = "Kategorileri Yeniden Yükle")
                            }
                        }
                    }
                    uiState.businesses.forEach { business ->
                        if (business.id == uiState.editingBusinessId) {
                            BusinessEditCard(
                                form = uiState.form,
                                categories = uiState.categories,
                                isSaving = uiState.isSaving,
                                errorMessage = uiState.errorMessage,
                                onFormChange = onFormChange,
                                onToggleCategory = onToggleCategory,
                                onCancel = onCancelEdit,
                                onSave = onSave
                            )
                        } else {
                            BusinessCard(
                                business = business,
                                enabled = !uiState.isSaving && uiState.isCategoryDataReady,
                                teamManagementEnabled = !uiState.isSaving,
                                onEdit = { onStartEdit(business) },
                                onOpenTeamManagement = {
                                    onOpenTeamManagement(business.id)
                                },
                                onOpenAppointmentManagement = {
                                    onOpenAppointmentManagement(business.id)
                                }
                            )
                        }
                    }
                }
            }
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
            text = "İşletmelerim",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
private fun BusinessCard(
    business: ManagedBusiness,
    enabled: Boolean,
    teamManagementEnabled: Boolean,
    onEdit: () -> Unit,
    onOpenTeamManagement: () -> Unit,
    onOpenAppointmentManagement: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = business.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                StatusBadge(status = business.status)
            }

            if (!business.description.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = business.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            BusinessInfoLine(label = "Telefon", value = business.phone)
            BusinessInfoLine(label = "E-posta", value = business.email)
            BusinessInfoLine(label = "Adres", value = business.address)
            BusinessInfoLine(
                label = "İl / İlçe",
                value = listOfNotNull(
                    business.city.takeIf { it.isNotBlank() },
                    business.district?.takeIf { it.isNotBlank() }
                ).joinToString(" / ")
            )
            BusinessInfoLine(label = "Son güncelleme", value = business.updatedAt.take(10))

            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onEdit,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = "Düzenle")
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onOpenAppointmentManagement,
                enabled = teamManagementEnabled,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = "Randevu Yönetimi")
            }
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = onOpenTeamManagement,
                enabled = teamManagementEnabled,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = "Ekip Yönetimi")
            }
        }
    }
}

@Composable
private fun BusinessInfoLine(
    label: String,
    value: String?
) {
    if (value.isNullOrBlank()) return
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = "$label: $value",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun BusinessEditCard(
    form: BusinessForm,
    categories: List<ServiceCategory>,
    isSaving: Boolean,
    errorMessage: String?,
    onFormChange: ((BusinessForm) -> BusinessForm) -> Unit,
    onToggleCategory: (String) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit
) {
    val enabled = !isSaving
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "İşletme Bilgilerini Düzenle",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = form.name,
                onValueChange = { value -> onFormChange { it.copy(name = value) } },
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
                maxLines = 6,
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
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = form.latitude,
                onValueChange = { value -> onFormChange { it.copy(latitude = value) } },
                label = { Text(text = "Enlem (isteğe bağlı)") },
                singleLine = true,
                enabled = enabled,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = form.longitude,
                onValueChange = { value -> onFormChange { it.copy(longitude = value) } },
                label = { Text(text = "Boylam (isteğe bağlı)") },
                singleLine = true,
                enabled = enabled,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Hizmet kategorileri",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Birden fazla kategori seçebilirsiniz.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (categories.isEmpty()) {
                Text(
                    text = "Kategori listesi yüklenemedi.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                CategorySelector(
                    categories = categories,
                    selectedCategoryIds = form.categoryIds,
                    enabled = enabled,
                    onToggleCategory = onToggleCategory
                )
            }

            if (errorMessage != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            if (isSaving) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(24.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(text = "Vazgeç")
                }
                Button(
                    onClick = onSave,
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(text = if (isSaving) "Kaydediliyor..." else "Kaydet")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategorySelector(
    categories: List<ServiceCategory>,
    selectedCategoryIds: Set<String>,
    enabled: Boolean,
    onToggleCategory: (String) -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        categories.forEach { category ->
            FilterChip(
                selected = category.id in selectedCategoryIds,
                onClick = { onToggleCategory(category.id) },
                enabled = enabled,
                label = { Text(text = category.name) }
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
        BusinessStatus.PUBLISHED -> {
            label = "Yayında"
            containerColor = MaterialTheme.colorScheme.primaryContainer
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        }

        BusinessStatus.SUSPENDED -> {
            label = "Askıya Alındı"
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
            .padding(horizontal = 24.dp, vertical = 4.dp)
    )
}

@Composable
private fun StatusMessages(
    errorMessage: String?,
    infoMessage: String?
) {
    if (errorMessage != null) {
        Spacer(modifier = Modifier.height(8.dp))
        MessageText(text = errorMessage, isError = true)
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
