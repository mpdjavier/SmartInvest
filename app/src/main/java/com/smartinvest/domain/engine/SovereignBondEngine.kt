package com.smartinvest.domain.engine

import com.smartinvest.core.time.DateUtils
import com.smartinvest.domain.model.AssetType
import com.smartinvest.domain.model.BondAmortizationKind
import com.smartinvest.domain.model.BondFlowSpec
import com.smartinvest.domain.model.BondLaw
import com.smartinvest.domain.model.CouponFrequency
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.Holding
import com.smartinvest.domain.model.SovereignBondCatalog
import com.smartinvest.domain.model.SovereignBondProfile
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

/** One coupon / amortization payment of a sovereign bond. */
data class BondCashFlow(
    val date: LocalDate,
    val couponPer100: Double,
    val amortizationPer100: Double,
    val totalPer100: Double,
    /** True when the payment date is before today (already collected). */
    val isPaid: Boolean,
    /** Amounts for the actual position, in the bond currency cents. */
    val couponAmountCents: Long,
    val amortizationAmountCents: Long,
    val totalAmountCents: Long,
)

/** Held-to-maturity ("Tenencia a finish") valuation of a sovereign bond on a given date. */
data class FinishBondValuation(
    val date: LocalDate,
    val anchorDate: LocalDate,
    val tirPercent: Double,
    val priceUsdPer100: Double,
    val valueNativeCents: Long,
    val valueUsdCents: Long,
    val valueArsCents: Long,
    val dailyInterestNativeCents: Long,
    val dailyInterestUsdCents: Long,
    val dailyInterestArsCents: Long,
)

