package com.smartinvest.domain.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate

/** Coupon payment cadence of a sovereign bond. */
enum class CouponFrequency(val months: Int, val label: String) {
    MONTHLY(1, "Mensual"),
    BIMONTHLY(2, "Bimestral"),
    QUARTERLY(3, "Trimestral"),
    SEMIANNUAL(6, "Semestral"),
    ANNUAL(12, "Anual"),
    ;

    val paymentsPerYear: Int get() = 12 / months
}

/** How the principal is repaid. */
enum class BondAmortizationKind(val label: String) {
    BULLET("Bullet (capital al vencimiento)"),
    LINEAR("Lineal (cuotas iguales)"),
    CUSTOM("Flujos cargados / biblioteca"),
}

enum class BondLaw(val label: String) {
    ARGENTINA("Ley argentina"),
    NEW_YORK("Ley Nueva York"),
    OTHER("Otra jurisdicción"),
}

/**
 * One future payment expressed per 100 original nominal, the standard Argentine
 * bond quoting convention. [couponPer100] and [amortizationPer100] are currency
 * units (USD for the bonds modelled here).
 */
@Serializable
data class BondFlowSpec(
    val dateEpochDay: Long,
    val couponPer100: Double = 0.0,
    val amortizationPer100: Double = 0.0,
) {
    val date: LocalDate get() = LocalDate.ofEpochDay(dateEpochDay)
    val totalPer100: Double get() = couponPer100 + amortizationPer100
}

/**
 * Editable cash-flow structure of a sovereign bond.
 *
 * When [customFlows] is not empty it wins over the generated schedule: this is how
 * step-up bonds (AL30/GD30/GD35) and monthly payers (AO27) are modelled exactly.
 * For a generic bond the schedule is generated from [couponRatePercent],
 * [frequency], [amortization] and the maturity date.
 */
@Serializable
data class SovereignBondProfile(
    /** Annual coupon rate over the outstanding residual, in percent. */
    val couponRatePercent: Double = 0.0,
    val frequency: CouponFrequency = CouponFrequency.SEMIANNUAL,
    val amortization: BondAmortizationKind = BondAmortizationKind.BULLET,
    /** Outstanding principal per 100 original nominal as of today. */
    val residualPercent: Double = 100.0,
    val firstCouponEpochDay: Long? = null,
    val maturityEpochDay: Long? = null,
    val law: BondLaw = BondLaw.ARGENTINA,
    val issueEpochDay: Long? = null,
    val customFlows: List<BondFlowSpec> = emptyList(),
    /** Human label of where the structure came from (e.g. "Rava · 22/11/2026"). */
    val sourceLabel: String = "",
    /**
     * When true ("Tenencia a finish"), the portfolio values this bond by its TIR-accrued
     * estimate instead of daily market price fluctuations.
     */
    val holdToMaturity: Boolean = true,
    /** Optional purchase / anchor date (epoch day) for TIR accrual. */
    val purchaseEpochDay: Long? = null,
) {
    val firstCouponDate: LocalDate? get() = firstCouponEpochDay?.let(LocalDate::ofEpochDay)
    val maturityDate: LocalDate? get() = maturityEpochDay?.let(LocalDate::ofEpochDay)
    val issueDate: LocalDate? get() = issueEpochDay?.let(LocalDate::ofEpochDay)
    val purchaseDate: LocalDate? get() = purchaseEpochDay?.let(LocalDate::ofEpochDay)
    val hasCustomSchedule: Boolean get() = customFlows.isNotEmpty()

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            isLenient = true
        }

        fun encode(profile: SovereignBondProfile): String = json.encodeToString(profile)

        fun decode(raw: String): SovereignBondProfile? {
            val clean = raw.trim()
            if (clean.isEmpty()) return null
            return runCatching { json.decodeFromString<SovereignBondProfile>(clean) }.getOrNull()
        }
    }
}

/**
 * Built-in cash-flow library for the sovereign USD bonds tracked by the app.
 *
 * The schedules were transcribed from Rava's "Pagos futuros cada 100 nominales"
 * table (cut-off 22/11/2026). They are static but the engine drops already-paid
 * flows, so the calendar and the remaining residual stay correct as time passes.
 * The user can always override them from the holding editor.
 */
object SovereignBondCatalog {

    private const val CUT_OFF_LABEL = "Rava · 22/11/2026"

    private fun flow(date: String, coupon: Double, amortization: Double = 0.0): BondFlowSpec =
        BondFlowSpec(
            dateEpochDay = LocalDate.parse(date).toEpochDay(),
            couponPer100 = coupon,
            amortizationPer100 = amortization,
        )

    /** AO27D — Bonar 2027 U$S: monthly 6% coupon, bullet at maturity. */
    private val ao27d = SovereignBondProfile(
        couponRatePercent = 6.0,
        frequency = CouponFrequency.MONTHLY,
        amortization = BondAmortizationKind.CUSTOM,
        residualPercent = 100.0,
        maturityEpochDay = LocalDate.of(2027, 10, 29).toEpochDay(),
        law = BondLaw.ARGENTINA,
        customFlows = listOf(
            flow("2026-11-30", 0.50),
            flow("2026-12-30", 0.50),
            flow("2027-01-29", 0.50),
            flow("2027-02-26", 0.4667),
            flow("2027-03-31", 0.55),
            flow("2027-04-30", 0.50),
            flow("2027-05-31", 0.50),
            flow("2027-06-30", 0.50),
            flow("2027-07-30", 0.50),
            flow("2027-08-31", 0.50),
            flow("2027-09-30", 0.50),
            flow("2027-10-29", 0.4833, 100.0),
        ),
        sourceLabel = CUT_OFF_LABEL,
    )

