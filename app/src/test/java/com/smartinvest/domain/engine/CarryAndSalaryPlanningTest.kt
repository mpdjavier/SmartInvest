package com.smartinvest.domain.engine

import com.smartinvest.domain.model.AppSettings
import com.smartinvest.domain.model.AssetType
import com.smartinvest.domain.model.CarryRiskBand
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.Holding
import com.smartinvest.domain.model.HoldingValuation
import com.smartinvest.domain.model.MacroMarketSnapshot
import com.smartinvest.domain.model.PortfolioValuation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

class CarryAndSalaryPlanningTest {

    private fun valuationOf(
        arsCents: Long,
        usdCents: Long = 0L,
        holdings: List<HoldingValuation> = emptyList(),
    ): PortfolioValuation {
        val total = arsCents + usdCents
        return PortfolioValuation(
            totalArsCents = total,
            totalUsdCents = total / 1000L,
            totalCostArsCents = total,
            arsExposureCents = arsCents,
            usdExposureArsCents = usdCents,
            usdExposurePercent = if (total > 0L) usdCents * 100.0 / total else 0.0,
            mepRate = 1000.0,
            isMepEstimated = false,
            holdings = holdings,
        )
    }

    private fun holdingValuation(
        symbol: String,
        assetType: AssetType,
        valueArsCents: Long,
        currency: CurrencyCode = CurrencyCode.ARS,
        maturityDate: LocalDate? = null,
        tna7dPercent: Double? = null,
    ): HoldingValuation = HoldingValuation(
        holding = Holding(
            symbol = symbol,
            name = symbol,
            assetType = assetType,
            currency = currency,
            quantity = 1.0,
            costCents = valueArsCents,
            maturityDate = maturityDate,
        ),
        valueArsCents = valueArsCents,
        valueUsdCents = valueArsCents / 1000L,
        costArsCents = valueArsCents,
        unrealizedGainArsCents = 0L,
        unrealizedGainPercent = 0.0,
        weightPercent = 0.0,
        latestQuote = null,
        effectivePrice = null,
        isQuoteStale = false,
        isDollarExposure = currency == CurrencyCode.USD,
        tna7dPercent = tna7dPercent,
    )

    @Test
    fun `carry score is low with calm market and targets 70 percent pesos`() {
        val settings = AppSettings(
            rebalanceTargetPesoPercent = 60,
            redTargetPesoPercent = 50,
            monthlyDevaluationPercent = 1.0,
        )
        val market = MacroMarketSnapshot(
            fxGapPercent = 4.0,
            fxGap14dAgoPercent = 3.8,
            blueGapPercent = 2.0,
            shortTnaPercent = 36.0,
            countryRiskPoints = 500,
            countryRisk30dChange = -10,
        )
        val result = CarryRiskEngine.assess(
            valuation = valuationOf(arsCents = 60_000_000L, usdCents = 40_000_000L),
            fxRates = emptyList(),
            settings = settings,
            referenceTnaPercent = 0.0,
            market = market,
            today = LocalDate.of(2026, 12, 30),
        )

        assertEquals(0, result.score)
        assertEquals(CarryRiskBand.LOW, result.band)
        assertEquals(70.0, result.riskAdjustedTargetPesoPercent, 0.001)
        assertEquals(30.0, result.riskAdjustedTargetDollarPercent, 0.001)
        assertFalse(result.countryRiskCeilingActive)
        assertFalse(result.hysteresisApplied)
        assertEquals(0, result.liquidityGuardrail.overweightCents)
    }

    @Test
    fun `carry score is capped at 100 and high band targets defensive 50 percent`() {
        val settings = AppSettings(
            rebalanceTargetPesoPercent = 60,
            redTargetPesoPercent = 50,
            monthlyDevaluationPercent = 1.0,
        )
        val market = MacroMarketSnapshot(
            fxGapPercent = 13.0,
            fxGap14dAgoPercent = 5.0,
            blueGapPercent = 7.0,
            shortTnaPercent = 10.8, // TEM 0.9 < crawl 1.0 -> cushion 30
            countryRiskPoints = 850,
            countryRisk30dChange = 20,
        )
        val result = CarryRiskEngine.assess(
            valuation = valuationOf(arsCents = 60_000_000L, usdCents = 40_000_000L),
            fxRates = emptyList(),
            settings = settings,
            referenceTnaPercent = 0.0,
            market = market,
            today = LocalDate.of(2026, 12, 30),
        )

        assertEquals(100, result.score)
        assertEquals(105, result.breakdown.scoreBeforeCap)
        assertNotNull(result.breakdown.scoreCapNote)
        assertEquals(CarryRiskBand.HIGH, result.band)
        assertEquals(50.0, result.riskAdjustedTargetPesoPercent, 0.001)
        assertTrue(result.countryRiskCeilingActive)
    }

