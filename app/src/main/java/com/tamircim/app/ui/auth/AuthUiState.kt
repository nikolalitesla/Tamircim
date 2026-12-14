package com.tamircim.app.ui.auth

/** Giriş/kayıt ekranının değişmez (immutable) durumu. */
data class AuthUiState(
    val isConfigured: Boolean = false,
    val isSignedIn: Boolean = false,
    val userEmail: String? = null,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null
)
