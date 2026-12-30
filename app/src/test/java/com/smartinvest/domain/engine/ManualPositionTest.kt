package com.smartinvest.domain.engine

import com.smartinvest.domain.model.AssetType
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.FxRate
import com.smartinvest.domain.model.HoldingCatalog
import com.smartinvest.domain.model.InstrumentQuote
import com.smartinvest.domain.model.ManualPosition
import com.smartinvest.domain.model.MarketSource
import com.smartinvest.domain.model.QuoteUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ManualPositionTest {

    @Test
    fun `known ticker AO27D auto-configures descriptor and maturity`() {
        val descriptor = HoldingCatalog.resolveManualDescriptor(
            rawTicker = " ao27d ",
            fallbackType = AssetType.CEDEAR,
            fallbackCurrency = CurrencyCode.ARS,
        )
        assertEquals("AO27D", descriptor.symbol)
        assertEquals(AssetType.SOVEREIGN_BOND, descriptor.assetType)
        assertEquals(CurrencyCode.USD, descriptor.currency)
        assertEquals(QuoteUnit.PER_100_NOMINAL, descriptor.quoteUnit)
        assertEquals("rava:AO27D", descriptor.marketKey)
        assertEquals(MarketSource.RAVA, descriptor.source)
        assertEquals(LocalDate.of(2027, 10, 29), descriptor.maturityDate)
    }

    @Test
    fun `unknown ticker uses fallback type and currency and pattern inference`() {
        val fci = HoldingCatalog.resolveManualDescriptor(
            rawTicker = "fondo-x",
            fallbackType = AssetType.FCI,
            fallbackCurrency = CurrencyCode.USD,
        )
        assertEquals("FONDO-X", fci.symbol)
        assertEquals(AssetType.FCI, fci.assetType)
        assertEquals(CurrencyCode.USD, fci.currency)
        assertEquals(QuoteUnit.PER_UNIT, fci.quoteUnit)
        assertEquals("", fci.marketKey)
        assertEquals(MarketSource.MANUAL, fci.source)

        val bondUsd = HoldingCatalog.resolveManualDescriptor(
            rawTicker = "AO28D",
            fallbackType = AssetType.OTHER,
            fallbackCurrency = CurrencyCode.ARS,
        )
        assertEquals(AssetType.SOVEREIGN_BOND, bondUsd.assetType)
        assertEquals(CurrencyCode.USD, bondUsd.currency)
        assertEquals(QuoteUnit.PER_100_NOMINAL, bondUsd.quoteUnit)
        assertEquals("rava:AO28D", bondUsd.marketKey)
        assertEquals(MarketSource.RAVA, bondUsd.source)
    }

    @Test
    fun `manual engine converts invested currency and estimates quantity at entry price`() {
        val usdPosition = ManualPosition(
            id = 1L,
            symbol = "AO27D",
            name = "Bonar 2027 6% U\$S",
            assetType = AssetType.SOVEREIGN_BOND,
            currency = CurrencyCode.USD,
            quoteUnit = QuoteUnit.PER_100_NOMINAL,
            marketKey = "rava:AO27D",
            source = MarketSource.RAVA,
            investedAmountCents = 1_000_000L, // US$ 10,000.00
            investedCurrency = CurrencyCode.USD,
            entryPrice = 60.0,
            entryDate = LocalDate.of(2026, 1, 1),
        )
        assertEquals(1_000_000L, ManualPositionEngine.investedInInstrumentCents(usdPosition, 1000.0))
        assertEquals(16_666.6667, ManualPositionEngine.quantity(usdPosition, 1000.0), 0.001)
        val holding = ManualPositionEngine.toHolding(usdPosition, 1000.0)
        assertTrue(holding.isManual)
        assertEquals("Manual", holding.brokerLabel)
        assertEquals(1L, holding.manualPositionId)
        assertEquals(LocalDate.of(2027, 10, 29), holding.maturityDate)
        assertEquals(60.0, holding.fallbackPrice!!, 0.001)

        val arsFunded = usdPosition.copy(
            investedAmountCents = 1_000_000_000L, // $ 10,000,000 ARS cents
            investedCurrency = CurrencyCode.ARS,
        )
        assertEquals(1_000_000L, ManualPositionEngine.investedInInstrumentCents(arsFunded, 1000.0))
        assertEquals(16_666.6667, ManualPositionEngine.quantity(arsFunded, 1000.0), 0.001)

        val noPrice = usdPosition.copy(entryPrice = 0.0)
        assertEquals(0.0, ManualPositionEngine.quantity(noPrice, 1000.0), 0.0001)
    }

    @Test
    fun `manual position is valued against latest quote and included in totals and stats`() {
        val position = ManualPosition(
            id = 7L,
            symbol = "AO27D",
            name = "Bonar 2027 6% U\$S",
            assetType = AssetType.SOVEREIGN_BOND,
            currency = CurrencyCode.USD,
            quoteUnit = QuoteUnit.PER_100_NOMINAL,
            marketKey = "rava:AO27D",
            source = MarketSource.RAVA,
            investedAmountCents = 1_000_000L,
            investedCurrency = CurrencyCode.USD,
            entryPrice = 60.0,
            entryDate = LocalDate.of(2026, 1, 1),
        )
        val fx = FxRate(house = "bolsa", name = "Dólar MEP", buy = 999.0, sell = 1001.0, updatedAt = 0L)
        val quote = InstrumentQuote(
            marketKey = "rava:AO27D",
            symbol = "AO27D",
            source = MarketSource.RAVA,
            price = 66.0,
            currency = CurrencyCode.USD,
            quoteUnit = QuoteUnit.PER_100_NOMINAL,
            date = LocalDate.of(2026, 1, 10),
            fetchedAt = 0L,
        )
        val valuation = PortfolioValuationEngine.calculate(
            movements = emptyList(),
            fxRates = listOf(fx),
            fallbackMepRate = 1000.0,
            allQuotes = listOf(quote),
            today = LocalDate.of(2026, 1, 10),
            manualPositions = listOf(position),
        )

        assertEquals(1, valuation.holdings.size)
        val hv = valuation.holdings.single()
        assertTrue(hv.holding.isManual)
        assertEquals("AO27D", hv.holding.symbol)
        assertEquals("Manual", hv.holding.brokerLabel)
        assertEquals(66.0, hv.effectivePrice!!, 0.001)
        assertEquals(1_100_000_000L, valuation.totalArsCents)
        assertEquals(1_000_000_000L, valuation.totalCostArsCents)
        assertEquals(1_100_000_000L, valueArsOf(valuation))
        assertEquals(1_100_000_000L, valuation.holdings.single().valueArsCents)
        assertEquals(1_000_000_000L, valuation.holdings.single().costArsCents)
        assertEquals(100_000_000L, valuation.holdings.single().unrealizedGainArsCents)
        assertEquals(10.0, hv.unrealizedGainPercent, 0.001)

        val stats = valuation.stats
        assertEquals(100_000_000L, stats.totalGainArsCents)
        assertEquals(100_000_000L, stats.unrealizedGainArsCents)
        assertEquals(0L, stats.realizedGainArsCents)
        assertEquals(1_000_000_000L, stats.totalBuysArsCents)
        assertEquals(0L, stats.totalSellsArsCents)
        assertEquals(0, stats.movementCount)
        assertEquals(LocalDate.of(2026, 1, 1), stats.periodStart)
        assertEquals(LocalDate.of(2026, 1, 10), stats.periodEnd)
        assertTrue(stats.averageCapitalArsCents > 0L)
    }

    @Test
    fun `manual position without quote keeps entry price and falls back to cost`() {
        val position = ManualPosition(
            id = 8L,
            symbol = "FONDO-X",
            name = "FONDO-X",
            assetType = AssetType.FCI,
            currency = CurrencyCode.ARS,
            quoteUnit = QuoteUnit.PER_UNIT,
            marketKey = "",
            source = MarketSource.MANUAL,
            investedAmountCents = 5_000_000L,
            investedCurrency = CurrencyCode.ARS,
            entryPrice = 100.0,
            entryDate = LocalDate.of(2026, 2, 1),
        )
        val valuation = PortfolioValuationEngine.calculate(
            movements = emptyList(),
            fxRates = emptyList(),
            fallbackMepRate = 1000.0,
            allQuotes = emptyList(),
            today = LocalDate.of(2026, 2, 1),
            manualPositions = listOf(position),
        )
        val hv = valuation.holdings.single()
        assertEquals(100.0, hv.effectivePrice!!, 0.001)
        assertEquals(5_000_000L, hv.valueArsCents)
        assertEquals(5_000_000L, hv.costArsCents)
        assertEquals(0L, hv.unrealizedGainArsCents)
        assertEquals(500.0, hv.holding.quantity, 0.001)
        assertFalse(hv.isQuoteStale)
        assertFalse(valuation.stats.periodEnd.isBefore(valuation.stats.periodStart))
        assertNotNull(valuation.stats.periodStart)
    }

    private fun valueArsOf(valuation: com.smartinvest.domain.model.PortfolioValuation): Long =
        valuation.holdings.sumOf { it.valueArsCents }
}
