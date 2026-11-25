package com.smartinvest.domain.engine

import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.HoldingMovement
import com.smartinvest.domain.model.HoldingMovementType
import com.smartinvest.domain.model.InstrumentQuote
import com.smartinvest.domain.model.MarketSource
import com.smartinvest.domain.model.OfficialDollarPoint
import com.smartinvest.domain.model.QuoteUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DollarOpportunityCostEngineTest {

    private val series = listOf(
        OfficialDollarPoint(LocalDate.of(2026, 1, 2), 1_000.0),
        OfficialDollarPoint(LocalDate.of(2026, 1, 5), 1_050.0),
        OfficialDollarPoint(LocalDate.of(2026, 1, 12), 1_200.0),
        OfficialDollarPoint(LocalDate.of(2026, 1, 20), 1_500.0),
    )

    private fun income(id: Long, date: LocalDate, cents: Long) = HoldingMovement(
        id = id,
        holdingId = 1L,
        type = HoldingMovementType.INGRESO,
        amountCents = cents,
        currency = CurrencyCode.ARS,
        date = date,
        note = "",
        createdAt = 0L,
    )

    private fun withdrawal(id: Long, date: LocalDate, cents: Long) = HoldingMovement(
        id = id,
        holdingId = 1L,
        type = HoldingMovementType.EGRESO,
        amountCents = cents,
        currency = CurrencyCode.ARS,
        date = date,
        note = "",
        createdAt = 0L,
    )

    @Test
    fun `income converted at official rate ties when the asset matches the dollar`() {
        // $ 10.000 at 1.000 = US$ 10; today at 1.200 = $ 12.000.
        val comparison = DollarOpportunityCostEngine.compare(
            movements = listOf(income(1L, LocalDate.of(2026, 1, 2), 1_000_000L)),
            currentValueCents = 1_200_000L,
            currency = CurrencyCode.ARS,
            series = series,
            currentFx = 1_200.0,
        )!!

        assertEquals(1_000L, comparison.netUsdCents)
        assertEquals(1_200_000L, comparison.dollarValueTodayCents)
        assertEquals(0L, comparison.differenceCents)
        assertEquals(0.0, comparison.differencePercent, 0.0001)
        assertEquals(20.0, comparison.fxGrowthPercent, 0.0001)
        assertTrue(comparison.beatsDollar)
    }

    @Test
    fun `asset above the dollar alternative reports positive peso and percentage difference`() {
        val comparison = DollarOpportunityCostEngine.compare(
            movements = listOf(income(1L, LocalDate.of(2026, 1, 2), 1_000_000L)),
            currentValueCents = 1_500_000L,
            currency = CurrencyCode.ARS,
            series = series,
            currentFx = 1_200.0,
        )!!

        assertEquals(300_000L, comparison.differenceCents)
        assertEquals(25.0, comparison.differencePercent, 0.0001)
        assertTrue(comparison.beatsDollar)
    }

    @Test
    fun `withdrawals sell dollars at their own date rate`() {
        // +US$ 10 at 1.000 and -US$ 5 at 1.200 = US$ 5 net; today at 1.500 = $ 7.500.
        val comparison = DollarOpportunityCostEngine.compare(
            movements = listOf(
                income(1L, LocalDate.of(2026, 1, 2), 1_000_000L),
                withdrawal(2L, LocalDate.of(2026, 1, 12), 600_000L),
            ),
            currentValueCents = 900_000L,
            currency = CurrencyCode.ARS,
            series = series,
            currentFx = 1_500.0,
        )!!

        assertEquals(500L, comparison.netUsdCents)
        assertEquals(750_000L, comparison.dollarValueTodayCents)
        assertEquals(150_000L, comparison.differenceCents)
        assertEquals(20.0, comparison.differencePercent, 0.0001)
        assertEquals(-500L, comparison.movements.last().usdCents)
    }

    @Test
    fun `movement on a non business day uses the previous official close`() {
        val comparison = DollarOpportunityCostEngine.compare(
            movements = listOf(income(1L, LocalDate.of(2026, 1, 3), 1_000_000L)),
            currentValueCents = 1_200_000L,
            currency = CurrencyCode.ARS,
            series = series,
            currentFx = 1_200.0,
        )!!

        assertEquals(1_000.0, comparison.movements.single().fxAtDate, 0.0001)
        assertEquals(1_000L, comparison.netUsdCents)
    }

    @Test
    fun `usd holdings and empty movement lists are not compared against the official dollar`() {
        assertNull(
            DollarOpportunityCostEngine.compare(
                movements = listOf(income(1L, LocalDate.of(2026, 1, 2), 1_000_000L)),
                currentValueCents = 1_000_000L,
                currency = CurrencyCode.USD,
                series = series,
                currentFx = 1_200.0,
            ),
        )
        assertNull(
            DollarOpportunityCostEngine.compare(
                movements = emptyList(),
                currentValueCents = 1_000_000L,
                currency = CurrencyCode.ARS,
                series = series,
                currentFx = 1_200.0,
            ),
        )
    }

    @Test
    fun `holding below the dollar alternative is flagged as not beating the dollar`() {
        val comparison = DollarOpportunityCostEngine.compare(
            movements = listOf(income(1L, LocalDate.of(2026, 1, 2), 1_000_000L)),
            currentValueCents = 1_100_000L,
            currency = CurrencyCode.ARS,
            series = series,
            currentFx = 1_200.0,
        )!!

        assertEquals(-100_000L, comparison.differenceCents)
        assertFalse(comparison.beatsDollar)
    }

    @Test
    fun `calculates dual ars and usd return per movement and weighted totals`() {
        val quotes = listOf(
            InstrumentQuote(
                marketKey = "cafci:1:1",
                symbol = "FCI",
                source = MarketSource.CAFCI,
                price = 100.0,
                currency = CurrencyCode.ARS,
                quoteUnit = QuoteUnit.PER_UNIT,
                date = LocalDate.of(2026, 1, 2),
                fetchedAt = 0L,
            ),
            InstrumentQuote(
                marketKey = "cafci:1:1",
                symbol = "FCI",
                source = MarketSource.CAFCI,
                price = 120.0,
                currency = CurrencyCode.ARS,
                quoteUnit = QuoteUnit.PER_UNIT,
                date = LocalDate.of(2026, 1, 12),
                fetchedAt = 0L,
            ),
            InstrumentQuote(
                marketKey = "cafci:1:1",
                symbol = "FCI",
                source = MarketSource.CAFCI,
                price = 150.0,
                currency = CurrencyCode.ARS,
                quoteUnit = QuoteUnit.PER_UNIT,
                date = LocalDate.of(2026, 1, 20),
                fetchedAt = 0L,
            ),
        )
        // Mov 1: $10.000 on Jan 2 (FX 1.000 -> 1.500 = +50%; quote 100 -> 150 = +50%)
        // Mov 2: $20.000 on Jan 12 (FX 1.200 -> 1.500 = +25%; quote 120 -> 150 = +25%)
        // Total invested: $30.000; current asset value: $42.000 (+40%); dollar value today: $40.000 (+33,33%)
        val comparison = DollarOpportunityCostEngine.compare(
            movements = listOf(
                income(1L, LocalDate.of(2026, 1, 2), 1_000_000L),
                income(2L, LocalDate.of(2026, 1, 12), 2_000_000L),
            ),
            currentValueCents = 4_200_000L,
            currency = CurrencyCode.ARS,
            series = series,
            currentFx = 1_500.0,
            quotes = quotes,
        )!!

        assertEquals(50.0, comparison.movements[0].fxGrowthPercent, 0.0001)
        assertEquals(50.0, comparison.movements[0].assetReturnPercent, 0.0001)
        assertEquals(25.0, comparison.movements[1].fxGrowthPercent, 0.0001)
        assertEquals(25.0, comparison.movements[1].assetReturnPercent, 0.0001)
        assertEquals(3_000_000L, comparison.netInvestedCents)
        assertEquals(1_500_000L, comparison.averageMovementAmountCents)
        assertEquals(33.3333, comparison.dollarReturnPercent, 0.01)
        assertEquals(40.0, comparison.assetReturnPercent, 0.0001)
        assertEquals(37.5, comparison.averagePartialDollarPercent, 0.0001)
        assertEquals(37.5, comparison.averagePartialAssetPercent, 0.0001)
    }
}
