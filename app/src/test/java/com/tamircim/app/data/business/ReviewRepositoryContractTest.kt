package com.tamircim.app.data.business

import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Değerlendirme repository'sinin güvenli kolon listelerini, tablo/görünüm
 * adlarını ve yazma gövdelerinin yalnızca izinli alanları içerdiğini doğrular.
 */
class ReviewRepositoryContractTest {

    @Test
    fun publicReviewColumns_excludePrivateAndModerationFields() {
        assertTrue(PUBLIC_REVIEW_COLUMNS.contains("author_display_name"))
        assertTrue(PUBLIC_REVIEW_COLUMNS.contains("rating"))
        assertTrue(PUBLIC_REVIEW_COLUMNS.contains("comment"))
        assertFalse(PUBLIC_REVIEW_COLUMNS.contains("author_id"))
        assertFalse(PUBLIC_REVIEW_COLUMNS.contains("is_hidden"))
        assertFalse(PUBLIC_REVIEW_COLUMNS.contains("hidden_reason"))
        assertFalse(PUBLIC_REVIEW_COLUMNS.contains("moderated_by"))
        assertFalse(PUBLIC_REVIEW_COLUMNS.contains("email"))
        assertFalse(PUBLIC_REVIEW_COLUMNS.contains("phone"))
    }

    @Test
    fun ownReviewColumns_includeHiddenStatusWithoutModerationDetails() {
        assertTrue(OWN_REVIEW_COLUMNS.contains("is_hidden"))
        assertFalse(OWN_REVIEW_COLUMNS.contains("hidden_reason"))
        assertFalse(OWN_REVIEW_COLUMNS.contains("moderated_by"))
    }

    @Test
    fun tableAndViewNames_matchMigration() {
        assertEquals("reviews", ReviewTables.REVIEWS)
        assertEquals("public_reviews", ReviewTables.PUBLIC_REVIEWS)
        assertEquals("business_ratings", ReviewTables.BUSINESS_RATINGS)
        assertEquals("mechanic_ratings", ReviewTables.MECHANIC_RATINGS)
    }

    @Test
    fun businessInsertRow_usesOnlyAllowedFields() {
        val row = buildReviewInsertRow(
            userId = "user-1",
            target = ReviewTarget.Business("biz-1"),
            rating = 5,
            comment = "  Harika servis  "
        )

        assertEquals("user-1", row["author_id"]?.jsonPrimitive?.content)
        assertEquals("biz-1", row["business_id"]?.jsonPrimitive?.content)
        assertEquals("5", row["rating"]?.jsonPrimitive?.content)
        assertEquals("Harika servis", row["comment"]?.jsonPrimitive?.content)
        assertFalse(row.containsKey("mechanic_id"))
        assertFalse(row.containsKey("is_hidden"))
        assertFalse(row.containsKey("author_display_name"))
        assertFalse(row.containsKey("moderated_by"))
        assertEquals(4, row.size)
    }

    @Test
    fun mechanicInsertRow_usesMechanicTarget() {
        val row = buildReviewInsertRow(
            userId = "user-2",
            target = ReviewTarget.Mechanic("mech-1"),
            rating = 4,
            comment = "İşini biliyor"
        )

        assertEquals("mech-1", row["mechanic_id"]?.jsonPrimitive?.content)
        assertFalse(row.containsKey("business_id"))
        assertEquals(4, row.size)
    }

    @Test
    fun updateRow_containsOnlyRatingAndComment() {
        val row = buildReviewUpdateRow(rating = 3, comment = "  Güncel yorum ")

        assertEquals("3", row["rating"]?.jsonPrimitive?.content)
        assertEquals("Güncel yorum", row["comment"]?.jsonPrimitive?.content)
        assertFalse(row.containsKey("author_id"))
        assertFalse(row.containsKey("business_id"))
        assertFalse(row.containsKey("mechanic_id"))
        assertFalse(row.containsKey("is_hidden"))
        assertEquals(2, row.size)
    }
}
