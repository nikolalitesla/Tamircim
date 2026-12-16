package com.tamircim.app.data.business

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * İşletme güncelleme sorgusunun `RETURNING *` yerine açık kolon listesi
 * kullandığını doğrular. `authenticated` rolünün SELECT yetkisi olmayan
 * `application_id` kolonu istenirse PostgREST 42501 döndürür.
 */
class BusinessUpdateColumnsTest {

    @Test
    fun managedBusinessColumns_excludePrivateApplicationId() {
        assertFalse(MANAGED_BUSINESS_COLUMNS.contains("application_id"))
        assertFalse(MANAGED_BUSINESS_COLUMNS.contains("*"))
    }

    @Test
    fun managedBusinessColumns_includeAllSelectableBusinessFields() {
        val expected = setOf(
            "id",
            "name",
            "description",
            "phone",
            "email",
            "address",
            "city",
            "district",
            "latitude",
            "longitude",
            "status",
            "created_at",
            "updated_at"
        )
        assertTrue(MANAGED_BUSINESS_COLUMNS.containsAll(expected))
        assertTrue(MANAGED_BUSINESS_COLUMNS.size == expected.size)
    }
}