    @Test
    fun `hysteresis keeps previous high band and moderate band until crossing thresholds`() {
        val baseSettings = AppSettings(
            rebalanceTargetPesoPercent = 60,
            redTargetPesoPercent = 50,
            monthlyDevaluationPercent = 1.0,
        )
        val marketScore60 = MacroMarketSnapshot(
            fxGapPercent = 13.0,
            fxGap14dAgoPercent = 13.0,
            blueGapPercent = 7.0,
            shortTnaPercent = null,
            countryRiskPoints = 500,
            countryRisk30dChange = 0,
        )
        val fromHigh = CarryRiskEngine.assess(
            valuation = valuationOf(60_000_000L),
            fxRates = emptyList(),
            settings = baseSettings.copy(previousCarryBandName = CarryRiskBand.HIGH.name),
            referenceTnaPercent = 0.0,
            market = marketScore60,
            today = LocalDate.of(2026, 12, 30),
        )
        assertEquals(60, fromHigh.score)
        assertEquals(CarryRiskBand.MODERATE, fromHigh.rawBand)
        assertEquals(CarryRiskBand.HIGH, fromHigh.band)
        assertTrue(fromHigh.hysteresisApplied)

        val marketScore25 = MacroMarketSnapshot(
            fxGapPercent = 6.0,
            fxGap14dAgoPercent = 6.0,
            blueGapPercent = 1.0,
            shortTnaPercent = 36.0,
            countryRiskPoints = 600,
            countryRisk30dChange = 0,
        )
        val fromModerate25 = CarryRiskEngine.assess(
            valuation = valuationOf(60_000_000L),
            fxRates = emptyList(),
            settings = baseSettings.copy(previousCarryBandName = CarryRiskBand.MODERATE.name),
            referenceTnaPercent = 0.0,
            market = marketScore25,
            today = LocalDate.of(2026, 12, 30),
        )
        assertEquals(25, fromModerate25.score)
        assertEquals(CarryRiskBand.LOW, fromModerate25.rawBand)
        assertEquals(CarryRiskBand.MODERATE, fromModerate25.band)
        assertTrue(fromModerate25.hysteresisApplied)

        val marketScore20 = MacroMarketSnapshot(
            fxGapPercent = 4.0,
            fxGap14dAgoPercent = 4.0,
            blueGapPercent = 1.0,
            shortTnaPercent = null,
            countryRiskPoints = 500,
            countryRisk30dChange = 0,
        )
        val fromModerate20 = CarryRiskEngine.assess(
            valuation = valuationOf(60_000_000L),
            fxRates = emptyList(),
            settings = baseSettings.copy(previousCarryBandName = CarryRiskBand.MODERATE.name),
            referenceTnaPercent = 0.0,
            market = marketScore20,
            today = LocalDate.of(2026, 12, 30),
        )
        assertEquals(20, fromModerate20.score)
        assertEquals(CarryRiskBand.LOW, fromModerate20.band)
        assertFalse(fromModerate20.hysteresisApplied)
    }

