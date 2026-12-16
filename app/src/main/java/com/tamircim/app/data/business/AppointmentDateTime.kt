package com.tamircim.app.data.business

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

/**
 * Randevu tarih/saat girişlerinin doğrulanması ve gösterimi.
 *
 * Kullanıcı tarih ve saati cihazın yerel saat diliminde girer. Sunucuya her
 * zaman UTC ISO-8601 (Instant) olarak gönderilir; sunucudan gelen zaman damgaları
 * da cihazın yerel saat dilimine çevrilerek gösterilir.
 */
object AppointmentDateTime {

    private val DATE_PATTERN = Regex("^\\d{2}\\.\\d{2}\\.\\d{4}$")
    private val TIME_PATTERN = Regex("^\\d{2}:\\d{2}$")

    private val API_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_INSTANT
    private val DATE_PARSER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("dd.MM.uuuu", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)
    private val TIME_PARSER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)
    private val DISPLAY_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("dd.MM.uuuu HH:mm", Locale.ROOT)

    /**
     * Kullanıcının girdiği `GG.AA.YYYY` ve `SS:DD` bilgisini doğrulayıp
     * gelecekteki bir anı [Instant] olarak döndürür.
     */
    fun parseRequestedAt(
        dateText: String,
        timeText: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
        now: Instant = Instant.now()
    ): Result<Instant> {
        val datePart = dateText.trim()
        val timePart = timeText.trim()

        if (datePart.isEmpty()) {
            return Result.failure(
                IllegalArgumentException("Randevu tarihi zorunludur.")
            )
        }
        if (!DATE_PATTERN.matches(datePart)) {
            return Result.failure(
                IllegalArgumentException(
                    "Tarih GG.AA.YYYY biçiminde olmalıdır (ör. 20.12.2026)."
                )
            )
        }
        val date = try {
            LocalDate.parse(datePart, DATE_PARSER)
        } catch (_: DateTimeParseException) {
            return Result.failure(
                IllegalArgumentException("Geçerli bir tarih girin (GG.AA.YYYY).")
            )
        }

        if (timePart.isEmpty()) {
            return Result.failure(
                IllegalArgumentException("Randevu saati zorunludur.")
            )
        }
        if (!TIME_PATTERN.matches(timePart)) {
            return Result.failure(
                IllegalArgumentException(
                    "Saat SS:DD biçiminde olmalıdır (ör. 14:30)."
                )
            )
        }
        val time = try {
            LocalTime.parse(timePart, TIME_PARSER)
        } catch (_: DateTimeParseException) {
            return Result.failure(
                IllegalArgumentException("Geçerli bir saat girin (SS:DD).")
            )
        }

        val requestedAt = ZonedDateTime.of(date, time, zoneId).toInstant()
        if (!requestedAt.isAfter(now)) {
            return Result.failure(
                IllegalArgumentException("Randevu tarihi ve saati gelecekte olmalıdır.")
            )
        }
        return Result.success(requestedAt)
    }

    /** Sunucuya gönderilecek UTC ISO-8601 zaman damgasını üretir. */
    fun toApiTimestamp(instant: Instant): String = API_FORMATTER.format(instant)

    /** Sunucudan gelen ISO-8601 zaman damgasını ayrıştırır; geçersizse `null`. */
    fun parseServerInstant(raw: String): Instant? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            OffsetDateTime.parse(trimmed, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                .toInstant()
        } catch (_: DateTimeParseException) {
            try {
                Instant.parse(trimmed)
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }

    /** Sunucu zaman damgasını cihazın yerel saat diliminde `GG.AA.YYYY SS:DD` gösterir. */
    fun formatForDisplay(
        raw: String,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val instant = parseServerInstant(raw) ?: return raw
        return DISPLAY_FORMATTER.withZone(zoneId).format(instant)
    }
}