/** Full cash-flow reading of a sovereign USD bond (both at current market price and at purchase cost). */
data class SovereignBondAnalysis(
    val symbol: String,
    /** Valuation / quote currency of the holding (USD for AO27D, ARS for AO27). */
    val currency: CurrencyCode,
    val quantity: Double,
    /** True when the portfolio values this bond "a finish" (by TIR accrual) instead of market price. */
    val holdToMaturity: Boolean = true,
    /** Purchase / anchor date from which the held-to-maturity TIR accrual starts. */
    val anchorDate: LocalDate? = null,
    /** Effective annual TIR locked in at [anchorDate] for held-to-maturity valuation. */
    val finishTirPercent: Double? = null,
    /** Held-to-maturity TIR-estimated value per 100 nominales in USD as of today. */
    val finishPricePer100: Double = 0.0,
    /** Held-to-maturity TIR-estimated value of the position in USD cents as of today. */
    val finishValueUsdCents: Long = 0L,
    /** Held-to-maturity TIR-estimated value of the position in the holding's native currency cents. */
    val finishValueNativeCents: Long = 0L,
    /** Daily interest accrued by TIR in USD cents. */
    val finishDailyInterestUsdCents: Long = 0L,
    /** Daily interest accrued by TIR in the holding's native currency cents. */
    val finishDailyInterestNativeCents: Long = 0L,
    /** Cumulative TIR yield accrued between [anchorDate] and today, in USD cents. */
    val finishAccruedSincePurchaseUsdCents: Long = 0L,
    /** Cumulative TIR yield accrued between [anchorDate] and today, in native currency cents. */
    val finishAccruedSincePurchaseNativeCents: Long = 0L,
    /** MEP rate ($/USD) applied when the holding is quoted in ARS; null when quoted in USD. */
    val mepRateUsed: Double? = null,
    /** Clean market price per 100 original nominal in the holding's native currency (ARS or USD). */
    val cleanPriceNativePer100: Double = 0.0,
    /** Clean market price per 100 original nominal in USD (cash-flow currency). */
    val cleanPricePer100: Double,
    /** Interest accrued since the last coupon, per 100 original nominal (in USD). */
    val accruedInterestPer100: Double,
    /** Clean price (USD) + accrued interest. */
    val dirtyPricePer100: Double,
    /** Outstanding principal per 100 original nominal as of today. */
    val residualPercent: Double,
    /** Residual + accrued interest. */
    val technicalValuePer100: Double,
    /** Dirty market price / technical value × 100. */
    val parityPercent: Double,
    /** Annual effective yield to maturity at current market price, in percent (actual/365). */
    val tirPercent: Double?,
    /** Next 12 months of coupons / clean market price (USD), in percent. */
    val currentYieldPercent: Double?,
    /** Modified duration in years. */
    val durationYears: Double?,
    /** Clean purchase price per 100 original nominal in the holding's native currency (when costCents > 0). */
    val purchaseCleanPriceNativePer100: Double? = null,
    /** Clean purchase price per 100 original nominal in USD (when costCents > 0). */
    val purchaseCleanPricePer100: Double? = null,
    /** Purchase clean price (USD) + accrued interest. */
    val purchaseDirtyPricePer100: Double? = null,
    /** Purchase dirty price / technical value × 100. */
    val purchaseParityPercent: Double? = null,
    /** Annual effective yield to maturity calculated on the purchase price (Yield on Cost). */
    val purchaseTirPercent: Double? = null,
    /** Next 12 months of coupons / purchase clean price (USD), in percent. */
    val purchaseCurrentYieldPercent: Double? = null,
    val nextPaymentDate: LocalDate?,
    val nextCouponPer100: Double,
    val nextCouponAmountCents: Long,
    val nextTotalAmountCents: Long,
    val maturityDate: LocalDate?,
    val frequency: CouponFrequency,
    val law: BondLaw,
    val amortization: BondAmortizationKind,
    /** Where the structure came from (library or manual profile). */
    val sourceLabel: String,
    val isCustomSchedule: Boolean,
    /** All payments in the structure, oldest first (amounts in USD cents). */
    val flows: List<BondCashFlow>,
    /** Payments from today onwards (amounts in USD cents). */
    val upcomingFlows: List<BondCashFlow>,
    val totalRemainingCouponsPer100: Double = 0.0,
    val totalRemainingAmortizationPer100: Double = 0.0,
    val totalRemainingPer100: Double,
    /** Total pending coupons for the user's actual position, in USD cents. */
    val totalRemainingCouponsUsdCents: Long = 0L,
    /** Total pending principal amortization for the user's actual position, in USD cents. */
    val totalRemainingAmortizationUsdCents: Long = 0L,
    /** Total cash (coupons + principal) to collect until maturity for the position, in USD cents. */
    val totalRemainingUsdCents: Long = 0L,
    /** Current market value of the position expressed in USD cents. */
    val currentValueUsdCents: Long = 0L,
    /** Purchase cost of the position expressed in USD cents (when costCents > 0). */
    val purchaseCostUsdCents: Long? = null,
    /** Net profit to maturity (total cash to collect minus purchase cost), in USD cents. */
    val gainToMaturityFromCostUsdCents: Long? = null,
    /** Net profit to maturity over purchase cost, in percent. */
    val gainToMaturityFromCostPercent: Double? = null,
    /** Remaining profit to maturity from today's market valuation, in USD cents. */
    val gainToMaturityFromMarketUsdCents: Long = 0L,
    /** Remaining profit to maturity from today's market valuation, in percent. */
    val gainToMaturityFromMarketPercent: Double? = null,
) {
    /** True when a purchase cost is loaded and differs from the current market price. */
    val hasDistinctPurchaseCost: Boolean
        get() = purchaseCleanPricePer100 != null && abs(purchaseCleanPricePer100 - cleanPricePer100) > 0.005
}

/**
 * Values a sovereign bond from its cash-flow structure instead of treating it as
 * a simple price-variation asset.
 *
 * Conventions:
 *  - Amounts are expressed per 100 original nominal (Argentine market standard).
 *  - The technical value is the outstanding residual plus accrued interest.
 *  - Parity compares the dirty price with the technical value.
 *  - TIR is the annual effective rate that discounts the remaining flows with
 *    actual/365 day count.
 */
object SovereignBondEngine {

