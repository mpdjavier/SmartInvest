package com.smartinvest.domain.engine

import com.smartinvest.domain.model.ExpensePaymentMethod
import com.smartinvest.domain.model.ExpenseRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class ExpenseTrendTest {

    @Test
    fun `fills missing months with zeroes and compares with the previous month`() {
        val records = listOf(
            record(YearMonth.of(2026, 10), 100_000_00L),
            record(YearMonth.of(2026, 12), 150_000_00L),
        )

        val trend = ExpenseReportEngine.trend(records)

        assertEquals(3, trend.points.size)
        assertEquals(
            listOf(YearMonth.of(2026, 10), YearMonth.of(2026, 11), YearMonth.of(2026, 12)),
            trend.points.map { it.month },
        )
        assertEquals(listOf(100_000_00L, 0L, 150_000_00L), trend.points.map { it.totalCents })
        assertEquals(150_000_00L, trend.lastCents)
        assertEquals(0L, trend.previousCents)
        assertEquals(150_000_00L, trend.changeCents)
        assertNull(trend.changePercent)
        assertEquals(YearMonth.of(2026, 12), trend.peak?.month)
        assertEquals(YearMonth.of(2026, 10), trend.lowest?.month)
        assertTrue(trend.hasComparison)
    }

    @Test
    fun `computes percentage change for consecutive months`() {
        val trend = ExpenseReportEngine.trend(
            listOf(
                record(YearMonth.of(2026, 11), 100_000_00L),
                record(YearMonth.of(2026, 12), 150_000_00L),
            ),
        )

        assertEquals(50_000_00L, trend.changeCents)
        assertEquals(50.0, trend.changePercent!!, 0.0001)
        assertTrue(trend.isIncrease)
        assertEquals(125_000_00L, trend.averageCents)
    }

    private fun record(month: YearMonth, impactCents: Long) = ExpenseRecord(
        expenseId = month.monthValue.toLong(),
        description = "Gasto ${month.monthValue}",
        date = month.atDay(5),
        month = month,
        totalCents = impactCents,
        impactCents = impactCents,
        categoryId = 1L,
        paidByMemberId = 1L,
        paymentMethod = ExpensePaymentMethod.CASH,
    )
}
