package com.smartinvest.domain.engine

import com.smartinvest.domain.model.OfficialDollarPoint
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import kotlin.math.abs

/** Aggregation window of the dollar seasonality study. */
enum class SeasonalityPeriod(val label: String) {
    MONTH("Mes"),
    WEEK("Semana"),
}

enum class SeasonalityBias(val label: String, val detail: String) {
    BUY(
        "Comprar",
        "Históricamente el dólar subió menos que el promedio en este período: suele ser relativamente más barato.",
    ),
    NEUTRAL(
        "Neutral",
        "La variación histórica de este período está en línea con el promedio.",
    ),
    SELL(
        "Vender",
        "Históricamente el dólar subió más que el promedio en este período: suele estar relativamente más caro.",
    ),
}

data class SeasonalityBucketStat(
    /** 1..12 for months, 1..53 for ISO weeks. */
    val index: Int,
    val label: String,
    val sampleCount: Int,
    val averageChangePercent: Double,
    val medianChangePercent: Double,
    val positiveSharePercent: Double,
    val bestChangePercent: Double,
    val worstChangePercent: Double,
    val bias: SeasonalityBias,
)

data class DollarSeasonalityReport(
    val period: SeasonalityPeriod,
    val years: Int,
    val fromDate: LocalDate,
    val toDate: LocalDate,
    val pointsUsed: Int,
    val observations: Int,
    val overallAverageChangePercent: Double,
    val currentIndex: Int,
    val currentLabel: String,
    /** Variation of the ongoing month / week, when there is a previous close. */
    val currentChangePercent: Double?,
    val currentStat: SeasonalityBucketStat?,
    val stats: List<SeasonalityBucketStat>,
    val bestBuy: SeasonalityBucketStat?,
    val bestSell: SeasonalityBucketStat?,
)

/**
 * Historical seasonality of the dollar: how much it changed, on average, in each
 * calendar month or ISO week of the last N years.
 *
 * This is an orientative statistic, not a forecast. For the official dollar, the
 * "buy" months are those with below-average crawling-peg devaluation; for
 * blue/MEP, they are the months where the dollar historically fell or rose less.
 */
object DollarSeasonalityEngine {

    private val monthLabels = listOf(
        "Ene", "Feb", "Mar", "Abr", "May", "Jun",
        "Jul", "Ago", "Sep", "Oct", "Nov", "Dic",
    )
    private val weekFields: WeekFields = WeekFields.ISO

    fun analyze(
        points: List<OfficialDollarPoint>,
        period: SeasonalityPeriod,
        years: Int = 3,
        today: LocalDate = LocalDate.now(),
    ): DollarSeasonalityReport? {
        val safeYears = years.coerceIn(1, 15)
        val from = today.minusYears(safeYears.toLong())
        val clean = points
            .filter { it.sell > 0.0 && !it.date.isAfter(today) && !it.date.isBefore(from) }
            .sortedBy { it.date }
        if (clean.size < 3) return null

        val changes = when (period) {
            SeasonalityPeriod.MONTH -> monthlyChanges(clean, today)
            SeasonalityPeriod.WEEK -> weeklyChanges(clean, today)
        }
        if (changes.isEmpty()) return null

        val overall = changes.map { it.changePercent }.average()
        val tolerance = maxOf(0.05, abs(overall) * 0.25)

        val stats = when (period) {
            SeasonalityPeriod.MONTH -> (1..12).mapNotNull { month ->
                val values = changes.filter { it.index == month }.map { it.changePercent }
                if (values.isEmpty()) {
                    null
                } else {
                    stat(
                        index = month,
                        label = monthLabels[month - 1],
                        values = values,
                        overall = overall,
                        tolerance = tolerance,
                    )
                }
            }
            SeasonalityPeriod.WEEK -> changes
                .groupBy { it.index }
                .toSortedMap()
                .map { (week, rows) ->
                    stat(
                        index = week,
                        label = "Sem $week",
                        values = rows.map { it.changePercent },
                        overall = overall,
                        tolerance = tolerance,
                    )
                }
        }

        val currentIndex = when (period) {
            SeasonalityPeriod.MONTH -> today.monthValue
            SeasonalityPeriod.WEEK -> today.get(weekFields.weekOfWeekBasedYear())
        }
        val currentLabel = when (period) {
            SeasonalityPeriod.MONTH -> monthLabels[today.monthValue - 1]
            SeasonalityPeriod.WEEK -> "Semana $currentIndex"
        }
        val currentChange = currentChange(period, clean, today)

        return DollarSeasonalityReport(
            period = period,
            years = safeYears,
            fromDate = clean.first().date,
            toDate = clean.last().date,
            pointsUsed = clean.size,
            observations = changes.size,
            overallAverageChangePercent = overall,
            currentIndex = currentIndex,
            currentLabel = currentLabel,
            currentChangePercent = currentChange,
            currentStat = stats.firstOrNull { it.index == currentIndex },
            stats = stats,
            bestBuy = stats.minByOrNull { it.averageChangePercent },
            bestSell = stats.maxByOrNull { it.averageChangePercent },
        )
    }

