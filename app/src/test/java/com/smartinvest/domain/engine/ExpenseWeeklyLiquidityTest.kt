package com.smartinvest.domain.engine

import com.smartinvest.domain.model.ExpensePaymentMethod
import com.smartinvest.domain.model.ExpenseRecord
import com.smartinvest.domain.model.WeeklyLiquidity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class ExpenseWeeklyLiquidityTest {

    @Test
    fun `splits monthly amounts into 52 over 12 weeks`() {
        val weekly = ExpenseReportEngine.weeklyLiquidity(
            averagePerMonthCents = 4_333_333,
            medianMonthCents = 3_900_000,
            recurringMonthlyCents = 2_166_666,
            peakMonthCents = 5_200_000,
        )

        assertEquals(1_000_000L, weekly.averageCents)
        assertEquals(900_000L, weekly.medianCents)
        assertEquals(500_000L, weekly.fixedCents)
        assertEquals(500_000L, weekly.variableCents)
        assertEquals(1_200_000L, weekly.peakCents)
        assertEquals(100_000L, weekly.bufferCents)
        assertEquals(1_100_000L, weekly.recommendedCents)
        assertEquals(10.0, weekly.bufferPercent, 0.0001)
        assertTrue(weekly.hasData)
    }

    @Test
    fun `recommended amount adds ten percent and rounds up without distorting small budgets`() {
        val weekly = ExpenseReportEngine.weeklyLiquidity(
            averagePerMonthCents = 1_200_000, // $ 2.769 por semana
            medianMonthCents = 0,
            recurringMonthlyCents = 0,
            peakMonthCents = 0,
        )

        assertEquals(276_923L, weekly.averageCents)
        assertEquals(27_692L, weekly.bufferCents)
        // 304.615 cents redondeado hacia arriba a múltiplos de $ 100.
        assertEquals(310_000L, weekly.recommendedCents)
        assertEquals(276_923L, weekly.variableCents)
    }

    @Test
    fun `variable part never goes negative when recurring exceeds the average`() {
        val weekly = ExpenseReportEngine.weeklyLiquidity(
            averagePerMonthCents = 4_333_333,
            medianMonthCents = 4_333_333,
            recurringMonthlyCents = 13_000_000,
            peakMonthCents = 4_333_333,
        )

        assertEquals(3_000_000L, weekly.fixedCents)
        assertEquals(0L, weekly.variableCents)
    }

    @Test
    fun `empty figures produce no weekly liquidity`() {
        val weekly = ExpenseReportEngine.weeklyLiquidity(
            averagePerMonthCents = 0,
            medianMonthCents = 0,
            recurringMonthlyCents = 0,
            peakMonthCents = 0,
        )

        assertEquals(WeeklyLiquidity(), weekly)
        assertFalse(weekly.hasData)
    }

    @Test
    fun `report exposes the weekly split of the built figures`() {
        val month = YearMonth.of(2026, 11)
        val records = listOf(
            record(1, "Gasto del mes", month, 4_333_333),
        )

        val report = ExpenseReportEngine.build(
            records = records,
            categories = emptyMap(),
            members = emptyMap(),
        )

        assertEquals(1_000_000L, report.weekly.averageCents)
        assertEquals(1_000_000L, report.weekly.medianCents)
        assertEquals(1_000_000L, report.weekly.peakCents)
        assertEquals(0L, report.weekly.fixedCents)
        assertEquals(1_000_000L, report.weekly.variableCents)
        assertEquals(1_100_000L, report.weekly.recommendedCents)
    }

    @Test
    fun `honours the selected buffer`() {
        val noBuffer = ExpenseReportEngine.weeklyLiquidity(
            averagePerMonthCents = 4_333_333,
            medianMonthCents = 4_333_333,
            recurringMonthlyCents = 0,
            peakMonthCents = 4_333_333,
            bufferPercent = 0.0,
        )

        assertEquals(1_000_000L, noBuffer.recommendedCents)
        assertEquals(0L, noBuffer.bufferCents)
        assertEquals(0.0, noBuffer.bufferPercent, 0.0001)

        val twenty = ExpenseReportEngine.weeklyLiquidity(
            averagePerMonthCents = 4_333_333,
            medianMonthCents = 4_333_333,
            recurringMonthlyCents = 0,
            peakMonthCents = 4_333_333,
            bufferPercent = 20.0,
        )

        assertEquals(200_000L, twenty.bufferCents)
        assertEquals(1_200_000L, twenty.recommendedCents)
        assertEquals(20.0, twenty.bufferPercent, 0.0001)
    }

    @Test
    fun `compares available cash with the weekly need`() {
        val covered = ExpenseReportEngine.weeklyCoverage(
            availableCents = 3_400_000,
            weeklyCents = 1_000_000,
        )
        assertEquals(3.4, covered.weeksCovered, 0.0001)
        assertEquals(0L, covered.shortfallCents)
        assertTrue(covered.isCovered)
        assertFalse(covered.coversMonth)

        val month = ExpenseReportEngine.weeklyCoverage(
            availableCents = 4_400_000,
            weeklyCents = 1_000_000,
        )
        assertTrue(month.coversMonth)

        val short = ExpenseReportEngine.weeklyCoverage(
            availableCents = 600_000,
            weeklyCents = 1_000_000,
        )
        assertEquals(0.6, short.weeksCovered, 0.0001)
        assertEquals(400_000L, short.shortfallCents)
        assertFalse(short.isCovered)

        val noNeed = ExpenseReportEngine.weeklyCoverage(
            availableCents = 100_000,
            weeklyCents = 0,
        )
        assertEquals(0.0, noNeed.weeksCovered, 0.0001)
        assertFalse(noNeed.hasWeeklyNeed)
    }

    @Test
    fun `report uses the selected buffer`() {
        val month = YearMonth.of(2026, 11)
        val report = ExpenseReportEngine.build(
            records = listOf(record(1, "Gasto del mes", month, 4_333_333)),
            categories = emptyMap(),
            members = emptyMap(),
            weeklyBufferPercent = 20.0,
        )

        assertEquals(20.0, report.weekly.bufferPercent, 0.0001)
        assertEquals(200_000L, report.weekly.bufferCents)
        assertEquals(1_200_000L, report.weekly.recommendedCents)
    }

    private fun record(
        id: Long,
        description: String,
        month: YearMonth,
        impactCents: Long,
    ): ExpenseRecord = ExpenseRecord(
        expenseId = id,
        description = description,
        date = LocalDate.of(month.year, month.monthValue, 5),
        month = month,
        totalCents = impactCents,
        impactCents = impactCents,
        categoryId = 10L,
        paidByMemberId = 1L,
        paymentMethod = ExpensePaymentMethod.CASH,
    )
}
