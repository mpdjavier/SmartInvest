package com.smartinvest.domain.model

import java.time.YearMonth

enum class ThemeMode(val label: String) {
    SYSTEM("Sistema"),
    LIGHT("Claro"),
    DARK("Oscuro"),
}

enum class ThemeStyle(val label: String) {
    TERMINAL("Terminal"),
    MATERIAL3("Material 3"),
}

data class AppSettings(
    /** Share of the peso sleeve that goes to the carry FCI (Adcap Balanceado III, T+1). */
    val salaryFciPercent: Int = 45,
    /** Share of the peso sleeve that goes to fixed-rate letters (LECAP/BONCAP). */
    val salaryLecapPercent: Int = 15,
    /** Share of the dollar sleeve that goes to direct MEP coverage. */
    val salaryMepPercent: Int = 25,
    /** Share of the dollar sleeve that goes to sovereign bonds (AO27D). */
    val salaryBondPercent: Int = 15,
    /** Fixed monthly amount reserved for 24/7 liquidity and expenses. 0 = invest everything. */
    val salaryLiquidityCents: Long = 0L,
    /** Uses the imported bank movements cushion as the minimum monthly liquidity reserve. */
    val useExpenseCushion: Boolean = true,
    /** Number of months of fixed expenses kept as cushion (1..6). */
    val expenseCushionMonths: Int = 1,
    /** Comma-separated [ExpenseCategory] names counted as fixed monthly expenses. */
    val expenseCushionCategories: String = "SERVICES,CARDS,INSURANCE,TAXES",
    val rebalanceTargetPesoPercent: Int = 60,
    /** Explicit peso target for the HIGH (red) state. Defaults to a defensive 50/50. */
    val redTargetPesoPercent: Int = 50,
    val rebalanceTolerancePp: Double = 5.0,
    val fallbackMepRate: Double = 1_000.0,
    /** Expected monthly official devaluation (crawling peg) used by the carry cushion. */
    val monthlyDevaluationPercent: Double = 1.0,
    /** 0 = automatic weighted TNA of the peso holdings. */
    val pesoReferenceTnaPercent: Double = 0.0,
    /** Country-risk level in points (0 = no data). Above 800 caps the band at MODERATE. */
    val countryRiskPoints: Int = 0,
    /** Country-risk change over the last 30 days, in points (can be negative). */
    val countryRisk30dChange: Int = 0,
    /**
     * MEP gap reading 14 days ago; negative means no data. Manual fallback used
     * only when the automatic series is unavailable.
     */
    val previousFxGapPercent: Double = -1.0,
    /**
     * The +10 for the 30-day country-risk move stays active until the change
     * falls below +75 (exit hysteresis).
     */
    val countryRiskTrendActive: Boolean = false,
    /** Applies the pre-electoral ceiling to the LOW risk peso target. */
    val electoralCalendarEnabled: Boolean = true,
    /** Blocks the LOW risk overweight if it is not held in short/liquid instruments. */
    val liquidityGuardrailEnabled: Boolean = true,
    /** Maximum months to maturity (or T+0) allowed for the LOW risk peso overweight. */
    val liquidityGuardrailMaxMonths: Int = 6,
    /** Last effective band, persisted to implement hysteresis between monthly decisions. */
    val previousCarryBandName: String = "",
    /** Serialized [MacroMarketSnapshot] with the last automatic market reading. */
    val macroMarketJson: String = "",
    /** Privacy mode: monetary amounts are shown as asterisks on every screen. */
    val hideAmounts: Boolean = false,
    /** Light / dark / follow-system preference. */
    val themeMode: ThemeMode = ThemeMode.DARK,
    /** Terminal look (compact) or standard Material 3 look. */
    val themeStyle: ThemeStyle = ThemeStyle.TERMINAL,
) {
    val previousCarryBand: CarryRiskBand?
        get() = previousCarryBandName
            .takeIf { it.isNotBlank() }
            ?.let { name -> runCatching { CarryRiskBand.valueOf(name) }.getOrNull() }

    /** Automatic market reading; empty snapshot when nothing was fetched yet. */
    val macroMarket: MacroMarketSnapshot
        get() = MacroMarketSnapshot.decode(macroMarketJson)

    val salaryWeights: List<Int>
        get() = listOf(salaryFciPercent, salaryLecapPercent, salaryMepPercent, salaryBondPercent)

    val fixedExpenseCategories: Set<ExpenseCategory>
        get() = ExpenseCategory.parseSet(expenseCushionCategories)
}

/**
 * Destinations for the monthly salary flow:
 *
 * 1. Optional liquidity reserve.
 * 2. Peso sleeve: carry FCI (T+1) + fixed-rate letters.
 * 3. Dollar sleeve: direct MEP + sovereign bonds as the floor.
 */
enum class AllocationBucket(val label: String, val destination: String) {
    LIQUIDITY("Gastos / liquidez 24/7", "Reserva mensual"),
    CARRY_FCI("Carry principal (T+1)", "ADCAP-BAL3 · FCI rescate 24 h"),
    FIXED_RATE("Tasa fija (bróker)", "LECAP / BONCAP (ej. T15E7)"),
    MEP("Cobertura / MEP", "Dólar MEP directo / DOLARUSA"),
    SOVEREIGN_BOND("Resguardo / piso", "Bonos soberanos (ej. AO27D)"),
}

data class SalaryAllocationLine(
    val bucket: AllocationBucket,
    val percent: Int,
    val amountCents: Long,
    /** The liquidity line is a configurable amount, not a percentage of the remainder. */
    val isFixedAmount: Boolean = false,
)

data class SalaryPlan(
    val month: YearMonth,
    val netSalaryCents: Long,
    val liquidityCents: Long,
    val investableCents: Long,
    val toPesosCents: Long,
    val toDollarsCents: Long,
    /** Share of the investable remainder sent to pesos / dollars. */
    val pesoPercentOfIncome: Int,
    val dollarPercentOfIncome: Int,
    val targetPesoPercent: Double,
    val band: CarryRiskBand? = null,
    /** Monthly fixed-expense cushion estimated from imported bank statements. */
    val fixedExpenseCushionCents: Long = 0L,
    /** True when the liquidity reserve was raised to cover the imported cushion. */
    val liquidityUsesCushion: Boolean = false,
    val allocations: List<SalaryAllocationLine>,
)
