package com.smartinvest.domain.engine

import com.smartinvest.domain.model.AssetType
import com.smartinvest.domain.model.BrokerOperation
import com.smartinvest.domain.model.ClosedPositionSummary
import com.smartinvest.domain.model.Holding
import com.smartinvest.domain.model.HoldingCatalog
import com.smartinvest.domain.model.InstrumentQuote
import com.smartinvest.domain.model.StoredBrokerMovement
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToLong

data class DerivedPortfolio(
    val holdings: List<Holding>,
    val closedPositions: List<ClosedPositionSummary>,
    val totalRealizedGainCents: Long,
    val totalDividendsUsdCents: Long,
)

/**
 * Purely derives current holdings, weighted-average cost (PPP), and realized gains
 * from stored broker movements and optional historical quotes.
 */
object HoldingsEngine {

    fun derive(
        movements: List<StoredBrokerMovement>,
        allQuotes: List<InstrumentQuote> = emptyList(),
    ): DerivedPortfolio {
        if (movements.isEmpty()) {
            return DerivedPortfolio(
                holdings = emptyList(),
                closedPositions = emptyList(),
                totalRealizedGainCents = 0L,
                totalDividendsUsdCents = 0L,
            )
        }

        val quotesByMarketKey = allQuotes.groupBy { it.marketKey }
        val activeHoldings = mutableListOf<Holding>()
        val closedPositions = mutableListOf<ClosedPositionSummary>()
        var totalRealizedGain = 0L
        var totalDividendsUsd = 0L

        val grouped = movements.groupBy { mov ->
            HoldingCatalog.resolveSymbol(mov.symbol, mov.speciesName)
        }

        grouped.forEach { (symbol, rawGroup) ->
            val sorted = rawGroup.sortedWith(
                compareBy<StoredBrokerMovement>(
                    { it.date },
                    { operationSortOrder(it.operationCode) },
                    { it.id },
                ),
            )
            val representativeSpecies = sorted.lastOrNull { it.speciesName.isNotBlank() }?.speciesName.orEmpty()
            val descriptor = HoldingCatalog.resolveDescriptor(
                rawSymbol = symbol,
                speciesName = representativeSpecies,
                fallbackCurrency = sorted.first().currency,
            )
            val brokerLabel = sorted
                .groupingBy { it.source.ifBlank { "Broker" } }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key
                .orEmpty()

            val knownPrices = buildPriceSeries(
                marketQuotes = quotesByMarketKey[descriptor.marketKey].orEmpty(),
                movements = sorted,
            )

            var runningQty = 0.0
            var runningCostCents = 0L
            var realizedGainCents = 0L
            var dividendsUsdCents = 0L
            var quantityEstimated = false
            var lastClosedDate: LocalDate? = null

            for (mov in sorted) {
                if (descriptor.assetType == AssetType.CASH_USD) {
                    val qty = mov.quantity ?: (mov.signedAmountCents / 100.0)
                    if (BrokerOperation.isDividendOrCoupon(mov.operationCode)) {
                        runningQty += abs(qty)
                        dividendsUsdCents += abs(mov.signedAmountCents)
                    } else if (mov.signedAmountCents >= 0L) {
                        runningQty += abs(qty)
                        runningCostCents += abs(mov.signedAmountCents)
                    } else {
                        val withdrawn = abs(qty)
                        val costReduction = if (runningQty > 1e-6) {
                            (runningCostCents * min(withdrawn / runningQty, 1.0)).roundToLong()
                        } else {
                            0L
                        }
                        runningQty = (runningQty - withdrawn).coerceAtLeast(0.0)
                        runningCostCents = (runningCostCents - costReduction).coerceAtLeast(0L)
                    }
                    continue
                }

                // Skip standalone non-cash-USD dividend/coupon fee rows if any exist.
                if (BrokerOperation.isDividendOrCoupon(mov.operationCode)) {
                    continue
                }

                val isBuyLike = when {
                    BrokerOperation.isBuyLike(mov.operationCode) -> true
                    BrokerOperation.isSellLike(mov.operationCode) -> false
                    else -> mov.signedAmountCents >= 0L
                }

                val explicitQty = mov.quantity?.takeIf { abs(it) > 1e-6 }?.let { abs(it) }
                val effectiveQty: Double? = if (explicitQty != null) {
                    explicitQty
                } else {
                    val estPrice = mov.price?.takeIf { it > 0.0 } ?: interpolatePrice(knownPrices, mov.date)
                    if (estPrice != null && estPrice > 0.0 && mov.signedAmountCents != 0L) {
                        quantityEstimated = true
                        (abs(mov.signedAmountCents) / 100.0) * descriptor.quoteUnit.factor / estPrice
                    } else {
                        null
                    }
                }

                if (isBuyLike) {
                    val cost = abs(mov.signedAmountCents)
                    if (effectiveQty != null) {
                        runningQty += effectiveQty
                    }
                    runningCostCents += cost
                } else {
                    val proceeds = abs(mov.signedAmountCents)
                    if (effectiveQty != null && runningQty > 1e-4) {
                        val soldQty = min(effectiveQty, runningQty)
                        val fraction = (soldQty / runningQty).coerceIn(0.0, 1.0)
                        val costOfSold = (runningCostCents.toDouble() * fraction).roundToLong()
                        realizedGainCents += proceeds - costOfSold
                        runningQty -= soldQty
                        runningCostCents = (runningCostCents - costOfSold).coerceAtLeast(0L)
                        if (runningQty <= 1e-4) {
                            runningQty = 0.0
                            runningCostCents = 0L
                            lastClosedDate = mov.date
                        }
                    } else if (effectiveQty == null && runningCostCents > 0L) {
                        // No price/quantity available anywhere: reduce net cost directly.
                        runningCostCents = (runningCostCents - proceeds).coerceAtLeast(0L)
                    }
                }
            }

            totalRealizedGain += realizedGainCents
            totalDividendsUsd += dividendsUsdCents

            val latestTradePrice = sorted
                .filter { it.price != null && it.price > 0.0 }
                .maxByOrNull { it.date }

            val isOpen = runningQty > 1e-4 || (runningQty == 0.0 && runningCostCents > 0L && knownPrices.isEmpty())
            if (isOpen) {
                activeHoldings += Holding(
                    symbol = descriptor.symbol,
                    name = descriptor.name,
                    assetType = descriptor.assetType,
                    currency = descriptor.currency,
                    quantity = runningQty,
                    quantityEstimated = quantityEstimated,
                    costCents = runningCostCents,
                    realizedGainCents = realizedGainCents,
                    dividendsUsdCents = dividendsUsdCents,
                    marketKey = descriptor.marketKey,
                    source = descriptor.source,
                    quoteUnit = descriptor.quoteUnit,
                    brokerLabel = brokerLabel,
                    lastMovementDate = sorted.last().date,
                    movementCount = sorted.size,
                    fallbackPrice = latestTradePrice?.price,
                    fallbackPriceDate = latestTradePrice?.date,
                    maturityDate = descriptor.maturityDate,
                )
            } else if (realizedGainCents != 0L && lastClosedDate != null) {
                closedPositions += ClosedPositionSummary(
                    symbol = descriptor.symbol,
                    name = descriptor.name,
                    brokerLabel = brokerLabel,
                    realizedGainArsCents = realizedGainCents,
                    closedDate = lastClosedDate,
                )
            }
        }

        return DerivedPortfolio(
            holdings = activeHoldings.sortedBy { it.symbol },
            closedPositions = closedPositions.sortedByDescending { it.closedDate },
            totalRealizedGainCents = totalRealizedGain,
            totalDividendsUsdCents = totalDividendsUsd,
        )
    }

