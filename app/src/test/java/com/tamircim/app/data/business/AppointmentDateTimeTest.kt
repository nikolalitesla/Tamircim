package com.tamircim.app.data.business

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** Randevu tarih/saat doğrulama ve biçimlendirme kuralları. */
class AppointmentDateTimeTest {

    private val zone: ZoneId = ZoneOffset.ofHours(3)
    private val now: Instant = Instant.parse("2026-12-15T09:00:00Z")

    @Test
    fun parseRequestedAt_validFutureInput_returnsInstant() {
        val result = AppointmentDateTime.parseRequestedAt(
            dateText = "20.12.2026",
            timeText = "14:30",
            zoneId = zone,
            now = now
        )

        assertTrue(result.isSuccess)
        assertEquals(Instant.parse("2026-12-20T11:30:00Z"), result.getOrThrow())
    }

    @Test
    fun parseRequestedAt_acceptsSurroundingWhitespace() {
        val result = AppointmentDateTime.parseRequestedAt(
            dateText = " 20.12.2026 ",
            timeText = " 14:30 ",
            zoneId = zone,
            now = now
        )

        assertEquals(Instant.parse("2026-12-20T11:30:00Z"), result.getOrThrow())
    }

    @Test
    fun parseRequestedAt_blankDate_isRejected() {
        val result = AppointmentDateTime.parseRequestedAt(
            dateText = "  ",
            timeText = "14:30",
            zoneId = zone,
            now = now
        )

        assertTrue(result.isFailure)
        assertEquals("Randevu tarihi zorunludur.", result.exceptionOrNull()?.message)
    }

    @Test
    fun parseRequestedAt_blankTime_isRejected() {
        val result = AppointmentDateTime.parseRequestedAt(
            dateText = "20.12.2026",
            timeText = "",
            zoneId = zone,
            now = now
        )

        assertTrue(result.isFailure)
        assertEquals("Randevu saati zorunludur.", result.exceptionOrNull()?.message)
    }

    @Test
    fun parseRequestedAt_invalidFormat_isRejected() {
        val badDate = AppointmentDateTime.parseRequestedAt(
            dateText = "2026-12-20",
            timeText = "14:30",
            zoneId = zone,
            now = now
        )
        assertTrue(badDate.isFailure)

        val badTime = AppointmentDateTime.parseRequestedAt(
            dateText = "20.12.2026",
            timeText = "9.30",
            zoneId = zone,
            now = now
        )
        assertTrue(badTime.isFailure)
    }

    @Test
    fun parseRequestedAt_impossibleCalendarDate_isRejected() {
        val result = AppointmentDateTime.parseRequestedAt(
            dateText = "31.02.2026",
            timeText = "14:30",
            zoneId = zone,
            now = now
        )

        assertTrue(result.isFailure)
        assertEquals(
            "Geçerli bir tarih girin (GG.AA.YYYY).",
            result.exceptionOrNull()?.message
        )
    }

    @Test
    fun parseRequestedAt_impossibleTime_isRejected() {
        val result = AppointmentDateTime.parseRequestedAt(
            dateText = "20.12.2026",
            timeText = "25:30",
            zoneId = zone,
            now = now
        )

        assertTrue(result.isFailure)
        assertEquals(
            "Geçerli bir saat girin (SS:DD).",
            result.exceptionOrNull()?.message
        )
    }

    @Test
    fun parseRequestedAt_pastOrNow_isRejected() {
        val past = AppointmentDateTime.parseRequestedAt(
            dateText = "14.12.2026",
            timeText = "14:30",
            zoneId = zone,
            now = now
        )
        assertTrue(past.isFailure)
        assertEquals(
            "Randevu tarihi ve saati gelecekte olmalıdır.",
            past.exceptionOrNull()?.message
        )

        val equalNow = AppointmentDateTime.parseRequestedAt(
            dateText = "15.12.2026",
            timeText = "12:00",
            zoneId = zone,
            now = now
        )
        assertTrue(equalNow.isFailure)
    }

    @Test
    fun toApiTimestamp_formatsUtcIsoInstant() {
        val instant = Instant.parse("2026-12-20T11:30:00Z")
        assertEquals("2026-12-20T11:30:00Z", AppointmentDateTime.toApiTimestamp(instant))
    }

    @Test
    fun formatForDisplay_convertsToLocalZone() {
        val raw = "2026-12-20T11:30:00+00:00"
        assertEquals(
            "20.12.2026 14:30",
            AppointmentDateTime.formatForDisplay(raw, zone)
        )
    }

    @Test
    fun parseServerInstant_handlesInvalidValues() {
        assertEquals(null, AppointmentDateTime.parseServerInstant(""))
        assertEquals(null, AppointmentDateTime.parseServerInstant("bozuk-tarih"))
        assertEquals(
            Instant.parse("2026-12-20T11:30:00Z"),
            AppointmentDateTime.parseServerInstant("2026-12-20T11:30:00Z")
        )
    }
}
