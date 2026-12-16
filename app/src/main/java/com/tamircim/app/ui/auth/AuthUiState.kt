package com.tamircim.app.ui.auth

import com.tamircim.app.data.business.UserRoles

/** Giriş/kayıt ekranının değişmez (immutable) durumu. */
data class AuthUiState(
    val isConfigured: Boolean = false,
    val isSignedIn: Boolean = false,
    val userEmail: String? = null,
    val roles: Set<String> = emptySet(),
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {

    /** Kullanıcı işletme sahibi mi? (Onaylanmış başvuru sonrası atanır.) */
    val isBusinessOwner: Boolean
        get() = UserRoles.BUSINESS_OWNER in roles

    /** Kullanıcı bir usta davetini kabul ederek mechanic rolü almış mı? */
    val isMechanic: Boolean
        get() = UserRoles.MECHANIC in roles
}
