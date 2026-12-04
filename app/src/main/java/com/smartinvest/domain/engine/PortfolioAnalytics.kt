package com.smartinvest.domain.engine

import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.Holding
import com.smartinvest.domain.model.InstrumentQuote
import com.smartinvest.domain.model.PerformanceWindow
import com.smartinvest.domain.model.PortfolioAnalytics
import com.smartinvest.domain.model.PortfolioSnapshot
import com.smartinvest.domain.model.PortfolioValuation
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong

object PortfolioAnalyticsEngine {

    fun calculate(
        valuation: PortfolioValuation,
        snapshots: List<PortfolioSnapshot>,
        today: LocalDate,
        holdings: List<Holding> = emptyList(),
        quotes: List<InstrumentQuote> = emptyList(),
    ): PortfolioAnalytics {
        val merged = mergeWithReconstructedHistory(
            valuation = valuation,
            snapshots = snapshots,
            holdings = holdings,
            quotes = quotes,
            today = today,
        )
        val ordered = merged.sortedBy { it.date }
        val endValue = valuation.totalArsCents

        val week = window(
            label = "7 días",
            days = 7,
            today = today,
            endValue = endValue,
            snapshots = ordered,
        )
        val month = window(
            label = "30 días",
            days = 30,
            today = today,
            endValue = endValue,
            snapshots = ordered,
        )
        val ytd = window(
            label = "YTD",
            days = null,
            startDate = LocalDate.of(today.year, 1, 1),
            today = today,
            endValue = endValue,
            snapshots = ordered,
        )

        val baseline30 = baselineAtOrBefore(ordered, today.minusDays(30))
            ?: ordered.firstOrNull { it.date.isBefore(today) }
        val trailingGain = if (baseline30 != null) endValue - baseline30.totalArsCents else 0L
        val spanDays = baseline30?.let { ChronoUnit.DAYS.between(it.date, today).coerceAtLeast(1L) } ?: 30L
        val perDay = if (baseline30 != null) {
            (trailingGain / spanDays.toDouble()).toLong()
        } else {
            0L
        }

        return PortfolioAnalytics(
            totalArsCents = endValue,
            change7d = week,
            change30d = month,
            ytd = ytd,
            dailyInterestCents = valuation.dailyInterestCents,
            monthlyInterestCents = valuation.monthlyInterestCents,
            trailing30dGainCents = trailingGain,
            trailing30dGainPerDayCents = perDay,
            series = ordered,
        )
    }

