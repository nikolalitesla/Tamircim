package com.tamircim.app.ui.businessdetail

import com.tamircim.app.data.business.BusinessDetail
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Detay ekranında iletişim bilgilerinin görünürlük kuralını doğrular. */
class BusinessDetailUiStateTest {

    @Test
    fun contactInfo_isHiddenForAnonymousUser() {
        val state = BusinessDetailUiState(
            isSignedIn = false,
            business = business(contactVisible = false)
        )

        assertFalse(state.showContactInfo)
    }

    @Test
    fun contactInfo_isVisibleForSignedInUser() {
        val state = BusinessDetailUiState(
            isSignedIn = true,
            business = business(contactVisible = true)
        )

        assertTrue(state.showContactInfo)
    }

    @Test
    fun contactInfo_isHiddenWhenBusinessHasNoVisibleContact() {
        val state = BusinessDetailUiState(
            isSignedIn = true,
            business = business(contactVisible = false)
        )

        assertFalse(state.showContactInfo)
    }

    private fun business(contactVisible: Boolean) = BusinessDetail(
        id = "business-id",
        name = "Test İşletme",
        description = null,
        phone = if (contactVisible) "02120000000" else null,
        email = if (contactVisible) "isletme@example.com" else null,
        address = "Test Mahallesi 1. Sokak No:1",
        city = "İstanbul",
        district = "Kadıköy",
        latitude = 41.0,
        longitude = 29.0,
        status = "published",
        createdAt = "2026-12-14T10:00:00Z",
        updatedAt = "2026-12-14T10:00:00Z",
        contactVisible = contactVisible
    )
}