    private data class PeriodChange(
        val index: Int,
        val date: LocalDate,
        val changePercent: Double,
    )

    private fun monthlyChanges(points: List<OfficialDollarPoint>, today: LocalDate): List<PeriodChange> {
        val currentMonth = YearMonth.from(today)
        val closes = points
            .groupBy { YearMonth.from(it.date) }
            .mapValues { (_, rows) -> rows.maxBy { it.date } }
            .toSortedMap()
        val changes = mutableListOf<PeriodChange>()
        var previous: Map.Entry<YearMonth, OfficialDollarPoint>? = null
        for (entry in closes) {
            val prior = previous
            if (prior != null && prior.key.plusMonths(1) == entry.key && entry.key != currentMonth) {
                val change = (entry.value.sell / prior.value.sell - 1.0) * 100.0
                changes += PeriodChange(entry.key.monthValue, entry.value.date, change)
            }
            previous = entry
        }
        return changes
    }

    private fun weeklyChanges(points: List<OfficialDollarPoint>, today: LocalDate): List<PeriodChange> {
        val currentWeek = weekKey(today)
        val closes = points
            .groupBy { weekKey(it.date) }
            .mapValues { (_, rows) -> rows.maxBy { it.date } }
            .toSortedMap(compareBy({ it.year }, { it.week }))
        val changes = mutableListOf<PeriodChange>()
        var previous: Map.Entry<WeekKey, OfficialDollarPoint>? = null
        for (entry in closes) {
            val prior = previous
            if (prior != null && entry.key != currentWeek) {
                val gap = ChronoUnit.DAYS.between(prior.value.date, entry.value.date)
                if (gap in 1..10) {
                    val change = (entry.value.sell / prior.value.sell - 1.0) * 100.0
                    changes += PeriodChange(entry.key.week, entry.value.date, change)
                }
            }
            previous = entry
        }
        return changes
    }

    private fun currentChange(
        period: SeasonalityPeriod,
        points: List<OfficialDollarPoint>,
        today: LocalDate,
    ): Double? {
        val last = points.lastOrNull { !it.date.isAfter(today) } ?: return null
        return when (period) {
            SeasonalityPeriod.MONTH -> {
                val currentMonth = YearMonth.from(today)
                val previous = points
                    .filter { YearMonth.from(it.date).isBefore(currentMonth) }
                    .maxByOrNull { it.date }
                    ?: return null
                if (previous.sell <= 0.0) null else (last.sell / previous.sell - 1.0) * 100.0
            }
            SeasonalityPeriod.WEEK -> {
                val currentWeek = weekKey(today)
                val previous = points
                    .filter { weekKey(it.date).let { key -> key.year < currentWeek.year || (key.year == currentWeek.year && key.week < currentWeek.week) } }
                    .maxByOrNull { it.date }
                    ?: return null
                val gap = ChronoUnit.DAYS.between(previous.date, last.date)
                if (previous.sell <= 0.0 || gap !in 1..10) null else (last.sell / previous.sell - 1.0) * 100.0
            }
        }
    }

    private fun stat(
        index: Int,
        label: String,
        values: List<Double>,
        overall: Double,
        tolerance: Double,
    ): SeasonalityBucketStat {
        val sorted = values.sorted()
        val median = if (sorted.size % 2 == 1) {
            sorted[sorted.size / 2]
        } else {
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        }
        val average = values.average()
        val delta = average - overall
        val bias = when {
            delta <= -tolerance -> SeasonalityBias.BUY
            delta >= tolerance -> SeasonalityBias.SELL
            else -> SeasonalityBias.NEUTRAL
        }
        return SeasonalityBucketStat(
            index = index,
            label = label,
            sampleCount = values.size,
            averageChangePercent = average,
            medianChangePercent = median,
            positiveSharePercent = values.count { it > 0.0 } * 100.0 / values.size,
            bestChangePercent = sorted.last(),
            worstChangePercent = sorted.first(),
            bias = bias,
        )
    }

    private data class WeekKey(val year: Int, val week: Int)

    private fun weekKey(date: LocalDate): WeekKey =
        WeekKey(
            year = date.get(weekFields.weekBasedYear()),
            week = date.get(weekFields.weekOfWeekBasedYear()),
        )
}
