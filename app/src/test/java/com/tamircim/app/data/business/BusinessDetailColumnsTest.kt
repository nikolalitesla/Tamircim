package com.tamircim.app.data.business

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Detay sorgusunda istenen kolonların güvenlik ve şema kuralını doğrular:
 * - Anonim sorgu `public_businesses` görünümünden iletişim bilgisi istemez.
 * - Görünüm kategori kolonlarını içerir.
 * - Oturum açmış kullanıcının `businesses` tablosundan yaptığı ek sorgu
 *   yalnızca o tabloda bulunan iletişim kolonlarını ister; görünüme özel
 *   `category_ids` / `category_names` kolonlarını istemez.
 */
class BusinessDetailColumnsTest {

    @Test
    fun anonymousDetailColumns_doNotRequestContactInfo() {
        assertFalse(PUBLIC_DETAIL_COLUMNS.contains("phone"))
        assertFalse(PUBLIC_DETAIL_COLUMNS.contains("email"))
        assertFalse(PUBLIC_DETAIL_COLUMNS.contains("application_id"))
    }

    @Test
    fun publicDetailColumns_includeCategoryColumnsFromView() {
        assertTrue(PUBLIC_DETAIL_COLUMNS.contains("category_ids"))
        assertTrue(PUBLIC_DETAIL_COLUMNS.contains("category_names"))
    }

    @Test
    fun authenticatedDetailColumns_includeContactInfo() {
        assertTrue(AUTHENTICATED_DETAIL_COLUMNS.contains("phone"))
        assertTrue(AUTHENTICATED_DETAIL_COLUMNS.contains("email"))
    }

    @Test
    fun authenticatedDetailColumns_doNotRequestViewOnlyOrPrivateColumns() {
        assertFalse(AUTHENTICATED_DETAIL_COLUMNS.contains("category_ids"))
        assertFalse(AUTHENTICATED_DETAIL_COLUMNS.contains("category_names"))
        assertFalse(AUTHENTICATED_DETAIL_COLUMNS.contains("application_id"))
        assertFalse(AUTHENTICATED_DETAIL_COLUMNS.contains("*"))
    }
}