    @Test
    fun `country risk ceiling caps low band at moderate and trend hysteresis adds ten points`() {
        val settings = AppSettings(rebalanceTargetPesoPercent = 60, redTargetPesoPercent = 50)
        val market = MacroMarketSnapshot(
            fxGapPercent = 4.0,
            fxGap14dAgoPercent = 4.0,
            blueGapPercent = 1.0,
            shortTnaPercent = 36.0,
            countryRiskPoints = 850,
            countryRisk30dChange = 100,
        )
        val withoutTrend = CarryRiskEngine.assess(
            valuation = valuationOf(60_000_000L),
            fxRates = emptyList(),
            settings = settings,
            referenceTnaPercent = 0.0,
            market = market,
            countryRiskTrendActive = false,
            today = LocalDate.of(2026, 12, 30),
        )
        assertEquals(20, withoutTrend.score)
        assertEquals(CarryRiskBand.LOW, withoutTrend.rawBand)
        assertEquals(CarryRiskBand.MODERATE, withoutTrend.band)
        assertTrue(withoutTrend.countryRiskCeilingActive)

        val withTrend = CarryRiskEngine.assess(
            valuation = valuationOf(60_000_000L),
            fxRates = emptyList(),
            settings = settings,
            referenceTnaPercent = 0.0,
            market = market,
            countryRiskTrendActive = true,
            today = LocalDate.of(2026, 12, 30),
        )
        assertEquals(30, withTrend.score)
        assertTrue(withTrend.countryRiskTrendActive)
    }

    @Test
    fun `electoral calendar caps green peso target during 2027`() {
        assertEquals(70.0, CarryRiskEngine.electoralGreenCapPercent(LocalDate.of(2027, 2, 28), true), 0.001)
        assertEquals(65.0, CarryRiskEngine.electoralGreenCapPercent(LocalDate.of(2027, 3, 1), true), 0.001)
        assertEquals(60.0, CarryRiskEngine.electoralGreenCapPercent(LocalDate.of(2027, 7, 1), true), 0.001)
        assertEquals(70.0, CarryRiskEngine.electoralGreenCapPercent(LocalDate.of(2027, 12, 1), true), 0.001)
        assertEquals(70.0, CarryRiskEngine.electoralGreenCapPercent(LocalDate.of(2027, 7, 1), false), 0.001)

        val result = CarryRiskEngine.assess(
            valuation = valuationOf(60_000_000L),
            fxRates = emptyList(),
            settings = AppSettings(electoralCalendarEnabled = true),
            referenceTnaPercent = 36.0,
            market = MacroMarketSnapshot(
                fxGapPercent = 4.0,
                fxGap14dAgoPercent = 4.0,
                blueGapPercent = 1.0,
                shortTnaPercent = 36.0,
                countryRiskPoints = 500,
                countryRisk30dChange = 0,
            ),
            today = LocalDate.of(2027, 7, 1),
        )
        assertEquals(CarryRiskBand.LOW, result.band)
        assertEquals(60.0, result.riskAdjustedTargetPesoPercent, 0.001)
        assertTrue(result.electoralCapApplied)
    }

    @Test
    fun `reference peso rate uses configured value or weighted tna of peso carry holdings`() {
        val settings = AppSettings(pesoReferenceTnaPercent = 0.0)
        val valuation = valuationOf(
            arsCents = 10_000_000L,
            holdings = listOf(
                holdingValuation("ADCAP-BAL3", AssetType.FCI, 7_000_000L, tna7dPercent = 60.0),
                holdingValuation("T15E7", AssetType.LECAP, 3_000_000L, tna7dPercent = 40.0),
            ),
        )
        assertEquals(54.0, CarryRiskEngine.referencePesoRate(valuation, settings), 0.001)

        val explicit = settings.copy(pesoReferenceTnaPercent = 48.0)
        assertEquals(48.0, CarryRiskEngine.referencePesoRate(valuation, explicit), 0.001)
    }

    @Test
    fun `liquidity guardrail flags overweight held in instruments longer than max months`() {
        val today = LocalDate.of(2026, 12, 30)
        val holdings = listOf(
            holdingValuation("ADCAP-BAL3", AssetType.FCI, 400_000L),
            holdingValuation("T15E7", AssetType.LECAP, 6_600_000L, maturityDate = LocalDate.of(2028, 12, 31)),
            holdingValuation("DOLARUSA", AssetType.CASH_USD, 3_000_000L, currency = CurrencyCode.USD),
        )
        val valuation = valuationOf(
            arsCents = 7_000_000L,
            usdCents = 3_000_000L,
            holdings = holdings,
        )
        val guardrail = CarryRiskEngine.liquidityGuardrail(
            valuation = valuation,
            target = 60.0,
            settings = AppSettings(liquidityGuardrailEnabled = true, liquidityGuardrailMaxMonths = 6),
            today = today,
        )
        assertEquals(1_000_000L, guardrail.overweightCents)
        assertEquals(400_000L, guardrail.liquidPesoCents)
        assertEquals(600_000L, guardrail.illiquidOverweightCents)
        assertFalse(guardrail.isSatisfied)

        val disabled = CarryRiskEngine.liquidityGuardrail(
            valuation = valuation,
            target = 60.0,
            settings = AppSettings(liquidityGuardrailEnabled = false),
            today = today,
        )
        assertTrue(disabled.isSatisfied)
        assertEquals(0L, disabled.illiquidOverweightCents)
    }

