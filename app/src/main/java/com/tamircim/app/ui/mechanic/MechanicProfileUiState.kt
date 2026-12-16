package com.tamircim.app.ui.mechanic

import com.tamircim.app.data.business.BusinessStatus
import com.tamircim.app.data.business.LinkedBusiness
import com.tamircim.app.data.business.MechanicProfileUpdate
import com.tamircim.app.ui.team.teamRoleLabel

/** Usta profil ekranının değişmez durumu. */
data class MechanicProfileUiState(
    val isConfigured: Boolean = false,
    val isSignedIn: Boolean = false,
    val userId: String? = null,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val fullName: String = "",
    val bio: String = "",
    val experienceYears: String = "",
    val specialtiesText: String = "",
    val linkedBusinesses: List<LinkedBusiness> = emptyList(),
    val errorMessage: String? = null,
    val infoMessage: String? = null
)

internal sealed interface MechanicProfileValidation {
    data class Valid(val update: MechanicProfileUpdate) : MechanicProfileValidation
    data class Invalid(val message: String) : MechanicProfileValidation
}

internal fun parseSpecialties(text: String): List<String> =
    text.split(',', ';', '\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

internal fun validateMechanicProfileForm(
    fullName: String,
    bio: String,
    experienceYearsText: String,
    specialtiesText: String
): MechanicProfileValidation {
    val normalizedFullName = fullName.trim()
    val normalizedBio = bio.trim()
    val normalizedExperience = experienceYearsText.trim()
    val specialties = parseSpecialties(specialtiesText)

    val error = when {
        normalizedFullName.isEmpty() ->
            "Ad soyad gerekli."
        normalizedFullName.length > 120 ->
            "Ad soyad en fazla 120 karakter olabilir."
        normalizedBio.length > 2000 ->
            "Kısa tanıtım en fazla 2000 karakter olabilir."
        normalizedExperience.isNotEmpty() &&
            (normalizedExperience.toIntOrNull() == null ||
                normalizedExperience.toInt() !in 0..80) ->
            "Deneyim yılı 0 ile 80 arasında bir tam sayı olmalıdır."
        specialties.size > 10 ->
            "En fazla 10 uzmanlık alanı ekleyebilirsiniz."
        specialties.any { it.length > 50 } ->
            "Her uzmanlık alanı en fazla 50 karakter olabilir."
        else -> null
    }

    if (error != null) return MechanicProfileValidation.Invalid(error)

    return MechanicProfileValidation.Valid(
        MechanicProfileUpdate(
            fullName = normalizedFullName,
            bio = normalizedBio.takeIf { it.isNotEmpty() },
            experienceYears = normalizedExperience.toIntOrNull(),
            specialties = specialties
        )
    )
}

internal fun linkedBusinessLocation(business: LinkedBusiness): String =
    listOfNotNull(
        business.city.trim().takeIf { it.isNotEmpty() },
        business.district?.trim()?.takeIf { it.isNotEmpty() }
    ).joinToString(" / ")

internal fun linkedBusinessRoleLabel(role: String): String = teamRoleLabel(role)

internal fun linkedBusinessStatusLabel(status: String): String = when (status) {
    BusinessStatus.PUBLISHED -> "Yayında"
    BusinessStatus.SUSPENDED -> "Askıya Alındı"
    else -> status.ifBlank { "Bilinmiyor" }
}