    private const val MAX_PERIODS = 240
    private const val DEFAULT_ARS_BOND_MEP = 1_600.0

    fun analyze(
        holding: Holding,
        profile: SovereignBondProfile? = holding.bondProfile,
        today: LocalDate = DateUtils.today(),
        mepRate: Double? = null,
    ): SovereignBondAnalysis? {
        val effective = SovereignBondCatalog.resolve(holding.symbol, profile)
        if (holding.assetType != AssetType.SOVEREIGN_BOND && effective == null) return null
        if (effective == null) return null
        val nativeMarketClean = cleanPriceNativePer100(holding) ?: return null
        val nativePurchaseClean = purchaseCleanPriceNativePer100(holding)
        val appliedMep = if (holding.currency == CurrencyCode.ARS) {
            mepRate?.takeIf { it > 0.0 } ?: DEFAULT_ARS_BOND_MEP
        } else {
            null
        }
        val marketCleanUsd = if (appliedMep != null) {
            nativeMarketClean / appliedMep
        } else {
            nativeMarketClean
        }
        val purchaseCleanUsd = if (nativePurchaseClean != null) {
            if (appliedMep != null) nativePurchaseClean / appliedMep else nativePurchaseClean
        } else {
            null
        }
        val inferredAnchorDate = extractAnchorDateFromHolding(holding, effective)
        return analyze(
            symbol = holding.symbol,
            quantity = holding.quantity,
            currency = holding.currency,
            cleanPricePer100 = marketCleanUsd,
            profile = effective,
            maturityFallback = holding.maturityDate,
            today = today,
            mepRateUsed = appliedMep,
            cleanPriceNativePer100 = nativeMarketClean,
            purchaseCleanPricePer100 = purchaseCleanUsd,
            purchaseCleanPriceNativePer100 = nativePurchaseClean,
            anchorDateOverride = inferredAnchorDate,
        )
    }

