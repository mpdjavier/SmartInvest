package com.smartinvest.domain.engine

import com.smartinvest.domain.model.AssetType
import com.smartinvest.domain.model.AssetTypeBreakdown
import com.smartinvest.domain.model.BrokerBreakdown
import com.smartinvest.domain.model.BrokerOperation
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.FxRate
import com.smartinvest.domain.model.Holding
import com.smartinvest.domain.model.HoldingValuation
import com.smartinvest.domain.model.InstrumentQuote
import com.smartinvest.domain.model.ManualPosition
import com.smartinvest.domain.model.PortfolioStats
import com.smartinvest.domain.model.PortfolioValuation
import com.smartinvest.domain.model.StoredBrokerMovement
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

object PortfolioValuationEngine {

    private const val MAX_QUOTE_AGE_DAYS = 45L
    private const val DAYS_PER_MONTH = 30.4375

    fun mepRate(fxRates: List<FxRate>, fallback: Double = 1000.0): Pair<Double, Boolean> {
        val mep = fxRates.firstOrNull { it.house.equals("bolsa", ignoreCase = true) }
            ?: fxRates.firstOrNull { it.house.equals("mep", ignoreCase = true) }
            ?: fxRates.firstOrNull { it.house.equals("blue", ignoreCase = true) }
        val value = mep?.mid?.takeIf { it > 0.0 }
        return if (value != null) value to false else fallback to true
    }

