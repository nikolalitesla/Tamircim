package com.tamircim.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamircim.app.R

/**
 * Profil sekmesindeki hesap girişi ekranı.
 *
 * E-posta ve şifre ile giriş, kayıt ve çıkış işlemlerini sunar.
 * Supabase yapılandırması eksikse form gösterilmez, bilgi mesajı gösterilir.
 */
@Composable
fun AuthScreen(
    modifier: Modifier = Modifier,
    onOpenBusinessApplication: () -> Unit = {},
    onOpenBusinessOwner: () -> Unit = {},
    onOpenTeamManagement: () -> Unit = {},
    onOpenAppointmentManagement: () -> Unit = {},
    onOpenMechanicInvitations: () -> Unit = {},
    onOpenMechanicProfile: () -> Unit = {},
    viewModel: AuthViewModel = viewModel(factory = AuthViewModel.Factory)
) {
    val uiState by viewModel.uiState.collectAsState()
    var email by rememberSaveable { mutableStateOf("") }
    // Şifre bilinçli olarak saved-instance-state'e yazılmaz; ekran yeniden
    // oluşturulursa alan temizlenir (AGENTS.md §11).
    var password by remember { mutableStateOf("") }

    // Onay sonrası rol değişikliğini yakalamak için ekrana girişte tazelenir.
    LaunchedEffect(uiState.isSignedIn) {
        if (uiState.isSignedIn) viewModel.refreshRoles()
    }

    AuthContent(
        uiState = uiState,
        email = email,
        password = password,
        onEmailChange = {
            email = it
            viewModel.clearMessages()
        },
        onPasswordChange = {
            password = it
            viewModel.clearMessages()
        },
        onSignIn = { viewModel.signIn(email, password) },
        onSignUp = { viewModel.signUp(email, password) },
        onSignOut = viewModel::signOut,
        onOpenBusinessApplication = onOpenBusinessApplication,
        onOpenBusinessOwner = onOpenBusinessOwner,
        onOpenTeamManagement = onOpenTeamManagement,
        onOpenAppointmentManagement = onOpenAppointmentManagement,
        onOpenMechanicInvitations = onOpenMechanicInvitations,
        onOpenMechanicProfile = onOpenMechanicProfile,
        modifier = modifier
    )
}

@Composable
private fun AuthContent(
    uiState: AuthUiState,
    email: String,
    password: String,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSignIn: () -> Unit,
    onSignUp: () -> Unit,
    onSignOut: () -> Unit,
    onOpenBusinessApplication: () -> Unit,
    onOpenBusinessOwner: () -> Unit,
    onOpenTeamManagement: () -> Unit,
    onOpenAppointmentManagement: () -> Unit,
    onOpenMechanicInvitations: () -> Unit,
    onOpenMechanicProfile: () -> Unit,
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
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_profile),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(56.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = if (uiState.isSignedIn) "Hesabım" else "Giriş Yap",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (uiState.isSignedIn) {
                    "Hesabınıza giriş yaptınız."
                } else {
                    "Randevu, favori ve değerlendirme işlemleri için e-posta ve şifrenizle giriş yapın."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))

            when {
                !uiState.isConfigured -> NotConfiguredContent()
                uiState.isSignedIn -> SignedInContent(
                    uiState = uiState,
                    onSignOut = onSignOut,
                    onOpenBusinessApplication = onOpenBusinessApplication,
                    onOpenBusinessOwner = onOpenBusinessOwner,
                    onOpenTeamManagement = onOpenTeamManagement,
                    onOpenAppointmentManagement = onOpenAppointmentManagement,
                    onOpenMechanicInvitations = onOpenMechanicInvitations,
                    onOpenMechanicProfile = onOpenMechanicProfile
                )
                else -> CredentialsForm(
                    email = email,
                    password = password,
                    isSubmitting = uiState.isSubmitting,
                    onEmailChange = onEmailChange,
                    onPasswordChange = onPasswordChange,
                    onSignIn = onSignIn,
                    onSignUp = onSignUp
                )
            }

            StatusMessages(
                errorMessage = uiState.errorMessage,
                infoMessage = uiState.infoMessage
            )
        }
    }
}

@Composable
private fun NotConfiguredContent() {
    Text(
        text = "Supabase bağlantı bilgileri tanımlı değil. Uygulama yöneticisi " +
            "local.properties dosyasına SUPABASE_URL ve SUPABASE_ANON_KEY eklemelidir.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        textAlign = TextAlign.Center
    )
}

@Composable
private fun SignedInContent(
    uiState: AuthUiState,
    onSignOut: () -> Unit,
    onOpenBusinessApplication: () -> Unit,
    onOpenBusinessOwner: () -> Unit,
    onOpenTeamManagement: () -> Unit,
    onOpenAppointmentManagement: () -> Unit,
    onOpenMechanicInvitations: () -> Unit,
    onOpenMechanicProfile: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = uiState.userEmail ?: "E-posta bilgisi yok",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(16.dp))
        if (uiState.isSubmitting) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
        } else {
            Button(
                onClick = onOpenBusinessApplication,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = "İşletme Başvurusu")
            }
            if (uiState.isBusinessOwner) {
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = onOpenBusinessOwner,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "İşletmemi Yönet")
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenAppointmentManagement,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Randevu Yönetimi")
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenTeamManagement,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Ekip Yönetimi")
                }
            }
            // Davetlerim her oturum açmış kullanıcıya görünür: davet edilen
            // kullanıcı henüz mechanic rolü almadan önce de davetini görebilmelidir.
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onOpenMechanicInvitations,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = "Davetlerim")
            }
            if (uiState.isMechanic) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenMechanicProfile,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Usta Profilim")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onSignOut,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = "Çıkış Yap")
            }
        }
    }
}

@Composable
private fun CredentialsForm(
    email: String,
    password: String,
    isSubmitting: Boolean,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSignIn: () -> Unit,
    onSignUp: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = email,
            onValueChange = onEmailChange,
            label = { Text(text = "E-posta") },
            singleLine = true,
            enabled = !isSubmitting,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = password,
            onValueChange = onPasswordChange,
            label = { Text(text = "Şifre") },
            singleLine = true,
            enabled = !isSubmitting,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(20.dp))
        if (isSubmitting) {
            CircularProgressIndicator(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(24.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
        }
        Button(
            onClick = onSignIn,
            enabled = !isSubmitting,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = "Giriş Yap")
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = onSignUp,
            enabled = !isSubmitting,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = "Kayıt Ol")
        }
    }
}

@Composable
private fun StatusMessages(
    errorMessage: String?,
    infoMessage: String?
) {
    if (errorMessage == null && infoMessage == null) return

    if (errorMessage != null) {
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center
        )
    }
    if (infoMessage != null) {
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = infoMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center
        )
    }
}
