package com.smartinvest.domain.engine

import com.smartinvest.domain.model.AssetType
import com.smartinvest.domain.model.BondAmortizationKind
import com.smartinvest.domain.model.CouponFrequency
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.Holding
import com.smartinvest.domain.model.MarketSource
import com.smartinvest.domain.model.QuoteUnit
import com.smartinvest.domain.model.SovereignBondCatalog
import com.smartinvest.domain.model.SovereignBondProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SovereignBondEngineTest {

    private val today = LocalDate.of(2026, 11, 22)

    @Test
    fun `ao27d library schedule yields near rava benchmark`() {
        val holding = Holding(
            id = 1L,
            symbol = "AO27D",
            name = "Bonar 2027 U\$S",
            assetType = AssetType.SOVEREIGN_BOND,
            currency = CurrencyCode.USD,
            // 1.000 nominales valuados a USD 101,05 cada 100 nominales = USD 1.010,50
            currentValueCents = 101_050L,
            costCents = 100_000L,
            tnaPercent = null,
            maturityDate = LocalDate.of(2027, 10, 29),
            notes = "",
            marketKey = "rava:AO27D",
            source = MarketSource.RAVA,
            quantity = 1_000.0,
            quoteUnit = QuoteUnit.PER_100_NOMINAL,
        )

        val analysis = SovereignBondEngine.analyze(holding, today = today)
        assertNotNull(analysis)
        analysis!!

        assertEquals(101.05, analysis.cleanPricePer100, 1e-6)
        assertEquals(100.0, analysis.residualPercent, 1e-6)
        assertEquals(12, analysis.upcomingFlows.size)
        assertEquals(LocalDate.of(2026, 11, 30), analysis.nextPaymentDate)
        // Con 1.000 nominales y cupón 0,50 por 100 nominales → USD 5,00 (500 centavos).
        assertEquals(500L, analysis.nextCouponAmountCents)
        // 12 cupones que suman 6,00 USD c/100 VN → USD 60,00 (6.000 centavos) + capital USD 1.000,00 (100.000 centavos) = USD 1.060,00.
        assertEquals(6_000L, analysis.totalRemainingCouponsUsdCents)
        assertEquals(100_000L, analysis.totalRemainingAmortizationUsdCents)
        assertEquals(106_000L, analysis.totalRemainingUsdCents)
        // Ganancia s/ compra (costo USD 1.000,00 → ganancia +USD 60,00 = +6,00 %)
        assertEquals(6_000L, analysis.gainToMaturityFromCostUsdCents)
        // Ganancia s/ valor actual (USD 1.010,50 → ganancia +USD 49,50)
        assertEquals(4_950L, analysis.gainToMaturityFromMarketUsdCents)
        // TIR efectiva en el entorno de ~5 % - 7 % anual.
        val tir = analysis.tirPercent
        assertNotNull(tir)
        assertTrue("Expected TIR around 6 %, got $tir", tir!! in 4.5..7.5)
        assertTrue(analysis.parityPercent in 99.0..103.0)
    }

    @Test
    fun `al30d library reflects 64 residual and high discount yield`() {
        val profile = SovereignBondCatalog.profileFor("AL30D")
        assertNotNull(profile)

        val analysis = SovereignBondEngine.analyze(
            symbol = "AL30D",
            quantity = 100.0,
            currency = CurrencyCode.USD,
            cleanPricePer100 = 47.25,
            profile = profile!!,
            today = today,
        )
        assertNotNull(analysis)
        analysis!!

        assertEquals(64.0, analysis.residualPercent, 1e-6)
        assertEquals(8, analysis.upcomingFlows.size)
        assertTrue(analysis.parityPercent in 70.0..76.0)
        val tir = analysis.tirPercent
        assertNotNull(tir)
        assertTrue("Expected TIR around 18 % - 23 %, got $tir", tir!! in 17.0..24.0)
    }

    @Test
    fun `manual bullet profile generates schedule and zero tir at par`() {
        val issue = LocalDate.of(2026, 1, 1)
        val maturity = LocalDate.of(2027, 1, 1)
        val profile = SovereignBondProfile(
            couponRatePercent = 6.0,
            frequency = CouponFrequency.ANNUAL,
            amortization = BondAmortizationKind.BULLET,
            residualPercent = 100.0,
            firstCouponEpochDay = maturity.toEpochDay(),
            maturityEpochDay = maturity.toEpochDay(),
            issueEpochDay = issue.toEpochDay(),
        )

        val analysis = SovereignBondEngine.analyze(
            symbol = "TEST27",
            quantity = 100.0,
            currency = CurrencyCode.USD,
            cleanPricePer100 = 100.0,
            profile = profile,
            today = issue,
        )
        assertNotNull(analysis)
        analysis!!

        assertEquals(1, analysis.upcomingFlows.size)
        assertEquals(106.0, analysis.totalRemainingPer100, 1e-6)
        assertEquals(100.0, analysis.parityPercent, 1e-6)
        assertEquals(6.0, analysis.tirPercent ?: 0.0, 0.05)
    }

    @Test
    fun `ao27 ars holding computes both market and purchase yield on cost`() {
        val holding = Holding(
            id = 2L,
            symbol = "AO27",
            name = "Bonar 2027 \$ (IEB)",
            assetType = AssetType.SOVEREIGN_BOND,
            currency = CurrencyCode.ARS,
            currentValueCents = 78_215_410L, // $ 782.154,10 ($ 162.610 c/100 VN)
            costCents = 77_664_202L, // $ 776.642,02 ($ 161.464,04 c/100 VN)
            tnaPercent = null,
            maturityDate = LocalDate.of(2027, 10, 29),
            notes = "",
            marketKey = "rava:AO27",
            source = MarketSource.RAVA,
            quantity = 481.0,
            quoteUnit = QuoteUnit.PER_100_NOMINAL,
        )

        val analysis = SovereignBondEngine.analyze(holding, today = today, mepRate = 1_610.0)
        assertNotNull(analysis)
        analysis!!

        assertEquals(162_610.0, analysis.cleanPriceNativePer100, 0.01)
        assertEquals(161_464.037, analysis.purchaseCleanPriceNativePer100 ?: 0.0, 0.01)
        assertTrue(analysis.hasDistinctPurchaseCost)
        assertNotNull(analysis.tirPercent)
        assertNotNull(analysis.purchaseTirPercent)
        // Como se compró más barato ($ 161.464 vs $ 162.610), la TIR de compra es mayor que la TIR actual.
        assertTrue(
            "Purchase TIR (${analysis.purchaseTirPercent}) should exceed market TIR (${analysis.tirPercent})",
            (analysis.purchaseTirPercent ?: 0.0) > (analysis.tirPercent ?: 0.0),
        )
        // 481 VN con cupón 0,50 USD c/100 VN → USD 2,41 (241 centavos de USD).
        assertEquals(241L, analysis.nextCouponAmountCents)
    }

    @Test
    fun `hold to maturity valuation accrues by tir and ignores market price swings`() {
        val anchorDate = LocalDate.of(2026, 11, 16)
        val baseHolding = Holding(
            id = 3L,
            symbol = "AO27D",
            name = "Bonar 2027 U\$S (GALICIA)",
            assetType = AssetType.SOVEREIGN_BOND,
            currency = CurrencyCode.USD,
            currentValueCents = 2_079_611L,
            costCents = 2_079_611L,
            tnaPercent = null,
            maturityDate = LocalDate.of(2027, 10, 29),
            notes = "[Ajuste manual: 16/11/2026]",
            marketKey = "rava:AO27D",
            source = MarketSource.RAVA,
            quantity = 20_278.995612,
            quoteUnit = QuoteUnit.PER_100_NOMINAL,
        )

        // En la fecha base (16/11/2026), el valor estimado por TIR coincide con el costo.
        val atAnchor = SovereignBondEngine.finishValuationOnDate(baseHolding, date = anchorDate, mepRate = 1_600.0)
        assertNotNull(atAnchor)
        assertEquals(2_079_611L, atAnchor!!.valueUsdCents)

        // 8 días después (24/11/2026), aunque el precio de mercado caiga o suba, el estimado por TIR
        // es idéntico y mayor al costo por los 8 días de TIR devengados.
        val crashedMarket = baseHolding.copy(currentValueCents = 1_800_000L)
        val ralliedMarket = baseHolding.copy(currentValueCents = 2_300_000L)
        val valCrashed = SovereignBondEngine.finishValuationOnDate(crashedMarket, date = LocalDate.of(2026, 11, 24), mepRate = 1_600.0)
        val valRallied = SovereignBondEngine.finishValuationOnDate(ralliedMarket, date = LocalDate.of(2026, 11, 24), mepRate = 1_600.0)
        assertNotNull(valCrashed)
        assertNotNull(valRallied)
        assertEquals(valCrashed!!.valueUsdCents, valRallied!!.valueUsdCents)
        assertTrue(valCrashed.valueUsdCents > 2_079_611L)
        assertTrue(valCrashed.dailyInterestUsdCents > 0L)
    }
}