    fun calculate(
        movements: List<StoredBrokerMovement>,
        fxRates: List<FxRate>,
        fallbackMepRate: Double = 1000.0,
        allQuotes: List<InstrumentQuote> = emptyList(),
        today: LocalDate = LocalDate.now(),
        manualPositions: List<ManualPosition> = emptyList(),
    ): PortfolioValuation {
        val (mep, isMepEstimated) = mepRate(fxRates, fallbackMepRate)
        val derived = HoldingsEngine.derive(movements, allQuotes)
        val manualHoldings = manualPositions.map { ManualPositionEngine.toHolding(it, mep) }
        val allHoldings = derived.holdings + manualHoldings

        val sanitizedQuotesByMarket: Map<String, List<InstrumentQuote>> = allQuotes
            .groupBy { it.marketKey }
            .mapValues { (_, series) -> sanitizeQuoteSeries(series) }
            .filterValues { it.isNotEmpty() }

        val latestQuotesByMarket: Map<String, InstrumentQuote> = sanitizedQuotesByMarket
            .mapValues { (_, series) -> series.last() }

        var totalArs = 0L
        var totalCostArs = 0L
        var arsExposure = 0L
        var usdExposureArs = 0L
        var totalUnrealizedArs = 0L

        val rawValuations = allHoldings.map { holding ->
            val marketSeries = holding.marketKey.takeIf { it.isNotBlank() }?.let { sanitizedQuotesByMarket[it] }.orEmpty()
            val quote = marketSeries.lastOrNull()
            val tna7d = if (holding.assetType == AssetType.CASH_USD) null else calculateTna7d(marketSeries)
            val effectivePrice = when {
                holding.assetType == AssetType.CASH_USD -> 1.0
                quote != null && quote.price > 0.0 -> quote.price
                holding.fallbackPrice != null && holding.fallbackPrice > 0.0 -> holding.fallbackPrice
                else -> null
            }
            val effectivePriceDate = when {
                holding.assetType == AssetType.CASH_USD -> today
                quote != null -> quote.date
                else -> holding.fallbackPriceDate
            }
            val isQuoteStale = holding.assetType != AssetType.CASH_USD &&
                effectivePriceDate != null &&
                ChronoUnit.DAYS.between(effectivePriceDate, today) > MAX_QUOTE_AGE_DAYS

            val valueNativeCents: Long = when {
                holding.assetType == AssetType.CASH_USD -> (holding.quantity * 100.0).roundToLong()
                holding.quantity > 0.0 && effectivePrice != null && effectivePrice > 0.0 -> {
                    val units = holding.quantity / holding.quoteUnit.factor
                    (units * effectivePrice * 100.0).roundToLong()
                }
                else -> holding.costCents
            }

            val valueArsCents = toArsCents(valueNativeCents, holding.currency, mep)
            val valueUsdCents = toUsdCents(valueNativeCents, holding.currency, mep)
            val costArsCents = toArsCents(holding.costCents, holding.currency, mep)
            val unrealizedArsCents = valueArsCents - costArsCents
            val unrealizedPct = if (costArsCents > 0L) {
                unrealizedArsCents * 100.0 / costArsCents
            } else {
                0.0
            }

            val isUsdExposure = holding.currency == CurrencyCode.USD ||
                holding.assetType in setOf(AssetType.CEDEAR, AssetType.SOVEREIGN_BOND, AssetType.CASH_USD)

            totalArs += valueArsCents
            totalCostArs += costArsCents
            totalUnrealizedArs += unrealizedArsCents
            if (isUsdExposure) usdExposureArs += valueArsCents else arsExposure += valueArsCents

            HoldingValuation(
                holding = holding,
                valueArsCents = valueArsCents,
                valueUsdCents = valueUsdCents,
                costArsCents = costArsCents,
                unrealizedGainArsCents = unrealizedArsCents,
                unrealizedGainPercent = unrealizedPct,
                weightPercent = 0.0,
                latestQuote = quote,
                effectivePrice = effectivePrice,
                isQuoteStale = isQuoteStale,
                isDollarExposure = isUsdExposure,
                tna7dPercent = tna7d?.first,
                tna7dDays = tna7d?.second,
            )
        }

        val weightedHoldings = rawValuations
            .map { hv ->
                val weight = if (totalArs > 0L) hv.valueArsCents * 100.0 / totalArs else 0.0
                hv.copy(weightPercent = weight)
            }
            .sortedByDescending { it.valueArsCents }

        val byBroker = weightedHoldings
            .groupBy { it.holding.brokerLabel.ifBlank { "Broker" } }
            .map { (broker, items) ->
                val ars = items.sumOf { it.valueArsCents }
                val usd = items.sumOf { it.valueUsdCents }
                BrokerBreakdown(
                    brokerLabel = broker,
                    valueArsCents = ars,
                    valueUsdCents = usd,
                    weightPercent = if (totalArs > 0L) ars * 100.0 / totalArs else 0.0,
                    holdingCount = items.size,
                )
            }
            .sortedByDescending { it.valueArsCents }

        val byAssetType = weightedHoldings
            .groupBy { it.holding.assetType }
            .map { (type, items) ->
                val ars = items.sumOf { it.valueArsCents }
                val usd = items.sumOf { it.valueUsdCents }
                AssetTypeBreakdown(
                    assetType = type,
                    valueArsCents = ars,
                    valueUsdCents = usd,
                    weightPercent = if (totalArs > 0L) ars * 100.0 / totalArs else 0.0,
                )
            }
            .sortedByDescending { it.valueArsCents }

        val manualFlows = manualPositions.mapIndexed { index, position ->
            val holding = manualHoldings[index]
            ManualCapitalFlow(
                date = position.entryDate,
                costArsCents = toArsCents(holding.costCents, holding.currency, mep),
            )
        }
        val baseStats = computeStats(
            movements = movements,
            derived = derived,
            manualFlows = manualFlows,
            totalCostArs = totalCostArs,
            totalUnrealizedArs = totalUnrealizedArs,
            latestQuotesByMarket = latestQuotesByMarket,
            mepRate = mep,
            today = today,
        )
        val tnaWeightedSum = weightedHoldings
            .filter { it.tna7dPercent != null && it.valueArsCents > 0L }
        val tnaWeightDenom = tnaWeightedSum.sumOf { it.valueArsCents }
        val portfolioTna7d = if (tnaWeightDenom > 0L) {
            tnaWeightedSum.sumOf { (it.tna7dPercent ?: 0.0) * it.valueArsCents } / tnaWeightDenom.toDouble()
        } else {
            null
        }
        val stats = baseStats.copy(portfolioTna7dPercent = portfolioTna7d)

        val totalUsd = arsToUsdCents(totalArs, mep)
        val usdExposurePct = if (totalArs > 0L) usdExposureArs * 100.0 / totalArs else 0.0

        return PortfolioValuation(
            totalArsCents = totalArs,
            totalUsdCents = totalUsd,
            totalCostArsCents = totalCostArs,
            arsExposureCents = arsExposure,
            usdExposureArsCents = usdExposureArs,
            usdExposurePercent = usdExposurePct,
            mepRate = mep,
            isMepEstimated = isMepEstimated,
            holdings = weightedHoldings,
            byBroker = byBroker,
            byAssetType = byAssetType,
            stats = stats,
        )
    }

