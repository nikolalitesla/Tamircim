package com.tamircim.app.ui.mechanic

import com.tamircim.app.data.business.LinkedBusiness
import com.tamircim.app.ui.businessowner.mapPostgrestError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Usta profil formu doğrulama/sadeleştirme kurallarını doğrular. */
class MechanicProfileFormTest {

    @Test
    fun parseSpecialties_trimsDeduplicatesAndSupportsSeparators() {
        assertEquals(
            listOf("Motor", "Elektrik", "Fren"),
            parseSpecialties(" Motor, Elektrik; Fren\nMotor ")
        )
        assertTrue(parseSpecialties(" , ; ").isEmpty())
    }

    @Test
    fun validation_rejectsRequiredAndOutOfRangeFields() {
        assertEquals(
            "Ad soyad gerekli.",
            (validateMechanicProfileForm(" ", "", "", "") as MechanicProfileValidation.Invalid).message
        )
        assertEquals(
            "Deneyim yılı 0 ile 80 arasında bir tam sayı olmalıdır.",
            (validateMechanicProfileForm("Ali", "", "abc", "") as MechanicProfileValidation.Invalid).message
        )
        assertEquals(
            "Deneyim yılı 0 ile 80 arasında bir tam sayı olmalıdır.",
            (validateMechanicProfileForm("Ali", "", "81", "") as MechanicProfileValidation.Invalid).message
        )
        assertEquals(
            "Ad soyad en fazla 120 karakter olabilir.",
            (validateMechanicProfileForm("a".repeat(121), "", "", "") as MechanicProfileValidation.Invalid).message
        )
        assertEquals(
            "Kısa tanıtım en fazla 2000 karakter olabilir.",
            (validateMechanicProfileForm("Ali", "a".repeat(2001), "", "") as MechanicProfileValidation.Invalid).message
        )
        val tooMany = (1..11).joinToString(",") { "Uzmanlık$it" }
        assertEquals(
            "En fazla 10 uzmanlık alanı ekleyebilirsiniz.",
            (validateMechanicProfileForm("Ali", "", "", tooMany) as MechanicProfileValidation.Invalid).message
        )
    }

    @Test
    fun validation_normalizesValidInput() {
        val result = validateMechanicProfileForm(
            fullName = "  Ali Usta  ",
            bio = "  Kısa tanıtım  ",
            experienceYearsText = " 5 ",
            specialtiesText = "Motor, Elektrik, Motor"
        )
        assertTrue(result is MechanicProfileValidation.Valid)
        val update = (result as MechanicProfileValidation.Valid).update
        assertEquals("Ali Usta", update.fullName)
        assertEquals("Kısa tanıtım", update.bio)
        assertEquals(5, update.experienceYears)
        assertEquals(listOf("Motor", "Elektrik"), update.specialties)
    }

    @Test
    fun validation_allowsEmptyOptionalFields() {
        val result = validateMechanicProfileForm("Ali", "  ", "  ", "  ")
        assertTrue(result is MechanicProfileValidation.Valid)
        val update = (result as MechanicProfileValidation.Valid).update
        assertEquals(null, update.bio)
        assertEquals(null, update.experienceYears)
        assertTrue(update.specialties.isEmpty())
    }

    @Test
    fun labels_formatLocationRoleAndStatus() {
        val business = LinkedBusiness(
            id = "b1",
            name = "Test Oto",
            city = "Ankara",
            district = "Çankaya",
            status = "published",
            role = "mechanic"
        )
        assertEquals("Ankara / Çankaya", linkedBusinessLocation(business))
        assertEquals("Usta", linkedBusinessRoleLabel("mechanic"))
        assertEquals("Yayında", linkedBusinessStatusLabel("published"))
        assertEquals("Askıya Alındı", linkedBusinessStatusLabel("suspended"))
    }

    @Test
    fun serverErrors_keepCodeAndDetailInFallbackMessage() {
        val message = mapPostgrestError(
            code = "P0002",
            serverMessage = "İşletme üyesi bulunamadı.",
            fallback = "İşlem tamamlanamadı."
        )
        assertTrue(message.contains("İşlem tamamlanamadı."))
        assertTrue(message.contains("P0002"))
        assertTrue(message.contains("İşletme üyesi bulunamadı."))
    }
}