    @Test
    fun `salary planner splits income using semaphore target and configured weights`() {
        val settings = AppSettings(
            salaryFciPercent = 45,
            salaryLecapPercent = 15,
            salaryMepPercent = 25,
            salaryBondPercent = 15,
            salaryLiquidityCents = 0L,
        )
        val plan = SalaryAllocationPlanner.plan(
            month = YearMonth.of(2026, 12),
            netSalaryCents = 100_000_000L,
            settings = settings,
            targetPesoPercent = 60.0,
            band = CarryRiskBand.MODERATE,
        )

        assertEquals(100_000_000L, plan.investableCents)
        assertEquals(60_000_000L, plan.toPesosCents)
        assertEquals(40_000_000L, plan.toDollarsCents)
        assertEquals(60, plan.pesoPercentOfIncome)
        assertEquals(40, plan.dollarPercentOfIncome)
        assertEquals(CarryRiskBand.MODERATE, plan.band)

        val byBucket = plan.allocations.associateBy { it.bucket }
        assertEquals(0L, byBucket.getValue(com.smartinvest.domain.model.AllocationBucket.LIQUIDITY).amountCents)
        assertEquals(45_000_000L, byBucket.getValue(com.smartinvest.domain.model.AllocationBucket.CARRY_FCI).amountCents)
        assertEquals(15_000_000L, byBucket.getValue(com.smartinvest.domain.model.AllocationBucket.FIXED_RATE).amountCents)
        assertEquals(25_000_000L, byBucket.getValue(com.smartinvest.domain.model.AllocationBucket.MEP).amountCents)
        assertEquals(15_000_000L, byBucket.getValue(com.smartinvest.domain.model.AllocationBucket.SOVEREIGN_BOND).amountCents)
        assertEquals(100_000_000L, plan.allocations.sumOf { it.amountCents })

        assertEquals(45, byBucket.getValue(com.smartinvest.domain.model.AllocationBucket.CARRY_FCI).percent)
        assertEquals(15, byBucket.getValue(com.smartinvest.domain.model.AllocationBucket.FIXED_RATE).percent)
        assertEquals(25, byBucket.getValue(com.smartinvest.domain.model.AllocationBucket.MEP).percent)
        assertEquals(15, byBucket.getValue(com.smartinvest.domain.model.AllocationBucket.SOVEREIGN_BOND).percent)
    }

    @Test
    fun `salary planner deducts liquidity reserve and handles salaries below reserve`() {
        val settings = AppSettings(
            salaryLiquidityCents = 20_000_000L,
        )
        val plan = SalaryAllocationPlanner.plan(
            month = YearMonth.of(2026, 12),
            netSalaryCents = 100_000_000L,
            settings = settings,
            targetPesoPercent = 50.0,
            band = CarryRiskBand.HIGH,
        )
        assertEquals(20_000_000L, plan.liquidityCents)
        assertEquals(80_000_000L, plan.investableCents)
        assertEquals(40_000_000L, plan.toPesosCents)
        assertEquals(40_000_000L, plan.toDollarsCents)
        assertEquals(50, plan.pesoPercentOfIncome)
        assertEquals(50, plan.dollarPercentOfIncome)
        assertEquals(100_000_000L, plan.allocations.sumOf { it.amountCents })
        val liquidityLine = plan.allocations.first { it.bucket == com.smartinvest.domain.model.AllocationBucket.LIQUIDITY }
        assertTrue(liquidityLine.isFixedAmount)
        assertEquals(20, liquidityLine.percent)
        assertEquals(20_000_000L, liquidityLine.amountCents)

        val lowSalary = SalaryAllocationPlanner.plan(
            month = YearMonth.of(2026, 12),
            netSalaryCents = 12_000_000L,
            settings = settings,
            targetPesoPercent = 60.0,
        )
        assertEquals(12_000_000L, lowSalary.liquidityCents)
        assertEquals(0L, lowSalary.investableCents)
        assertEquals(0L, lowSalary.toPesosCents)
        assertEquals(0L, lowSalary.toDollarsCents)
        val lowSalaryByBucket = lowSalary.allocations.associateBy { it.bucket }
        assertEquals(
            12_000_000L,
            lowSalaryByBucket.getValue(com.smartinvest.domain.model.AllocationBucket.LIQUIDITY).amountCents,
        )
        assertTrue(
            lowSalary.allocations
                .filter { it.bucket != com.smartinvest.domain.model.AllocationBucket.LIQUIDITY }
                .all { it.amountCents == 0L },
        )
    }

