package com.tamircim.app.data.auth

import com.tamircim.app.data.remote.SupabaseClientProvider
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Oturum açmış kullanıcının uygulamada kullanılan özeti. */
data class AuthUser(
    val id: String,
    val email: String?
)

/** E-posta/şifre kaydının sonucu. */
sealed interface SignUpOutcome {

    /** E-posta doğrulaması kapalı; kullanıcı doğrudan oturum açtı. */
    data object SignedIn : SignUpOutcome

    /** Kayıt alındı; giriş için e-posta doğrulaması gerekiyor. */
    data object ConfirmationRequired : SignUpOutcome
}

class SupabaseNotConfiguredException : IllegalStateException(
    "Supabase yapılandırması eksik."
)

/**
 * Supabase Auth işlemleri.
 *
 * Kimlik bilgileri (e-posta, şifre) yalnızca SDK'ya iletilir; uygulamada
 * saklanmaz. Oturum yönetimi Supabase Auth SDK tarafından yapılır.
 */
class AuthRepository(
    private val auth: Auth? = SupabaseClientProvider.client?.auth
) {

    val isConfigured: Boolean
        get() = auth != null

    /** Oturum durumundaki değişiklikleri kullanıcı özeti olarak yayınlar. */
    fun observeUser(): Flow<AuthUser?> {
        val currentAuth = auth ?: return flowOf(null)
        return currentAuth.sessionStatus.map { status ->
            (status as? SessionStatus.Authenticated)?.session?.user?.toAuthUser()
        }
    }

    suspend fun signUp(email: String, password: String): Result<SignUpOutcome> = runAuth { auth ->
        val emailAddress = email.trim()
        val user = auth.signUpWith(Email) {
            this.email = emailAddress
            this.password = password
        }
        // signUpWith, oturum açılsa bile UserInfo döndürebildiği için asıl ölçüt
        // gerçek oturum durumudur. Oturum yoksa e-posta doğrulaması bekleniyor demektir.
        val signedIn = user == null || auth.currentSessionOrNull() != null
        if (signedIn) SignUpOutcome.SignedIn else SignUpOutcome.ConfirmationRequired
    }

    suspend fun signIn(email: String, password: String): Result<Unit> = runAuth { auth ->
        val emailAddress = email.trim()
        auth.signInWith(Email) {
            this.email = emailAddress
            this.password = password
        }
    }

    suspend fun signOut(): Result<Unit> = runAuth { auth ->
        auth.signOut()
    }

    private suspend fun <T> runAuth(block: suspend (Auth) -> T): Result<T> {
        val currentAuth = auth ?: return Result.failure(SupabaseNotConfiguredException())
        return try {
            Result.success(block(currentAuth))
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }
}

private fun UserInfo.toAuthUser(): AuthUser = AuthUser(
    id = id,
    email = email
)
