package com.smartinvest.domain.engine

import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.HoldingMovement
import com.smartinvest.domain.model.InstrumentQuote
import com.smartinvest.domain.model.OfficialDollarPoint
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * One movement translated to the official dollar: how many dollars it would have
 * bought (income) or sold (withdrawal) at the official rate of its own date and
 * what that dollar amount is worth today, compared against the asset's peso return.
 */
data class OfficialDollarMovement(
    val movementId: Long,
    val date: LocalDate,
    val isIncome: Boolean,
    val amountCents: Long,
    /** Official sell rate ($/USD) used for this movement. */
    val fxAtDate: Double,
    /** Signed USD cents bought (positive) or sold (negative). */
    val usdCents: Long,
    /** Signed ARS cents that this movement's dollars are worth at today's official rate. */
    val valueTodayCents: Long,
    /** Official dollar increase (%) between [date] and today ("con dólares hubieses ganado X%"). */
    val fxGrowthPercent: Double,
    /** Estimated ARS return (%) of the asset for this movement ("en pesos ganaste Y%"). */
    val assetReturnPercent: Double = 0.0,
    /** Signed ARS cents that this movement represents today inside the asset. */
    val assetValueTodayCents: Long = 0L,
) {
    /** Signed ARS gain/loss if this movement had been put in official dollars. */
    val dollarGainCents: Long
        get() {
            val signed = if (isIncome) amountCents else -amountCents
            return valueTodayCents - signed
        }

    /** Signed ARS gain/loss of this movement in the peso asset. */
    val assetGainCents: Long
        get() {
            val signed = if (isIncome) amountCents else -amountCents
            return assetValueTodayCents - signed
        }

    /** True when the peso asset outperformed the official dollar on this movement. */
    val beatsDollar: Boolean
        get() = assetReturnPercent >= fxGrowthPercent
}

/**
 * Compares a peso holding against the alternative of having bought official
 * dollars with every contribution (and sold dollars on every withdrawal).
 */
data class OfficialDollarComparison(
    val movements: List<OfficialDollarMovement>,
    /** Net official dollars accumulated (USD cents, may be negative). */
    val netUsdCents: Long,
    /** What those dollars are worth today at the official rate (ARS cents). */
    val dollarValueTodayCents: Long,
    /** Current holding valuation in ARS cents. */
    val actualValueCents: Long,
    /** [actualValueCents] minus [dollarValueTodayCents] (>0 = the asset beat the dollar). */
    val differenceCents: Long,
    /** [differenceCents] as a percentage of [dollarValueTodayCents]. */
    val differencePercent: Double,
    /** Official sell rate ($/USD) used to value the dollar alternative today. */
    val currentFx: Double,
    /** First official rate used (rate of the earliest movement with FX data). */
    val firstFx: Double,
    /** Official dollar increase (%) between [firstFx] and [currentFx]. */
    val fxGrowthPercent: Double,
    /** Net ARS capital contributed across movements (incomes minus withdrawals). */
    val netInvestedCents: Long = 0L,
    /** Average movement amount in ARS cents across all compared movements. */
    val averageMovementAmountCents: Long = 0L,
    /** Net ARS gain/loss if every movement had been converted to official dollars. */
    val dollarGainCents: Long = 0L,
    /** Net ARS gain/loss in the peso asset against [netInvestedCents]. */
    val assetGainCents: Long = 0L,
    /** Amount-weighted return (%) across movements if invested in official dollars ("con dólares hubieses ganado X%"). */
    val dollarReturnPercent: Double = 0.0,
    /** Amount-weighted return (%) in pesos of the asset ("en pesos ganaste Y%"). */
    val assetReturnPercent: Double = 0.0,
    /** Simple arithmetic mean of the partial dollar percentages across movements. */
    val averagePartialDollarPercent: Double = 0.0,
    /** Simple arithmetic mean of the partial peso percentages across movements. */
    val averagePartialAssetPercent: Double = 0.0,
) {
    val beatsDollar: Boolean get() = differenceCents >= 0
}

object DollarOpportunityCostEngine {

    private const val EPSILON = 1e-9