    @Test
    fun `salary planner preserves total with awkward weights and odd cents`() {
        val settings = AppSettings(
            salaryFciPercent = 33,
            salaryLecapPercent = 17,
            salaryMepPercent = 29,
            salaryBondPercent = 11,
            salaryLiquidityCents = 123_457L,
        )
        val plan = SalaryAllocationPlanner.plan(
            month = YearMonth.of(2026, 12),
            netSalaryCents = 9_876_543L,
            settings = settings,
            targetPesoPercent = 63.0,
        )
        assertEquals(9_876_543L, plan.allocations.sumOf { it.amountCents })
        assertEquals(plan.investableCents, plan.toPesosCents + plan.toDollarsCents)
        assertTrue(abs(plan.targetPesoPercent - 63.0) < 0.001)
    }

    @Test
    fun `salary planner uses imported fixed expense cushion when it exceeds configured liquidity`() {
        val settings = AppSettings(
            salaryLiquidityCents = 5_000_000L,
            useExpenseCushion = true,
            expenseCushionMonths = 1,
        )
        val plan = SalaryAllocationPlanner.plan(
            month = YearMonth.of(2027, 1),
            netSalaryCents = 100_000_000L,
            settings = settings,
            targetPesoPercent = 60.0,
            band = CarryRiskBand.MODERATE,
            fixedExpenseCushionCents = 20_000_000L,
        )
        assertEquals(20_000_000L, plan.liquidityCents)
        assertEquals(80_000_000L, plan.investableCents)
        assertEquals(20_000_000L, plan.fixedExpenseCushionCents)
        assertTrue(plan.liquidityUsesCushion)
        assertEquals(48_000_000L, plan.toPesosCents)
        assertEquals(32_000_000L, plan.toDollarsCents)
        assertEquals(100_000_000L, plan.allocations.sumOf { it.amountCents })
    }

    @Test
    fun `salary planner keeps configured liquidity when cushion is lower or disabled`() {
        val configuredHigher = AppSettings(
            salaryLiquidityCents = 25_000_000L,
            useExpenseCushion = true,
        )
        val higherPlan = SalaryAllocationPlanner.plan(
            month = YearMonth.of(2027, 1),
            netSalaryCents = 100_000_000L,
            settings = configuredHigher,
            fixedExpenseCushionCents = 20_000_000L,
        )
        assertEquals(25_000_000L, higherPlan.liquidityCents)
        assertFalse(higherPlan.liquidityUsesCushion)
        assertEquals(75_000_000L, higherPlan.investableCents)

        val disabled = AppSettings(
            salaryLiquidityCents = 5_000_000L,
            useExpenseCushion = false,
        )
        val disabledPlan = SalaryAllocationPlanner.plan(
            month = YearMonth.of(2027, 1),
            netSalaryCents = 100_000_000L,
            settings = disabled,
            fixedExpenseCushionCents = 20_000_000L,
        )
        assertEquals(5_000_000L, disabledPlan.liquidityCents)
        assertFalse(disabledPlan.liquidityUsesCushion)
        assertEquals(95_000_000L, disabledPlan.investableCents)
        assertEquals(20_000_000L, disabledPlan.fixedExpenseCushionCents)
    }
}
