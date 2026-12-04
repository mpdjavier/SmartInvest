package com.smartinvest.domain.engine

import com.smartinvest.core.money.MoneyFormatter
import com.smartinvest.core.time.DateUtils
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Builds an iCalendar (RFC 5545) file for the household payment calendar.
 *
 * The file carries its own calendar name, description and category so Google
 * Calendar can import it into a dedicated "SmartInvest · Gastos" calendar. That
 * keeps household payments, card closings and due dates apart from the user's
 * personal events and lets Google Calendar toggle or colour them independently.
 */
object PaymentCalendarExporter {

    const val DEFAULT_CALENDAR_NAME = "SmartInvest · Gastos"
    const val DEFAULT_CATEGORY = "Gastos Hogar"
    const val CALENDAR_COLOR = "#00FF6A"

    private val dateFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val stampFormatter = DateTimeFormatter
        .ofPattern("yyyyMMdd'T'HHmmss'Z'")
        .withZone(ZoneOffset.UTC)

    fun buildIcs(
        rows: List<PaymentAgendaRow>,
        calendarName: String = DEFAULT_CALENDAR_NAME,
        category: String = DEFAULT_CATEGORY,
        timeZone: String = DateUtils.ARGENTINA.id,
        now: Instant = Instant.now(),
    ): String {
        val stamp = stampFormatter.format(now)
        val events = rows
            .distinctBy { it.key to it.scheduledDate }
            .sortedWith(compareBy({ it.scheduledDate }, { it.name.lowercase(Locale.ROOT) }))

        val lines = mutableListOf<String>()
        lines += "BEGIN:VCALENDAR"
        lines += "VERSION:2.0"
        lines += "PRODID:-//SmartInvest//Gastos Hogar//ES"
        lines += "CALSCALE:GREGORIAN"
        lines += "METHOD:PUBLISH"
        lines += "X-WR-CALNAME:${escapeText(calendarName)}"
        lines += "X-WR-CALDESC:${escapeText(
            "Pagos recurrentes, agenda y tarjetas del hogar exportados desde SmartInvest",
        )}"
        lines += "X-WR-TIMEZONE:$timeZone"
        lines += "X-APPLE-CALENDAR-COLOR:$CALENDAR_COLOR"

        events.forEach { row ->
            lines += "BEGIN:VEVENT"
            lines += "UID:${uid(row)}"
            lines += "DTSTAMP:$stamp"
            lines += "DTSTART;VALUE=DATE:${dateFormatter.format(row.scheduledDate)}"
            lines += "DTEND;VALUE=DATE:${dateFormatter.format(row.scheduledDate.plusDays(1))}"
            lines += "SUMMARY:${escapeText(row.name)}"
            lines += "DESCRIPTION:${escapeText(description(row))}"
            lines += "CATEGORIES:${escapeText(category)}"
            lines += "TRANSP:TRANSPARENT"
            lines += "STATUS:CONFIRMED"
            if (row.alertEnabled) {
                val days = row.alertDaysBefore.coerceIn(0, 30)
                lines += "BEGIN:VALARM"
                lines += "ACTION:DISPLAY"
                lines += "DESCRIPTION:${escapeText("Recordatorio: ${row.name}")}"
                lines += if (days == 0) "TRIGGER:PT0S" else "TRIGGER:-P${days}D"
                lines += "END:VALARM"
            }
            lines += "END:VEVENT"
        }

        lines += "END:VCALENDAR"

        return buildString {
            lines.forEach { line ->
                append(fold(line))
                append("\r\n")
            }
        }
    }

    private fun description(row: PaymentAgendaRow): String = buildString {
        if (row.amountCents > 0L) {
            append("Importe: ")
            append(MoneyFormatter.ars(row.amountCents))
            append('\n')
        }
        append("Estado: ")
        append(if (row.isPaid) "Pagado" else row.status.label)
        append('\n')
        if (row.notes.isNotBlank()) {
            append(row.notes.trim())
            append('\n')
        }
        append("Generado por SmartInvest")
    }

    private fun uid(row: PaymentAgendaRow): String {
        val slug = row.key
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(48)
            .ifBlank { "pago" }
        return "smartinvest-$slug-${dateFormatter.format(row.scheduledDate)}@smartinvest.app"
    }

    /** Escapes iCalendar TEXT values: backslash, semicolon, comma and line breaks. */
    private fun escapeText(value: String): String =
        value
            .replace("\\", "\\\\")
            .replace(";", "\\;")
            .replace(",", "\\,")
            .replace("\r\n", "\\n")
            .replace("\n", "\\n")
            .replace("\r", "\\n")

    /**
     * RFC 5545 asks for lines of at most 75 octets. Long values are folded with
     * CRLF + a single space, counting UTF-8 bytes so accented characters are not
     * split in the middle.
     */
    private fun fold(line: String): String {
        val limit = 73 // 75 octets minus room for the leading space on continuations
        val result = StringBuilder()
        var bytesInLine = 0
        for (char in line) {
            val charBytes = char.toString().toByteArray(Charsets.UTF_8).size
            if (bytesInLine > 0 && bytesInLine + charBytes > limit) {
                result.append("\r\n ")
                bytesInLine = 0
            }
            result.append(char)
            bytesInLine += charBytes
        }
        return result.toString()
    }
}