    private fun operationSortOrder(op: String): Int = when (op.uppercase()) {
        BrokerOperation.INICIO -> 0
        BrokerOperation.COMPRA, "CPRA", BrokerOperation.SSMF, "LSFW" -> 1
        BrokerOperation.DIV, BrokerOperation.RENTA -> 2
        else -> 3
    }

    internal data class DatedPrice(val date: LocalDate, val price: Double)

    private fun buildPriceSeries(
        marketQuotes: List<InstrumentQuote>,
        movements: List<StoredBrokerMovement>,
    ): List<DatedPrice> {
        val map = sortedMapOf<LocalDate, Double>()
        movements.forEach { mov ->
            val p = mov.price?.takeIf { it > 0.0 }
            if (p != null) map[mov.date] = p
        }
        // Market quotes (CAFCI / Rava) take priority over trade prices on the same day.
        marketQuotes.forEach { q ->
            if (q.price > 0.0) map[q.date] = q.price
        }
        return map.entries.map { DatedPrice(it.key, it.value) }
    }

    /**
     * Estimates the unit price on [targetDate] from known historical quotes / redemption VCPs
     * using log-linear interpolation (or gentle extrapolation when [targetDate] is slightly
     * before the first known redemption date).
     */
    internal fun interpolatePrice(series: List<DatedPrice>, targetDate: LocalDate): Double? {
        if (series.isEmpty()) return null
        series.firstOrNull { it.date == targetDate }?.let { return it.price }
        if (series.size == 1) return series.first().price

        val before = series.lastOrNull { it.date.isBefore(targetDate) }
        val after = series.firstOrNull { it.date.isAfter(targetDate) }

        if (before != null && after != null) {
            val totalDays = ChronoUnit.DAYS.between(before.date, after.date).toDouble()
            val offsetDays = ChronoUnit.DAYS.between(before.date, targetDate).toDouble()
            if (totalDays <= 0.0 || before.price <= 0.0 || after.price <= 0.0) return before.price
            val logPrice = ln(before.price) + (ln(after.price) - ln(before.price)) * (offsetDays / totalDays)
            return exp(logPrice)
        }

        if (before == null && after != null) {
            // Extrapolate backward gently using the first two points (clamped daily rate).
            val p0 = series[0]
            val p1 = series[1]
            val span = ChronoUnit.DAYS.between(p0.date, p1.date).toDouble()
            val backDays = ChronoUnit.DAYS.between(targetDate, p0.date).toDouble()
            if (span > 0.0 && backDays <= 45.0 && p0.price > 0.0 && p1.price > 0.0) {
                val dailyLogRate = (ln(p1.price) - ln(p0.price)) / span
                val clampedDaily = dailyLogRate.coerceIn(-0.015, 0.015)
                return p0.price * exp(-clampedDaily * backDays)
            }
            return p0.price
        }

        // After the last known point: use the latest known price without inventing future gains.
        return series.last().price
    }
}