    fun analyze(
        symbol: String,
        quantity: Double,
        currency: CurrencyCode,
        cleanPricePer100: Double,
        profile: SovereignBondProfile,
        maturityFallback: LocalDate? = null,
        today: LocalDate = DateUtils.today(),
        mepRateUsed: Double? = null,
        cleanPriceNativePer100: Double = cleanPricePer100,
        purchaseCleanPricePer100: Double? = null,
        purchaseCleanPriceNativePer100: Double? = purchaseCleanPricePer100,
        anchorDateOverride: LocalDate? = profile.purchaseDate,
    ): SovereignBondAnalysis? {
        if (quantity <= 0.0 || cleanPricePer100 <= 0.0) return null
        val schedule = schedule(profile, maturityFallback, today)
        if (schedule.isEmpty()) return null

        val maturity = profile.maturityDate ?: maturityFallback ?: schedule.last().date
        val future = schedule.filter { !it.date.isBefore(today) }
        val residual = future.sumOf { it.amortizationPer100 }.coerceAtLeast(0.0)
        val next = future.firstOrNull()
        val previous = schedule.lastOrNull { it.date.isBefore(today) }
        val previousDate = previous?.date
            ?: next?.date?.minusMonths(profile.frequency.months.toLong())

        val accrued = accruedInterest(next, previousDate, today)
        val technical = residual + accrued
        val dirty = cleanPricePer100 + accrued
        val parity = if (technical > 0.0) dirty / technical * 100.0 else 0.0
        val tir = internalRateOfReturn(dirty, future, today)
        val duration = tir?.let { modifiedDuration(future, today, it) }
        val annualCoupon = future
            .filter { ChronoUnit.DAYS.between(today, it.date) in 0..365 }
            .sumOf { it.couponPer100 }
        val currentYield = if (cleanPricePer100 > 0.0) annualCoupon / cleanPricePer100 * 100.0 else null

        val validPurchaseClean = purchaseCleanPricePer100?.takeIf { it > 0.0 }
        val purchaseDirty = validPurchaseClean?.let { it + accrued }
        val purchaseParity = if (purchaseDirty != null && technical > 0.0) {
            purchaseDirty / technical * 100.0
        } else {
            null
        }
        val purchaseTir = purchaseDirty?.let { internalRateOfReturn(it, future, today) }
        val purchaseYield = validPurchaseClean?.let { annualCoupon / it * 100.0 }

        // Held-to-maturity ("Tenencia a finish") valuation by TIR from the anchor date.
        val resolvedAnchorDate = (anchorDateOverride ?: previousDate ?: today)
            .let { if (it.isAfter(today)) today else it }
        val anchorPriceUsd = validPurchaseClean ?: cleanPricePer100
        val flowsAtAnchor = schedule.filter { !it.date.isBefore(resolvedAnchorDate) }
            .ifEmpty { future }
        val finishTir = internalRateOfReturn(anchorPriceUsd, flowsAtAnchor, resolvedAnchorDate)
            ?: purchaseTir
            ?: tir
        val finishPricePer100 = if (finishTir != null && future.isNotEmpty()) {
            presentValueAtRate(future, today, finishTir / 100.0)
        } else {
            technical
        }
        val finishValueUsdCents = (finishPricePer100 * quantity).roundToLong()
        val anchorNativePer100 = purchaseCleanPriceNativePer100?.takeIf { it > 0.0 } ?: cleanPriceNativePer100
        val anchorNativeCents = (anchorNativePer100 * quantity).roundToLong()
        val finishValueNativeCents = when {
            currency == CurrencyCode.USD -> finishValueUsdCents
            anchorPriceUsd > 0.0 -> (anchorNativePer100 * (finishPricePer100 / anchorPriceUsd) * quantity).roundToLong()
            mepRateUsed != null && mepRateUsed > 0.0 -> (finishValueUsdCents * mepRateUsed).roundToLong()
            else -> (finishValueUsdCents * DEFAULT_ARS_BOND_MEP).roundToLong()
        }
        val finishDailyFactor = if (finishTir != null && finishTir > -99.0) {
            1.0 - (1.0 + finishTir / 100.0).pow(-1.0 / 365.0)
        } else {
            0.0
        }
        val finishDailyUsdCents = (finishValueUsdCents * finishDailyFactor).roundToLong()
        val finishDailyNativeCents = (finishValueNativeCents * finishDailyFactor).roundToLong()

        val flows = schedule.map { spec -> toCashFlow(spec, quantity, today) }
        val upcoming = flows.filter { !it.isPaid }
        val totalCouponsPer100 = future.sumOf { it.couponPer100 }
        val totalAmortPer100 = future.sumOf { it.amortizationPer100 }
        val totalCouponsUsdCents = (totalCouponsPer100 * quantity).roundToLong()
        val totalAmortUsdCents = (totalAmortPer100 * quantity).roundToLong()
        val totalRemainingUsdCents = totalCouponsUsdCents + totalAmortUsdCents
        val currentValueUsdCents = (cleanPricePer100 * quantity).roundToLong()
        val purchaseCostUsdCents = validPurchaseClean?.let { (it * quantity).roundToLong() }
        val baseAnchorUsdCents = purchaseCostUsdCents ?: currentValueUsdCents
        val gainFromCostUsdCents = purchaseCostUsdCents?.let { totalRemainingUsdCents - it }
        val gainFromCostPercent = purchaseCostUsdCents?.takeIf { it > 0L }?.let {
            (totalRemainingUsdCents - it).toDouble() / it.toDouble() * 100.0
        }
        val gainFromMarketUsdCents = totalRemainingUsdCents - currentValueUsdCents
        val gainFromMarketPercent = currentValueUsdCents.takeIf { it > 0L }?.let {
            (totalRemainingUsdCents - it).toDouble() / it.toDouble() * 100.0
        }

        return SovereignBondAnalysis(
            symbol = symbol.trim().uppercase(),
            currency = currency,
            quantity = quantity,
            holdToMaturity = profile.holdToMaturity,
            anchorDate = resolvedAnchorDate,
            finishTirPercent = finishTir,
            finishPricePer100 = finishPricePer100,
            finishValueUsdCents = finishValueUsdCents,
            finishValueNativeCents = finishValueNativeCents,
            finishDailyInterestUsdCents = finishDailyUsdCents,
            finishDailyInterestNativeCents = finishDailyNativeCents,
            finishAccruedSincePurchaseUsdCents = finishValueUsdCents - baseAnchorUsdCents,
            finishAccruedSincePurchaseNativeCents = finishValueNativeCents - anchorNativeCents,
            mepRateUsed = mepRateUsed,
            cleanPriceNativePer100 = cleanPriceNativePer100,
            cleanPricePer100 = cleanPricePer100,
            accruedInterestPer100 = accrued,
            dirtyPricePer100 = dirty,
            residualPercent = residual,
            technicalValuePer100 = technical,
            parityPercent = parity,
            tirPercent = tir,
            currentYieldPercent = currentYield,
            durationYears = duration,
            purchaseCleanPriceNativePer100 = purchaseCleanPriceNativePer100?.takeIf { it > 0.0 },
            purchaseCleanPricePer100 = validPurchaseClean,
            purchaseDirtyPricePer100 = purchaseDirty,
            purchaseParityPercent = purchaseParity,
            purchaseTirPercent = purchaseTir,
            purchaseCurrentYieldPercent = purchaseYield,
            nextPaymentDate = next?.date,
            nextCouponPer100 = next?.couponPer100 ?: 0.0,
            nextCouponAmountCents = ((next?.couponPer100 ?: 0.0) * quantity).roundToLong(),
            nextTotalAmountCents = ((next?.totalPer100 ?: 0.0) * quantity).roundToLong(),
            maturityDate = maturity,
            frequency = profile.frequency,
            law = profile.law,
            amortization = profile.amortization,
            sourceLabel = profile.sourceLabel,
            isCustomSchedule = profile.hasCustomSchedule,
            flows = flows,
            upcomingFlows = upcoming,
            totalRemainingCouponsPer100 = totalCouponsPer100,
            totalRemainingAmortizationPer100 = totalAmortPer100,
            totalRemainingPer100 = future.sumOf { it.totalPer100 },
            totalRemainingCouponsUsdCents = totalCouponsUsdCents,
            totalRemainingAmortizationUsdCents = totalAmortUsdCents,
            totalRemainingUsdCents = totalRemainingUsdCents,
            currentValueUsdCents = currentValueUsdCents,
            purchaseCostUsdCents = purchaseCostUsdCents,
            gainToMaturityFromCostUsdCents = gainFromCostUsdCents,
            gainToMaturityFromCostPercent = gainFromCostPercent,
            gainToMaturityFromMarketUsdCents = gainFromMarketUsdCents,
            gainToMaturityFromMarketPercent = gainFromMarketPercent,
        )
    }