    private data class ManualCapitalFlow(
        val date: LocalDate,
        val costArsCents: Long,
    )

    private fun computeStats(
        movements: List<StoredBrokerMovement>,
        derived: DerivedPortfolio,
        manualFlows: List<ManualCapitalFlow>,
        totalCostArs: Long,
        totalUnrealizedArs: Long,
        latestQuotesByMarket: Map<String, InstrumentQuote>,
        mepRate: Double,
        today: LocalDate,
    ): PortfolioStats {
        if (movements.isEmpty() && manualFlows.isEmpty()) {
            return PortfolioStats(periodEnd = today)
        }

        val allFlowDates = movements.map { it.date } + manualFlows.map { it.date }
        val periodStart = allFlowDates.min()
        val latestMovDate = allFlowDates.max()
        val latestQuoteDate = latestQuotesByMarket.values
            .map { it.date }
            .filter { !it.isBefore(periodStart) && !it.isAfter(today) }
            .maxOrNull()
        val periodEnd = listOfNotNull(latestMovDate, latestQuoteDate)
            .maxOrNull()
            ?.let { maxOf(it, periodStart) }
            ?.coerceAtMost(today)
            ?: today

        val periodDays = ChronoUnit.DAYS.between(periodStart, periodEnd).toInt().coerceAtLeast(1)
        val periodMonths = periodDays / DAYS_PER_MONTH

        val realizedArs = derived.totalRealizedGainCents
        val totalGainArs = totalUnrealizedArs + realizedArs
        val totalGainUsd = arsToUsdCents(totalGainArs, mepRate)

        val totalBuysArs = movements
            .filter {
                !BrokerOperation.isOpening(it.operationCode) &&
                    !BrokerOperation.isDividendOrCoupon(it.operationCode) &&
                    it.signedAmountCents > 0L
            }
            .sumOf { toArsCents(it.signedAmountCents, it.currency, mepRate) }

        val totalSellsArs = movements
            .filter {
                !BrokerOperation.isDividendOrCoupon(it.operationCode) &&
                    it.signedAmountCents < 0L
            }
            .sumOf { toArsCents(abs(it.signedAmountCents), it.currency, mepRate) }
        val totalBuysIncludingManual = totalBuysArs + manualFlows.sumOf { it.costArsCents }

        val netInvestedArs = (totalCostArs - realizedArs).coerceAtLeast(0L)

        // Modified Dietz time-weighted average capital over [periodStart, periodEnd].
        var weightedCapital = 0.0
        for (mov in movements) {
            if (BrokerOperation.isDividendOrCoupon(mov.operationCode)) continue
            val flowArs = toArsCents(mov.signedAmountCents, mov.currency, mepRate).toDouble()
            val remainingDays = ChronoUnit.DAYS.between(mov.date, periodEnd).coerceAtLeast(0L).toDouble()
            val weight = if (mov.date == periodStart || BrokerOperation.isOpening(mov.operationCode)) {
                1.0
            } else {
                (remainingDays / periodDays.toDouble()).coerceIn(0.0, 1.0)
            }
            weightedCapital += flowArs * weight
        }
        for (flow in manualFlows) {
            val remainingDays = ChronoUnit.DAYS.between(flow.date, periodEnd).coerceAtLeast(0L).toDouble()
            val weight = if (flow.date == periodStart) {
                1.0
            } else {
                (remainingDays / periodDays.toDouble()).coerceIn(0.0, 1.0)
            }
            weightedCapital += flow.costArsCents.toDouble() * weight
        }
        val avgCapitalArs = weightedCapital.roundToLong().coerceAtLeast(
            (totalCostArs / 2L).coerceAtLeast(1L),
        )

        val periodReturnRatio = if (avgCapitalArs > 0L) {
            totalGainArs.toDouble() / avgCapitalArs.toDouble()
        } else {
            0.0
        }
        val totalReturnPct = periodReturnRatio * 100.0

        // Guard against extreme extrapolation when the user has less than ~15 days of data.
        val monthsForAverage = if (periodDays >= 15) periodMonths else 1.0
        val monthlyAvgGainArs = (totalGainArs / monthsForAverage).roundToLong()
        val monthlyAvgGainUsd = arsToUsdCents(monthlyAvgGainArs, mepRate)

        val monthlyAvgReturnPct = if (periodMonths >= 0.5 && (1.0 + periodReturnRatio) > 0.0) {
            ((1.0 + periodReturnRatio).pow(1.0 / periodMonths) - 1.0) * 100.0
        } else {
            totalReturnPct
        }
        val annualizedReturnPct = if ((1.0 + monthlyAvgReturnPct / 100.0) > 0.0) {
            ((1.0 + monthlyAvgReturnPct / 100.0).pow(12.0) - 1.0) * 100.0
        } else {
            0.0
        }

        return PortfolioStats(
            periodStart = periodStart,
            periodEnd = periodEnd,
            periodDays = periodDays,
            periodMonths = periodMonths,
            totalGainArsCents = totalGainArs,
            totalGainUsdCents = totalGainUsd,
            unrealizedGainArsCents = totalUnrealizedArs,
            realizedGainArsCents = realizedArs,
            dividendsUsdCents = derived.totalDividendsUsdCents,
            netInvestedArsCents = netInvestedArs,
            averageCapitalArsCents = avgCapitalArs,
            totalReturnPercent = totalReturnPct,
            monthlyAverageGainArsCents = monthlyAvgGainArs,
            monthlyAverageGainUsdCents = monthlyAvgGainUsd,
            monthlyAverageReturnPercent = monthlyAvgReturnPct,
            annualizedReturnPercent = annualizedReturnPct,
            totalBuysArsCents = totalBuysIncludingManual,
            totalSellsArsCents = totalSellsArs,
            movementCount = movements.size,
            closedPositions = derived.closedPositions,
        )
    }