    /**
     * Builds the official-dollar counterfactual for [movements].
     *
     * - Each income is converted to USD at the official sell rate on or before its date.
     * - Each withdrawal sells the USD equivalent at the rate on or before its date.
     * - The net USD position is valued at [currentFx] (today's official sell rate).
     *
     * Returns `null` for non-ARS holdings, when there are no movements or when no
     * valid official rate is available.
     */
    fun compare(
        movements: List<HoldingMovement>,
        currentValueCents: Long,
        currency: CurrencyCode,
        series: List<OfficialDollarPoint>,
        currentFx: Double,
        quotes: List<InstrumentQuote> = emptyList(),
    ): OfficialDollarComparison? {
        if (currency != CurrencyCode.ARS) return null
        if (movements.isEmpty()) return null
        if (currentFx <= 0.0) return null

        val ordered = series
            .filter { it.sell > 0.0 }
            .sortedBy { it.date }
        if (ordered.isEmpty()) return null

        val orderedQuotes = quotes
            .filter { it.price > 0.0 }
            .sortedBy { it.date }
        val latestQuotePrice = orderedQuotes.lastOrNull()?.price

        val sortedMovements = movements.sortedWith(compareBy({ it.date }, { it.id }))
        data class DraftRow(
            val movement: HoldingMovement,
            val signedCents: Long,
            val fxAtDate: Double,
            val usdCentsExact: Double,
            val fxGrowthPercent: Double,
            val quoteReturnPercent: Double?,
        )

        val drafts = mutableListOf<DraftRow>()
        var usdCentsAccumulator = 0.0
        var firstFx: Double? = null

        for (movement in sortedMovements) {
            val fx = rateOnOrBefore(ordered, movement.date) ?: continue
            if (firstFx == null) firstFx = fx
            val signedCents = if (movement.isIncome) movement.amountCents else -movement.amountCents
            val usdCents = signedCents / fx
            usdCentsAccumulator += usdCents
            val quoteAtDate = orderedQuotes.lastOrNull { !it.date.isAfter(movement.date) }?.price
            val quoteReturn = if (quoteAtDate != null && latestQuotePrice != null && quoteAtDate > EPSILON) {
                (latestQuotePrice / quoteAtDate - 1.0) * 100.0
            } else {
                null
            }
            drafts += DraftRow(
                movement = movement,
                signedCents = signedCents,
                fxAtDate = fx,
                usdCentsExact = usdCents,
                fxGrowthPercent = if (fx > 0.0) (currentFx / fx - 1.0) * 100.0 else 0.0,
                quoteReturnPercent = quoteReturn,
            )
        }

        if (drafts.isEmpty()) return null

        val netInvestedCents = drafts.sumOf { it.signedCents }
        val overallAssetReturnPercent = if (netInvestedCents > 0L) {
            (currentValueCents - netInvestedCents).toDouble() / netInvestedCents.toDouble() * 100.0
        } else {
            0.0
        }
        val quotesHaveVariation = drafts.any {
            it.quoteReturnPercent != null && abs(it.quoteReturnPercent) > EPSILON
        }

        val rows = drafts.map { draft ->
            val assetReturnPct = when {
                draft.quoteReturnPercent != null && (quotesHaveVariation || currentValueCents == netInvestedCents) ->
                    draft.quoteReturnPercent
                else -> overallAssetReturnPercent
            }
            val assetValueToday = (draft.signedCents * (1.0 + assetReturnPct / 100.0)).roundToLong()
            OfficialDollarMovement(
                movementId = draft.movement.id,
                date = draft.movement.date,
                isIncome = draft.movement.isIncome,
                amountCents = draft.movement.amountCents,
                fxAtDate = draft.fxAtDate,
                usdCents = draft.usdCentsExact.roundToLong(),
                valueTodayCents = (draft.usdCentsExact * currentFx).roundToLong(),
                fxGrowthPercent = draft.fxGrowthPercent,
                assetReturnPercent = assetReturnPct,
                assetValueTodayCents = assetValueToday,
            )
        }

        val netUsdCents = usdCentsAccumulator.roundToLong()
        val dollarValueTodayCents = (usdCentsAccumulator * currentFx).roundToLong()
        val differenceCents = currentValueCents - dollarValueTodayCents
        val differencePercent = if (abs(dollarValueTodayCents) > 0L) {
            differenceCents.toDouble() / abs(dollarValueTodayCents) * 100.0
        } else {
            0.0
        }
        val baseline = firstFx ?: currentFx
        val totalAbsAmount = rows.sumOf { it.amountCents }.coerceAtLeast(1L)
        val averageMovementAmountCents = rows.sumOf { it.amountCents } / rows.size
        val dollarGainCents = dollarValueTodayCents - netInvestedCents
        val assetGainCents = currentValueCents - netInvestedCents
        val dollarReturnPercent = if (netInvestedCents > 0L) {
            dollarGainCents.toDouble() / netInvestedCents.toDouble() * 100.0
        } else {
            rows.sumOf { it.amountCents.toDouble() * it.fxGrowthPercent } / totalAbsAmount.toDouble()
        }
        val assetReturnPercent = if (netInvestedCents > 0L) {
            assetGainCents.toDouble() / netInvestedCents.toDouble() * 100.0
        } else {
            rows.sumOf { it.amountCents.toDouble() * it.assetReturnPercent } / totalAbsAmount.toDouble()
        }

        return OfficialDollarComparison(
            movements = rows,
            netUsdCents = netUsdCents,
            dollarValueTodayCents = dollarValueTodayCents,
            actualValueCents = currentValueCents,
            differenceCents = differenceCents,
            differencePercent = differencePercent,
            currentFx = currentFx,
            firstFx = baseline,
            fxGrowthPercent = if (baseline > EPSILON) (currentFx / baseline - 1.0) * 100.0 else 0.0,
            netInvestedCents = netInvestedCents,
            averageMovementAmountCents = averageMovementAmountCents,
            dollarGainCents = dollarGainCents,
            assetGainCents = assetGainCents,
            dollarReturnPercent = dollarReturnPercent,
            assetReturnPercent = assetReturnPercent,
            averagePartialDollarPercent = rows.map { it.fxGrowthPercent }.average(),
            averagePartialAssetPercent = rows.map { it.assetReturnPercent }.average(),
        )
    }

    /** Latest official rate with date <= [date]; earliest available when [date] predates the series. */
    internal fun rateOnOrBefore(series: List<OfficialDollarPoint>, date: LocalDate): Double? {
        if (series.isEmpty()) return null
        val previous = series.lastOrNull { !it.date.isAfter(date) }
        if (previous != null) return previous.sell
        return series.first().sell.takeIf { it > 0.0 }
    }
}