    /** Clean market price per 100 original nominal in the holding's native currency. */
    fun cleanPriceNativePer100(holding: Holding): Double? {
        if (holding.quantity <= 0.0 || holding.currentValueCents <= 0L) return null
        return holding.currentValueCents.toDouble() / holding.quantity
    }

    /** Clean purchase price per 100 original nominal in the holding's native currency. */
    fun purchaseCleanPriceNativePer100(holding: Holding): Double? {
        if (holding.quantity <= 0.0 || holding.costCents <= 0L) return null
        return holding.costCents.toDouble() / holding.quantity
    }

    /** Clean price per 100 original nominal in USD implied by the holding valuation. */
    fun cleanPricePer100(holding: Holding, mepRate: Double? = null): Double? {
        val native = cleanPriceNativePer100(holding) ?: return null
        return if (holding.currency == CurrencyCode.ARS) {
            val mep = mepRate?.takeIf { it > 0.0 } ?: DEFAULT_ARS_BOND_MEP
            native / mep
        } else {
            native
        }
    }

    /**
     * Computes the Held-to-Maturity ("Tenencia a finish") valuation and 1-day TIR accrual
     * of a sovereign bond on [date], ignoring daily market price volatility.
     */
    fun finishValuationOnDate(
        holding: Holding,
        date: LocalDate = DateUtils.today(),
        mepRate: Double = DEFAULT_ARS_BOND_MEP,
    ): FinishBondValuation? {
        val safeMep = if (mepRate > 1_100.0) mepRate else DEFAULT_ARS_BOND_MEP
        val analysis = analyze(
            holding = holding,
            today = date,
            mepRate = safeMep,
        ) ?: return null
        val tir = analysis.finishTirPercent ?: analysis.purchaseTirPercent ?: analysis.tirPercent ?: return null
        val valueNative = analysis.finishValueNativeCents
        val valueUsd = analysis.finishValueUsdCents
        val valueArs = if (holding.currency == CurrencyCode.ARS) {
            valueNative
        } else {
            (valueUsd * mepRate.takeIf { it > 0.0 }!!).roundToLong()
        }
        val dailyNative = analysis.finishDailyInterestNativeCents
        val dailyUsd = analysis.finishDailyInterestUsdCents
        val dailyArs = if (holding.currency == CurrencyCode.ARS) {
            dailyNative
        } else {
            (dailyUsd * mepRate.takeIf { it > 0.0 }!!).roundToLong()
        }
        return FinishBondValuation(
            date = date,
            anchorDate = analysis.anchorDate ?: date,
            tirPercent = tir,
            priceUsdPer100 = analysis.finishPricePer100,
            valueNativeCents = valueNative,
            valueUsdCents = valueUsd,
            valueArsCents = valueArs,
            dailyInterestNativeCents = dailyNative,
            dailyInterestUsdCents = dailyUsd,
            dailyInterestArsCents = dailyArs,
        )
    }

