package com.tamircim.app.ui.businessowner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PostgREST hatalarının kullanıcıya anlamlı ve teşhis edilebilir biçimde
 * gösterildiğini doğrular.
 */
class BusinessErrorMessagesTest {

    private val fallback = "İşletme bilgileri yüklenemedi. Lütfen tekrar deneyin."

    @Test
    fun permissionDenied_errorKeepsServerDetailAndCode() {
        val message = mapPostgrestError(
            code = "42501",
            serverMessage = "permission denied for table businesses",
            fallback = fallback
        )

        assertTrue(message.contains(fallback))
        assertTrue(message.contains("42501"))
        assertTrue(message.contains("permission denied for table businesses"))
    }

    @Test
    fun rowLevelSecurity_errorExplainsRlsAndKeepsCode() {
        val message = mapPostgrestError(
            code = "42501",
            serverMessage = "new row violates row-level security policy for table \"businesses\"",
            fallback = fallback
        )

        assertTrue(message.contains(fallback))
        assertTrue(message.contains("RLS"))
        assertTrue(message.contains("42501"))
    }

    @Test
    fun rlsAndPermissionErrors_areDistinguished() {
        val rlsMessage = mapPostgrestError(
            code = "42501",
            serverMessage = "new row violates row-level security policy",
            fallback = fallback
        )
        val permissionMessage = mapPostgrestError(
            code = "42501",
            serverMessage = "permission denied for table businesses",
            fallback = fallback
        )

        assertTrue(rlsMessage != permissionMessage)
    }

    @Test
    fun undefinedColumnError_keepsColumnDetailAndCode() {
        val message = mapPostgrestError(
            code = "42703",
            serverMessage = "column businesses.category_ids does not exist",
            fallback = fallback
        )

        assertTrue(message.contains(fallback))
        assertTrue(message.contains("42703"))
        assertTrue(message.contains("column businesses.category_ids does not exist"))
    }

    @Test
    fun invalidInputError_hasMeaningfulMessageAndCode() {
        val message = mapPostgrestError(
            code = "22023",
            serverMessage = "Geçersiz kategori seçimi.",
            fallback = fallback
        )

        assertTrue(message.contains("geçersiz"))
        assertTrue(message.contains("22023"))
    }

    @Test
    fun checkConstraintError_hasMeaningfulMessageAndCode() {
        val message = mapPostgrestError(
            code = "23514",
            serverMessage = "new row for relation \"businesses\" violates check constraint",
            fallback = fallback
        )

        assertTrue(message.contains("veritabanı kurallarına uymuyor"))
        assertTrue(message.contains("23514"))
    }

    @Test
    fun unknownCode_appendsCodeAndDetailToFallback() {
        val message = mapPostgrestError(
            code = "PGRST202",
            serverMessage = "Could not find the function",
            fallback = "Kategoriler kaydedilemedi."
        )

        assertEquals(
            "Kategoriler kaydedilemedi. (kod: PGRST202): Could not find the function",
            message
        )
    }

    @Test
    fun missingCode_returnsFallbackUnchanged() {
        assertEquals(
            fallback,
            mapPostgrestError(
                code = null,
                serverMessage = null,
                fallback = fallback
            )
        )
    }
}
