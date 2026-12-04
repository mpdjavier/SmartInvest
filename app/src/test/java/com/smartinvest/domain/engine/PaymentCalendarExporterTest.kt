package com.smartinvest.domain.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class PaymentCalendarExporterTest {

    private fun row(
        name: String,
        date: LocalDate,
        amountCents: Long = 45_000_00L,
        key: String = name,
    ) = PaymentAgendaRow(
        key = key,
        name = name,
        scheduledDate = date,
        previousPaymentDate = null,
        previousPaymentAmountCents = null,
        amountCents = amountCents,
        isPaid = false,
        paidDate = null,
        paidExpenseId = null,
        alertEnabled = true,
        alertDaysBefore = 3,
        notes = "",
        status = PaymentAgendaStatus.UPCOMING,
        daysUntilDue = 5,
    )

    @Test
    fun `wraps events in a dedicated calendar and category`() {
        val ics = PaymentCalendarExporter.buildIcs(
            rows = listOf(
                row(
                    name = "Supermercado; Coto, centro",
                    date = LocalDate.of(2026, 11, 30),
                ),
            ),
            now = Instant.parse("2026-11-29T12:00:00Z"),
        )

        assertTrue(ics.startsWith("BEGIN:VCALENDAR\r\n"))
        assertTrue(ics.endsWith("END:VCALENDAR\r\n"))
        assertTrue(ics.contains("X-WR-CALNAME:SmartInvest · Gastos"))
        assertTrue(ics.contains("CATEGORIES:Gastos Hogar"))
        assertTrue(ics.contains("BEGIN:VEVENT"))
        assertTrue(ics.contains("DTSTAMP:20261129T120000Z"))
        assertTrue(ics.contains("DTSTART;VALUE=DATE:20261130"))
        assertTrue(ics.contains("DTEND;VALUE=DATE:20261201"))
        assertTrue(ics.contains("SUMMARY:Supermercado\\; Coto\\, centro"))
        assertTrue(ics.contains("DESCRIPTION:Importe: \$ 45.000\\,00\\nEstado: Agendado"))
        assertTrue(ics.contains("BEGIN:VALARM"))
        assertTrue(ics.contains("TRIGGER:-P3D"))
        assertTrue(ics.contains("UID:smartinvest-supermercado-coto-centro-20261130@smartinvest.app"))
    }

    @Test
    fun `deduplicates repeated rows and keeps one event per key and date`() {
        val date = LocalDate.of(2026, 12, 10)
        val ics = PaymentCalendarExporter.buildIcs(
            rows = listOf(
                row(name = "Internet", date = date, key = "internet"),
                row(name = "Internet", date = date, key = "internet"),
            ),
            now = Instant.parse("2026-11-29T12:00:00Z"),
        )

        assertEquals(1, Regex("BEGIN:VEVENT").findAll(ics).count())
    }

    @Test
    fun `folds long lines without exceeding 75 utf8 octets`() {
        val longName = "Seguro del hogar ".repeat(12).trim()
        val ics = PaymentCalendarExporter.buildIcs(
            rows = listOf(row(name = longName, date = LocalDate.of(2026, 12, 1))),
            now = Instant.parse("2026-11-29T12:00:00Z"),
        )

        ics.split("\r\n").filter { it.isNotEmpty() }.forEach { line ->
            assertTrue(
                "line exceeds 75 octets: $line",
                line.toByteArray(Charsets.UTF_8).size <= 75,
            )
        }
    }

    @Test
    fun `omits the amount when the agenda row has no estimated value`() {
        val ics = PaymentCalendarExporter.buildIcs(
            rows = listOf(
                row(
                    name = "Cierre Visa",
                    date = LocalDate.of(2026, 12, 17),
                    amountCents = 0L,
                ),
            ),
            now = Instant.parse("2026-11-29T12:00:00Z"),
        )

        assertFalse(ics.contains("Importe: $ 0,00"))
        assertTrue(ics.contains("Estado: Agendado"))
    }
}