    private fun extractAnchorDateFromHolding(
        holding: Holding,
        profile: SovereignBondProfile,
    ): LocalDate? {
        profile.purchaseDate?.let { return it }
        val movDate = BrokerMovementImporter.parseMovementNotes(holding.notes)
            .filter { it.signedAmountCents > 0L }
            .maxByOrNull { it.date }
            ?.date
        if (movDate != null) return movDate
        return PortfolioReconciliationEngine.manualValuationDate(holding)
    }

    private fun presentValueAtRate(
        flows: List<BondFlowSpec>,
        today: LocalDate,
        annualRate: Double,
    ): Double = flows.sumOf { flow ->
        val years = ChronoUnit.DAYS.between(today, flow.date).toDouble() / 365.0
        flow.totalPer100 / (1.0 + annualRate).pow(years)
    }

    /**
     * Builds the payment schedule. Explicit [SovereignBondProfile.customFlows] win;
     * otherwise coupon dates are generated from maturity / first coupon and the
     * amortization mode.
     */
    fun schedule(
        profile: SovereignBondProfile,
        maturityFallback: LocalDate? = null,
        today: LocalDate = DateUtils.today(),
    ): List<BondFlowSpec> {
        if (profile.hasCustomSchedule) {
            return profile.customFlows.sortedBy { it.dateEpochDay }
        }
        val maturity = profile.maturityDate ?: maturityFallback ?: return emptyList()
        val frequency = profile.frequency
        val couponDates = mutableListOf<LocalDate>()
        val firstCoupon = profile.firstCouponDate

        if (firstCoupon != null && !firstCoupon.isAfter(maturity)) {
            var cursor: LocalDate = firstCoupon
            var guard = 0
            while (!cursor.isAfter(maturity) && guard < MAX_PERIODS) {
                couponDates.add(cursor)
                cursor = cursor.plusMonths(frequency.months.toLong())
                guard++
            }
            if (couponDates.lastOrNull() != maturity) couponDates.add(maturity)
        } else {
            var cursor: LocalDate = maturity
            var guard = 0
            while (guard < MAX_PERIODS) {
                couponDates.add(cursor)
                cursor = cursor.minusMonths(frequency.months.toLong())
                guard++
                val issue = profile.issueDate
                if (issue != null && cursor.isBefore(issue)) break
                if (issue == null && cursor.isBefore(today.minusYears(40))) break
            }
        }

        val ordered = couponDates.distinct().sorted()
        val futureDates = ordered.filter { !it.isBefore(today) }
        val amortizationByDate = mutableMapOf<LocalDate, Double>()
        when (profile.amortization) {
            BondAmortizationKind.BULLET -> {
                if (!maturity.isBefore(today)) {
                    amortizationByDate[maturity] = profile.residualPercent
                }
            }
            BondAmortizationKind.LINEAR -> {
                if (futureDates.isNotEmpty()) {
                    val perDate = profile.residualPercent / futureDates.size
                    futureDates.forEach { amortizationByDate[it] = perDate }
                }
            }
            BondAmortizationKind.CUSTOM -> Unit
        }

        var residual = profile.residualPercent
        return ordered.map { date ->
            val amortization = amortizationByDate[date] ?: 0.0
            val coupon = if (profile.couponRatePercent > 0.0) {
                profile.couponRatePercent * residual / 100.0 / frequency.paymentsPerYear
            } else {
                0.0
            }
            val spec = BondFlowSpec(
                dateEpochDay = date.toEpochDay(),
                couponPer100 = coupon,
                amortizationPer100 = amortization,
            )
            residual = (residual - amortization).coerceAtLeast(0.0)
            spec
        }
    }

