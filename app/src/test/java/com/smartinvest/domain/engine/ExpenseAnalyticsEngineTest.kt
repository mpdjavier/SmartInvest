package com.smartinvest.domain.engine

import com.smartinvest.domain.model.AppSettings
import com.smartinvest.domain.model.BankMovement
import com.smartinvest.domain.model.BankSource
import com.smartinvest.domain.model.BankStatement
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.ExpenseCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class ExpenseAnalyticsEngineTest {

    private fun movement(
        date: LocalDate,
        amountCents: Long,
        category: ExpenseCategory,
        description: String = "Movimiento",
        source: BankSource = BankSource.GALICIA,
        detail: String = "",
    ) = BankMovement(
        fingerprint = "$date-$amountCents-$category-$description",
        source = source,
        accountLabel = "Cuenta",
        date = date,
        description = description,
        detail = detail,
        amountCents = amountCents,
        currency = CurrencyCode.ARS,
        category = category,
        fileName = "resumen.pdf",
        createdAt = 0L,
    )

    private fun statement(
        source: BankSource,
        start: LocalDate,
        end: LocalDate,
    ) = BankStatement(
        fingerprint = "$source-$start-$end",
        source = source,
        accountLabel = "Cuenta",
        periodStart = start,
        periodEnd = end,
        fileName = "resumen.pdf",
        movementCount = 0,
        importedAt = 0L,
    )

    @Test
    fun `computes fixed averages cushion category stats and calendar projection`() {
        val movements = listOf(
            movement(LocalDate.of(2026, 12, 1), -10_000_000L, ExpenseCategory.SERVICES, "PAGO DE SERVICIOS"),
            movement(LocalDate.of(2026, 12, 4), -20_000_000L, ExpenseCategory.CARDS, "PAGO TARJETA VISA"),
            movement(LocalDate.of(2026, 12, 10), -5_000_000L, ExpenseCategory.INVESTMENTS, "TRANSFERENCIA A BROKER"),
            movement(LocalDate.of(2026, 12, 12), -3_000_000L, ExpenseCategory.OWN_TRANSFERS, "TRANSF. CTAS PROPIAS"),
            movement(LocalDate.of(2026, 12, 15), 50_000_000L, ExpenseCategory.INCOME, "Rendimientos"),
            movement(LocalDate.of(2026, 12, 20), 1_000_000L, ExpenseCategory.REFUNDS, "REINTEGRO"),
        )
        val statements = listOf(
            statement(BankSource.GALICIA, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 30)),
        )
        val settings = AppSettings(
            useExpenseCushion = true,
            expenseCushionMonths = 2,
            expenseCushionCategories = "SERVICES,CARDS,INSURANCE,TAXES",
        )

        val result = ExpenseAnalyticsEngine.analyze(
            movements = movements,
            statements = statements,
            settings = settings,
            calendarMonth = YearMonth.of(2027, 1),
            today = LocalDate.of(2026, 12, 30),
        )

        assertEquals(6, result.totalMovements)
        assertEquals(1, result.statementCount)
        assertEquals(30, result.coverageDays)
        assertEquals(LocalDate.of(2026, 12, 1), result.coverageStart)
        assertEquals(LocalDate.of(2026, 12, 30), result.coverageEnd)
        assertEquals(30_000_000L, result.fixedTotalCents)
        assertEquals(30_437_500L, result.monthlyFixedAverageCents)
        assertEquals(2, result.cushionMonths)
        assertEquals(60_875_000L, result.recommendedCushionCents)
        assertTrue(result.hasExpenseData)
        assertTrue(result.hasFixedData)

        // Investments, own transfers, income and refunds are excluded from expense stats.
        assertEquals(2, result.categoryStats.size)
        val cards = result.categoryStats[0]
        assertEquals(ExpenseCategory.CARDS, cards.category)
        assertEquals(20_000_000L, cards.totalCents)
        assertEquals(20_291_667L, cards.monthlyAverageCents)
        assertEquals(1, cards.count)
        assertTrue(cards.sharePercent > 66.0 && cards.sharePercent < 67.0)
        assertTrue(cards.isFixed)

        val services = result.categoryStats[1]
        assertEquals(ExpenseCategory.SERVICES, services.category)
        assertEquals(10_145_833L, services.monthlyAverageCents)

        assertEquals(1, result.monthlyStats.size)
        val december = result.monthlyStats[0]
        assertEquals(YearMonth.of(2026, 12), december.month)
        assertEquals(30_000_000L, december.fixedTotalCents)
        assertEquals(30_000_000L, december.totalOutflowCents)
        assertEquals(2, december.movementCount)

        val calendar = result.calendar
        assertEquals(YearMonth.of(2027, 1), calendar.month)
        assertEquals(YearMonth.of(2026, 12), calendar.basisMonth)
        assertEquals(30_000_000L, calendar.totalCents)
        assertEquals(31, calendar.days.size)
        assertTrue(calendar.hasProjection)
        assertEquals(10_000_000L, calendar.days[0].amountCents)
        assertEquals("PAGO DE SERVICIOS", calendar.days[0].items.single().description)
        assertEquals(0L, calendar.days[1].amountCents)
        assertEquals(20_000_000L, calendar.days[3].amountCents)
        assertEquals("PAGO TARJETA VISA", calendar.days[3].items.single().description)
        assertTrue(calendar.days.drop(4).all { it.amountCents == 0L })
    }

    @Test
    fun `merges overlapping statement periods for coverage days`() {
        val statements = listOf(
            statement(BankSource.GALICIA, LocalDate.of(2026, 11, 27), LocalDate.of(2026, 12, 24)),
            statement(BankSource.MERCADO_PAGO, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)),
        )
        val result = ExpenseAnalyticsEngine.analyze(
            movements = emptyList(),
            statements = statements,
            settings = AppSettings(),
            calendarMonth = YearMonth.of(2027, 1),
            today = LocalDate.of(2026, 12, 31),
        )
        assertEquals(35, result.coverageDays)
        assertEquals(LocalDate.of(2026, 11, 27), result.coverageStart)
        assertEquals(LocalDate.of(2026, 12, 31), result.coverageEnd)
        assertFalse(result.hasExpenseData)
        assertEquals(0L, result.monthlyFixedAverageCents)
    }

    @Test
    fun `respects selected fixed expense categories`() {
        val movements = listOf(
            movement(LocalDate.of(2026, 12, 2), -10_000_000L, ExpenseCategory.SERVICES),
            movement(LocalDate.of(2026, 12, 5), -6_000_000L, ExpenseCategory.FOOD),
            movement(LocalDate.of(2026, 12, 6), -4_000_000L, ExpenseCategory.TRANSFERS),
        )
        val settings = AppSettings(
            expenseCushionMonths = 1,
            expenseCushionCategories = "SERVICES,FOOD",
        )
        val result = ExpenseAnalyticsEngine.analyze(
            movements = movements,
            statements = listOf(
                statement(BankSource.UALA, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 30)),
            ),
            settings = settings,
            calendarMonth = YearMonth.of(2027, 1),
            today = LocalDate.of(2026, 12, 30),
        )
        assertEquals(16_000_000L, result.fixedTotalCents)
        assertEquals(16_233_333L, result.monthlyFixedAverageCents)
        assertEquals(16_233_333L, result.recommendedCushionCents)
        assertEquals(20_000_000L, result.categoryStats.sumOf { it.totalCents })
        assertTrue(result.categoryStats.first { it.category == ExpenseCategory.FOOD }.isFixed)
        assertFalse(result.categoryStats.first { it.category == ExpenseCategory.TRANSFERS }.isFixed)
        assertEquals(16_000_000L, result.calendar.totalCents)
    }

    @Test
    fun `calendar clamps day 31 to end of shorter month and uses latest prior month`() {
        val movements = listOf(
            movement(LocalDate.of(2026, 12, 15), -2_000_000L, ExpenseCategory.SERVICES),
            movement(LocalDate.of(2027, 1, 31), -5_000_000L, ExpenseCategory.CARDS),
        )
        val calendar = ExpenseAnalyticsEngine.buildCalendar(
            movements = movements,
            fixedCategories = setOf(ExpenseCategory.SERVICES, ExpenseCategory.CARDS),
            targetMonth = YearMonth.of(2027, 2),
            today = LocalDate.of(2027, 2, 1),
        )
        assertEquals(YearMonth.of(2027, 1), calendar.basisMonth)
        assertEquals(5_000_000L, calendar.totalCents)
        assertEquals(28, calendar.days.size)
        assertEquals(5_000_000L, calendar.days[27].amountCents)
        assertEquals("Movimiento", calendar.days[27].items.single().description)
    }

    @Test
    fun `calendar without prior fixed expenses has no projection`() {
        val calendar = ExpenseAnalyticsEngine.buildCalendar(
            movements = listOf(
                movement(LocalDate.of(2026, 12, 3), -2_000_000L, ExpenseCategory.INVESTMENTS),
            ),
            fixedCategories = ExpenseCategory.defaultFixed.toSet(),
            targetMonth = YearMonth.of(2027, 1),
            today = LocalDate.of(2027, 1, 1),
        )
        assertNull(calendar.basisMonth)
        assertFalse(calendar.hasProjection)
        assertEquals(0L, calendar.totalCents)
        assertEquals(31, calendar.days.size)
    }
}