    private fun toArsCents(cents: Long, currency: CurrencyCode, mep: Double): Long =
        if (currency == CurrencyCode.USD) (cents * mep).roundToLong() else cents

    private fun toUsdCents(cents: Long, currency: CurrencyCode, mep: Double): Long =
        if (currency == CurrencyCode.USD) cents else arsToUsdCents(cents, mep)

    private fun arsToUsdCents(arsCents: Long, mep: Double): Long =
        if (mep > 0.0) (arsCents / mep).roundToLong() else 0L

    /**
     * Filters out 1-day off-hours scraping anomalies while handling confirmed splits.
     */
    fun sanitizeQuoteSeries(series: List<InstrumentQuote>): List<InstrumentQuote> {
        val sorted = series.filter { it.price > 0.0 }.sortedBy { it.date }
        if (sorted.size < 2) return sorted
        val result = mutableListOf<InstrumentQuote>()
        for (i in sorted.indices) {
            val point = sorted[i]
            val prev = result.lastOrNull()
            if (prev == null || isPlausiblePriceJump(point.price, prev.price)) {
                result += point
            } else {
                val next = sorted.getOrNull(i + 1)
                if (next != null && isPlausiblePriceJump(next.price, point.price)) {
                    result.clear()
                    result += point
                }
            }
        }
        return result
    }

    private fun isPlausiblePriceJump(candidate: Double, reference: Double): Boolean {
        if (candidate <= 0.0 || reference <= 0.0) return false
        val ratio = candidate / reference
        return ratio in 0.45..2.20
    }

    /**
     * Computes annualized average TNA (%) over the last ~7 calendar days of a sanitized
     * quote series: `((latest / ref) - 1) * (365 / days) * 100`.
     *
     * Picks the quote on or immediately before `latestDate - 7 days` (handling weekends/holidays),
     * falling back to the earliest available quote within the last 7 days if history is shorter.
     * Returns `null` if fewer than 2 points exist or the closest reference is older than 21 days.
     */
    internal fun calculateTna7d(sanitizedSeries: List<InstrumentQuote>): Pair<Double, Int>? {
        if (sanitizedSeries.size < 2) return null
        val latest = sanitizedSeries.last()
        if (latest.price <= 0.0) return null

        val targetDate = latest.date.minusDays(7)
        val reference = sanitizedSeries.lastOrNull { !it.date.isAfter(targetDate) }
            ?: sanitizedSeries.firstOrNull { it.date.isBefore(latest.date) }
            ?: return null

        if (reference.price <= 0.0) return null
        val days = ChronoUnit.DAYS.between(reference.date, latest.date).toInt()
        if (days <= 0 || days > 21) return null

        val directReturn = (latest.price / reference.price) - 1.0
        val tnaPercent = directReturn * (365.0 / days.toDouble()) * 100.0
        return tnaPercent to days
    }
}