    private fun toCashFlow(spec: BondFlowSpec, quantity: Double, today: LocalDate): BondCashFlow =
        BondCashFlow(
            date = spec.date,
            couponPer100 = spec.couponPer100,
            amortizationPer100 = spec.amortizationPer100,
            totalPer100 = spec.totalPer100,
            isPaid = spec.date.isBefore(today),
            couponAmountCents = (spec.couponPer100 * quantity).roundToLong(),
            amortizationAmountCents = (spec.amortizationPer100 * quantity).roundToLong(),
            totalAmountCents = (spec.totalPer100 * quantity).roundToLong(),
        )

    private fun accruedInterest(
        next: BondFlowSpec?,
        previousDate: LocalDate?,
        today: LocalDate,
    ): Double {
        if (next == null || previousDate == null) return 0.0
        val periodDays = ChronoUnit.DAYS.between(previousDate, next.date).toDouble()
        if (periodDays <= 0.0) return 0.0
        val elapsed = ChronoUnit.DAYS.between(previousDate, today).toDouble()
            .coerceIn(0.0, periodDays)
        return next.couponPer100 * elapsed / periodDays
    }

    private fun internalRateOfReturn(
        price: Double,
        flows: List<BondFlowSpec>,
        today: LocalDate,
    ): Double? {
        if (price <= 0.0 || flows.isEmpty()) return null
        fun presentValue(rate: Double): Double = flows.sumOf { flow ->
            val years = ChronoUnit.DAYS.between(today, flow.date).toDouble() / 365.0
            flow.totalPer100 / (1.0 + rate).pow(years)
        }
        var low = -0.9999
        var high = 100.0
        if (presentValue(low) - price < 0.0 || presentValue(high) - price > 0.0) return null
        repeat(200) {
            val mid = (low + high) / 2.0
            val value = presentValue(mid) - price
            if (abs(value) < 1e-10) return mid * 100.0
            if (value > 0.0) low = mid else high = mid
        }
        return ((low + high) / 2.0) * 100.0
    }

    private fun modifiedDuration(
        flows: List<BondFlowSpec>,
        today: LocalDate,
        tirPercent: Double,
    ): Double? {
        val rate = tirPercent / 100.0
        var weighted = 0.0
        var total = 0.0
        flows.forEach { flow ->
            val years = ChronoUnit.DAYS.between(today, flow.date).toDouble() / 365.0
            val present = flow.totalPer100 / (1.0 + rate).pow(years)
            weighted += years * present
            total += present
        }
        if (total <= 0.0) return null
        val macaulay = weighted / total
        return macaulay / (1.0 + rate)
    }
}