    private fun mergeWithReconstructedHistory(
        valuation: PortfolioValuation,
        snapshots: List<PortfolioSnapshot>,
        holdings: List<Holding>,
        quotes: List<InstrumentQuote>,
        today: LocalDate,
    ): List<PortfolioSnapshot> {
        val existingByDate = snapshots.associateBy { it.date }.toMutableMap()
        if (valuation.totalArsCents > 0L) {
            existingByDate[today] = PortfolioSnapshot(
                id = existingByDate[today]?.id ?: 0L,
                date = today,
                totalArsCents = valuation.totalArsCents,
                totalUsdCents = valuation.totalUsdCents,
                arsAssetsCents = valuation.arsAssetsCents,
                usdAssetsArsCents = valuation.usdAssetsArsCents,
                dailyInterestCents = valuation.dailyInterestCents,
                createdAt = existingByDate[today]?.createdAt ?: 0L,
            )
        }
        val pastCount = existingByDate.keys.count { it.isBefore(today) }
        if (pastCount >= 30 || holdings.isEmpty()) {
            return existingByDate.values.sortedBy { it.date }
        }

        val mep = valuation.mepRate.takeIf { it > 0.0 } ?: 1_000.0
        val quotesByHolding = holdings.associate { h ->
            h.id to PortfolioValuationEngine.quotesFor(h, quotes)
        }

        val candidateDates = buildSet {
            for (d in 1..90) add(today.minusDays(d.toLong()))
            add(LocalDate.of(today.year, 1, 1))
            quotes.forEach { q -> if (!q.date.isAfter(today)) add(q.date) }
        }.sorted()

        for (date in candidateDates) {
            if (existingByDate.containsKey(date)) continue
            var arsAssets = 0L
            var usdAssetsArs = 0L
            for (h in holdings) {
                val effVal = BrokerMovementImporter.effectiveValueCentsOnDate(
                    currentValueCents = h.currentValueCents,
                    notes = h.notes,
                    date = date,
                )
                val effQty = BrokerMovementImporter.effectiveQuantityOnDate(
                    currentQuantity = h.quantity,
                    currentValueCents = h.currentValueCents,
                    notes = h.notes,
                    date = date,
                )
                val series = quotesByHolding[h.id].orEmpty()
                val quoteOnOrBefore = series.lastOrNull { !it.date.isAfter(date) }
                    ?: series.firstOrNull()
                val nativeCents = when {
                    effQty > 0.0 && quoteOnOrBefore != null && quoteOnOrBefore.price > 0.0 ->
                        h.copy(quantity = effQty).valueCentsFor(quoteOnOrBefore.price)
                    effVal > 0L && quoteOnOrBefore != null && series.isNotEmpty() -> {
                        val latestPrice = series.last().price
                        if (latestPrice > 0.0) {
                            (effVal * (quoteOnOrBefore.price / latestPrice)).roundToLong()
                        } else {
                            effVal
                        }
                    }
                    else -> effVal
                }
                if (nativeCents <= 0L) continue
                val valueArs = if (h.currency == CurrencyCode.ARS) {
                    nativeCents
                } else {
                    (nativeCents * mep).roundToLong()
                }
                if (PortfolioValuationEngine.isDollarExposure(h)) {
                    usdAssetsArs += valueArs
                } else {
                    arsAssets += valueArs
                }
            }
            val totalArs = arsAssets + usdAssetsArs
            if (totalArs > 0L) {
                existingByDate[date] = PortfolioSnapshot(
                    id = -date.toEpochDay(),
                    date = date,
                    totalArsCents = totalArs,
                    totalUsdCents = (totalArs / mep).roundToLong(),
                    arsAssetsCents = arsAssets,
                    usdAssetsArsCents = usdAssetsArs,
                    dailyInterestCents = 0L,
                    createdAt = 0L,
                )
            }
        }
        return existingByDate.values.sortedBy { it.date }
    }

    private fun window(
        label: String,
        days: Int?,
        today: LocalDate,
        endValue: Long,
        snapshots: List<PortfolioSnapshot>,
        startDate: LocalDate? = days?.let { today.minusDays(it.toLong()) },
    ): PerformanceWindow {
        val start = startDate
        val baseline = start?.let { target ->
            baselineAtOrBefore(snapshots, target)
                ?: if (days == null) {
                    snapshots.firstOrNull { it.date.year == today.year && it.date.isBefore(today) }
                } else {
                    snapshots.firstOrNull { it.date.isBefore(today) }
                }
        }
        val percent = baseline?.let { base ->
            if (base.totalArsCents > 0L) {
                (endValue - base.totalArsCents) * 100.0 / base.totalArsCents
            } else {
                null
            }
        }
        return PerformanceWindow(
            label = label,
            startDate = baseline?.date ?: start,
            startValueCents = baseline?.totalArsCents,
            endDate = today,
            endValueCents = endValue,
            percent = percent,
            gainCents = baseline?.let { endValue - it.totalArsCents },
        )
    }

    private fun baselineAtOrBefore(
        snapshots: List<PortfolioSnapshot>,
        date: LocalDate,
    ): PortfolioSnapshot? = snapshots.lastOrNull { !it.date.isAfter(date) }

    /** Last [days] snapshots for the chart, always chronological. */
    fun seriesForChart(
        snapshots: List<PortfolioSnapshot>,
        today: LocalDate,
        days: Int = 90,
    ): List<PortfolioSnapshot> {
        val from = today.minusDays(days.toLong())
        return snapshots.filter { !it.date.isBefore(from) }.sortedBy { it.date }
    }
}
