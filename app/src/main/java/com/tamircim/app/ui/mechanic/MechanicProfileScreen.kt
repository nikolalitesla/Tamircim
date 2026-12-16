package com.tamircim.app.ui.mechanic

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamircim.app.data.business.LinkedBusiness
import com.tamircim.app.ui.components.ProfileMessageText
import com.tamircim.app.ui.components.ProfileStatusMessages
import com.tamircim.app.ui.components.ProfileSubScreenHeader
import com.tamircim.app.ui.reviews.MechanicReviewsSection

/**
 * Ustanın kendi ad/soyad, kısa tanıtım, deneyim yılı ve uzmanlık alanlarını
 * görüntüleyip düzenlediği; bağlı olduğu işletmeleri gördüğü ekran.
 *
 * Tüm okuma/yazma işlemleri oturumdaki kullanıcıya özeldir; sunucu RLS'i
 * başka kullanıcıların profillerine erişimi engeller.
 */
@Composable
fun MechanicProfileScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MechanicProfileViewModel = viewModel(
        factory = MechanicProfileViewModel.Factory
    )
) {
    val uiState by viewModel.uiState.collectAsState()
    // Usta profil verilerini güncel tutmak için ekrana her girişte senkronize ol.
    // Ekran kompozisyona girince bir kez çalışır; recomposition tekrar istek üretmez.
    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    LaunchedEffect(uiState.isConfigured, uiState.isSignedIn) {
        if (uiState.isConfigured && !uiState.isSignedIn) onBack()
    }

    MechanicProfileContent(
        uiState = uiState,
        onBack = onBack,
        onRetry = viewModel::refresh,
        onFullNameChange = viewModel::updateFullName,
        onBioChange = viewModel::updateBio,
        onExperienceYearsChange = viewModel::updateExperienceYears,
        onSpecialtiesChange = viewModel::updateSpecialtiesText,
        onSave = viewModel::save,
        modifier = modifier
    )
}

@Composable
private fun MechanicProfileContent(
    uiState: MechanicProfileUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onFullNameChange: (String) -> Unit,
    onBioChange: (String) -> Unit,
    onExperienceYearsChange: (String) -> Unit,
    onSpecialtiesChange: (String) -> Unit,
    onSave: () -> Unit,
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
            ProfileSubScreenHeader(title = "Usta Profilim", onBack = onBack)

            when {
                !uiState.isConfigured -> ProfileMessageText(
                    text = "Supabase bağlantı bilgileri tanımlı değil. Uygulama " +
                        "yöneticisi local.properties dosyasına gerekli değerleri eklemelidir.",
                    isError = true
                )

                !uiState.isSignedIn -> ProfileMessageText(
                    text = "Usta profilinizi görmek için giriş yapmalısınız."
                )

                uiState.isLoading -> {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(top = 24.dp)
                            .align(Alignment.CenterHorizontally)
                            .size(28.dp)
                    )
                }

                else -> {
                    ProfileStatusMessages(
                        errorMessage = uiState.errorMessage,
                        infoMessage = uiState.infoMessage
                    )
                    if (uiState.errorMessage != null) {
                        OutlinedButton(
                            onClick = onRetry,
                            enabled = !uiState.isSaving,
                            modifier = Modifier
                                .padding(horizontal = 24.dp)
                                .align(Alignment.CenterHorizontally)
                        ) {
                            Text(text = "Tekrar Dene")
                        }
                    }

                    MechanicProfileFormSection(
                        uiState = uiState,
                        onFullNameChange = onFullNameChange,
                        onBioChange = onBioChange,
                        onExperienceYearsChange = onExperienceYearsChange,
                        onSpecialtiesChange = onSpecialtiesChange,
                        onSave = onSave
                    )
                    LinkedBusinessesSection(businesses = uiState.linkedBusinesses)
                    uiState.userId?.let { mechanicId ->
                        Spacer(modifier = Modifier.height(8.dp))
                        MechanicReviewsSection(
                            mechanicId = mechanicId,
                            onSignIn = onBack,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MechanicProfileFormSection(
    uiState: MechanicProfileUiState,
    onFullNameChange: (String) -> Unit,
    onBioChange: (String) -> Unit,
    onExperienceYearsChange: (String) -> Unit,
    onSpecialtiesChange: (String) -> Unit,
    onSave: () -> Unit
) {
    val enabled = !uiState.isSaving
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Usta Profili",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Profiliniz, işletmelerin sizi tanımasına yardımcı olur.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = uiState.fullName,
                onValueChange = onFullNameChange,
                label = { Text(text = "Ad Soyad") },
                singleLine = true,
                enabled = enabled,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = uiState.bio,
                onValueChange = onBioChange,
                label = { Text(text = "Kısa tanıtım (isteğe bağlı)") },
                minLines = 3,
                maxLines = 6,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = uiState.experienceYears,
                onValueChange = onExperienceYearsChange,
                label = { Text(text = "Deneyim yılı (isteğe bağlı)") },
                singleLine = true,
                enabled = enabled,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = uiState.specialtiesText,
                onValueChange = onSpecialtiesChange,
                label = { Text(text = "Uzmanlık alanları (isteğe bağlı)") },
                minLines = 1,
                maxLines = 3,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Birden fazla alanı virgülle ayırın (en fazla 10).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))
            if (uiState.isSaving) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(24.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
            Button(
                onClick = onSave,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = if (uiState.isSaving) "Kaydediliyor..." else "Kaydet")
            }
        }
    }
}

@Composable
private fun LinkedBusinessesSection(businesses: List<LinkedBusiness>) {
    Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(
            text = "Bağlı Olduğum İşletmeler",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (businesses.isEmpty()) {
            ProfileMessageText(
                text = "Henüz usta olarak bağlı olduğunuz bir işletme bulunmuyor."
            )
        } else {
            businesses.forEach { business ->
                LinkedBusinessCard(business = business)
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun LinkedBusinessCard(business: LinkedBusiness) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = business.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = linkedBusinessStatusLabel(business.status),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            val location = linkedBusinessLocation(business)
            if (location.isNotBlank()) {
                Text(
                    text = location,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
            Text(
                text = "Görev: ${linkedBusinessRoleLabel(business.role)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
