package com.smartinvest.domain.engine

import com.smartinvest.domain.model.ExpensePaymentMethod
import com.smartinvest.domain.model.ExpenseRecord
import com.smartinvest.domain.model.HouseholdCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class ExpenseRecurringTest {

    private val categories = mapOf(
        10L to category(10, "Supermercado", "🛒"),
        20L to category(20, "Servicios", "🛠"),
        30L to category(30, "Transferencias", "↔"),
    )

    private val sep = YearMonth.of(2026, 9)
    private val oct = YearMonth.of(2026, 10)
    private val nov = YearMonth.of(2026, 11)

    @Test
    fun `detects monthly services and regular transfers`() {
        val records = listOf(
            record(1, "Pago de servicios - EDET SA", 20, sep, 90_000_00L),
            record(2, "Pago de servicios - EDET SA", 20, oct, 120_000_00L),
            record(3, "Pago de servicios - EDET SA", 20, nov, 90_000_00L),
            record(4, "Transferencia a Jose Daniel Acosta", 30, sep, 70_000_00L),
            record(5, "Transferencia enviada Jose Daniel Acosta", 30, oct, 70_000_00L),
            record(6, "Transferencia a Jose Daniel Acosta", 30, nov, 70_000_00L),
            record(7, "Transferencia a Jose Daniel Acosta", 30, sep, 70_000_00L),
            record(8, "Transferencia a Jose Daniel Acosta", 30, oct, 70_000_00L),
            record(9, "Transferencia a Jose Daniel Acosta", 30, nov, 70_000_00L),
        )

        val recurring = ExpenseReportEngine.recurring(records, categories)
        assertEquals(2, recurring.size)

        val edet = recurring.single { it.key == "edet sa" }
        assertEquals(3, edet.monthsSeen)
        assertEquals(3, edet.spanMonths)
        assertEquals(100_000_00L, edet.averageCents)
        assertEquals(100_000_00L, edet.monthlyEquivalentCents)
        assertEquals(1, edet.cadenceMonths)
        assertEquals("Mensual", edet.cadenceLabel)
        assertEquals(90_000_00L, edet.minMonthCents)
        assertEquals(120_000_00L, edet.maxMonthCents)
        assertTrue(edet.isVariable)
        assertEquals(5, edet.expectedDay)
        assertEquals(LocalDate.of(2026, 12, 5), edet.nextExpectedDate)
        assertEquals("🛠 Servicios", edet.categoryLabel)
        assertFalse(edet.isMarkedRecurring)

        val jose = recurring.single { it.key == "jose daniel acosta" }
        assertEquals(6, jose.occurrences)
        assertEquals(2.0, jose.occurrencesPerMonth, 0.0001)
        assertEquals(140_000_00L, jose.averageCents)
        assertEquals(140_000_00L, jose.monthlyEquivalentCents)
        assertEquals("2 por mes", jose.frequencyLabel)
        assertFalse(jose.isVariable)
    }

    @Test
    fun `keeps recurring detection when the period is a single month`() {
        val history = listOf(
            record(1, "Pago de servicios - EDET SA", 20, sep, 90_000_00L),
            record(2, "Pago de servicios - EDET SA", 20, oct, 120_000_00L),
            record(3, "Pago de servicios - EDET SA", 20, nov, 90_000_00L),
            record(4, "Supermercado Dia", 10, nov, 25_000_00L),
        )

        val report = ExpenseReportEngine.build(
            records = history.filter { it.month == nov },
            categories = categories,
            members = emptyMap(),
            history = history,
        )

        assertEquals(1, report.recurring.size)
        assertEquals(100_000_00L, report.recurringMonthlyCents)
        assertEquals("Pago de servicios - EDET SA", report.recurring.first().description)
    }

    @Test
    fun `ignores frequent merchants installments and generic descriptions`() {
        val records = listOf(
            // A kiosk visited several times per month.
            record(1, "Pago QR Casapan", 10, sep, 6_000_00L),
            record(2, "Pago QR Casapan", 10, oct, 6_000_00L),
            record(3, "Pago QR Casapan", 10, oct, 7_000_00L),
            record(4, "Pago QR Casapan", 10, nov, 5_000_00L),
            record(5, "Pago QR Casapan", 10, nov, 8_000_00L),
            // A 3-installment purchase is not a recurring bill.
            record(6, "Heladera", 10, sep, 50_000_00L, installmentNumber = 1),
            record(7, "Heladera", 10, oct, 50_000_00L, installmentNumber = 2),
            record(8, "Heladera", 10, nov, 50_000_00L, installmentNumber = 3),
            // Descriptions that do not identify a merchant.
            record(9, "Varios", 10, sep, 10_000_00L),
            record(10, "Varios", 10, oct, 10_000_00L),
            record(11, "Varios", 10, nov, 10_000_00L),
            // One-off.
            record(12, "Pago de servicios - Mudanza", 20, oct, 80_000_00L),
        )

        val recurring = ExpenseReportEngine.recurring(records, categories)

        assertTrue(recurring.isEmpty())
    }

    @Test
    fun `includes an expense the user flagged even with a single month`() {
        val records = listOf(
            record(1, "Seguro auto", 20, nov, 45_000_00L).copy(
                isRecurring = true,
                recurrenceMonths = 1,
            ),
        )

        val recurring = ExpenseReportEngine.recurring(records, categories)

        assertEquals(1, recurring.size)
        val insurance = recurring.single()
        assertEquals("seguro auto", insurance.key)
        assertEquals(1, insurance.monthsSeen)
        assertEquals(1, insurance.spanMonths)
        assertEquals(45_000_00L, insurance.averageCents)
        assertEquals(45_000_00L, insurance.monthlyEquivalentCents)
        assertTrue(insurance.isMarkedRecurring)
    }

    @Test
    fun `prorates bimonthly and quarterly cadences`() {
        val bimonthly = listOf(
            record(1, "Pago de servicios - ABL", 20, sep, 50_000_00L),
            record(2, "Pago de servicios - ABL", 20, nov, 50_000_00L),
        )

        val recurring = ExpenseReportEngine.recurring(bimonthly, categories).single()

        assertEquals(2, recurring.cadenceMonths)
        assertEquals("Bimestral", recurring.cadenceLabel)
        assertEquals(50_000_00L, recurring.averageCents)
        assertEquals(25_000_00L, recurring.monthlyEquivalentCents)
        assertEquals("2 de 3 meses", recurring.coverageLabel)
    }

    @Test
    fun `computes the median month so one spike does not skew the average`() {
        val records = listOf(
            record(1, "Gasto septiembre", 10, sep, 100_000_00L),
            record(2, "Gasto octubre", 10, oct, 300_000_00L),
            record(3, "Gasto noviembre", 10, nov, 200_000_00L),
        )

        val report = ExpenseReportEngine.build(
            records = records,
            categories = categories,
            members = emptyMap(),
        )

        assertEquals(200_000_00L, report.averagePerMonthCents)
        assertEquals(200_000_00L, report.medianMonthCents)
        assertEquals(3, report.monthsConsidered)
    }

    private fun record(
        id: Long,
        description: String,
        categoryId: Long,
        month: YearMonth,
        impactCents: Long,
        installmentNumber: Int? = null,
    ): ExpenseRecord = ExpenseRecord(
        expenseId = id,
        installmentId = installmentNumber?.let { id + 1000 },
        description = description,
        date = month.atDay(5),
        month = month,
        totalCents = impactCents,
        impactCents = impactCents,
        categoryId = categoryId,
        paidByMemberId = 1L,
        paymentMethod = ExpensePaymentMethod.CASH,
        installmentNumber = installmentNumber,
        installmentCount = installmentNumber?.let { 3 },
    )

    private fun category(id: Long, name: String, emoji: String) = HouseholdCategory(
        id = id,
        name = name,
        emoji = emoji,
        colorHex = "#38BDF8",
        isArchived = false,
    )
}