    /** AL30 / GD30 — 2030 step-up with 8% amortizations every semester. */
    private val al30Gd30Flows = listOf(
        flow("2027-01-11", 0.24, 8.0),
        flow("2027-07-12", 0.21, 8.0),
        flow("2028-01-10", 0.42, 8.0),
        flow("2028-07-10", 0.35, 8.0),
        flow("2029-01-09", 0.28, 8.0),
        flow("2029-07-10", 0.21, 8.0),
        flow("2030-01-09", 0.14, 8.0),
        flow("2030-07-10", 0.07, 8.0),
    )

    private val al30d = SovereignBondProfile(
        couponRatePercent = 0.75,
        frequency = CouponFrequency.SEMIANNUAL,
        amortization = BondAmortizationKind.CUSTOM,
        residualPercent = 64.0,
        maturityEpochDay = LocalDate.of(2030, 7, 9).toEpochDay(),
        law = BondLaw.ARGENTINA,
        customFlows = al30Gd30Flows,
        sourceLabel = CUT_OFF_LABEL,
    )

    private val gd30d = al30d.copy(law = BondLaw.NEW_YORK)

    /** GD35 — 2035 global with 10% amortizations from 2031. */
    private val gd35d = SovereignBondProfile(
        couponRatePercent = 5.0,
        frequency = CouponFrequency.SEMIANNUAL,
        amortization = BondAmortizationKind.CUSTOM,
        residualPercent = 100.0,
        maturityEpochDay = LocalDate.of(2035, 7, 10).toEpochDay(),
        law = BondLaw.NEW_YORK,
        customFlows = listOf(
            flow("2027-01-11", 2.0625),
            flow("2027-07-12", 2.0625),
            flow("2028-01-10", 2.3750),
            flow("2028-07-10", 2.3750),
            flow("2029-01-09", 2.50),
            flow("2029-07-10", 2.50),
            flow("2030-01-09", 2.50),
            flow("2030-07-10", 2.50),
            flow("2031-01-09", 2.50, 10.0),
            flow("2031-07-10", 2.25, 10.0),
            flow("2032-01-09", 2.00, 10.0),
            flow("2032-07-12", 1.75, 10.0),
            flow("2033-01-10", 1.50, 10.0),
            flow("2033-07-11", 1.25, 10.0),
            flow("2034-01-09", 1.00, 10.0),
            flow("2034-07-10", 0.75, 10.0),
            flow("2035-01-09", 0.50, 10.0),
            flow("2035-07-10", 0.25, 10.0),
        ),
        sourceLabel = CUT_OFF_LABEL,
    )

    private val bySymbol: Map<String, SovereignBondProfile> = mapOf(
        "AO27D" to ao27d,
        "AO27" to ao27d,
        "AL30D" to al30d,
        "AL30" to al30d,
        "GD30D" to gd30d,
        "GD30" to gd30d,
        "GD35D" to gd35d,
        "GD35" to gd35d,
    )

    /** Tickers with a preloaded structure, used to explain the fallback in the UI. */
    val symbols: Set<String> get() = bySymbol.keys

    fun profileFor(symbol: String): SovereignBondProfile? {
        val clean = symbol.trim().uppercase()
        bySymbol[clean]?.let { return it }
        val base = clean.substringBefore(' ').substringBefore('(').trim()
        return bySymbol[base]
    }

    /** Effective structure: the user's profile wins, otherwise the library. */
    fun resolve(symbol: String, profile: SovereignBondProfile?): SovereignBondProfile? {
        val catalog = profileFor(symbol)
        if (profile == null) return catalog
        if (catalog == null) return profile
        val hasManualStructure = profile.hasCustomSchedule || profile.couponRatePercent > 0.0
        return if (hasManualStructure) {
            profile
        } else {
            catalog.copy(
                holdToMaturity = profile.holdToMaturity,
                purchaseEpochDay = profile.purchaseEpochDay ?: catalog.purchaseEpochDay,
            )
        }
    }
}

/**
 * True when this holding is a sovereign hard-dollar bond (either explicitly typed as
 * [AssetType.SOVEREIGN_BOND] or matching the built-in sovereign bond catalog such as
 * `AO27` / `AO27D` / `AL30` / `GD30` / `GD35`).
 */
fun Holding.isSovereignUsdBond(): Boolean =
    assetType == AssetType.SOVEREIGN_BOND || SovereignBondCatalog.profileFor(symbol) != null

/**
 * True when this sovereign bond is configured as Held-to-Maturity ("Tenencia a finish"),
 * so the portfolio values it by its TIR accrual instead of market fluctuations.
 */
fun Holding.isHoldToMaturityBond(): Boolean {
    if (assetType != AssetType.SOVEREIGN_BOND) return false
    return bondProfile?.holdToMaturity ?: true
}

