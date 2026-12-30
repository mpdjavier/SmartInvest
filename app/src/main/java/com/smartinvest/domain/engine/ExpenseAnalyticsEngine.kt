package com.smartinvest.domain.engine

import com.smartinvest.core.time.DateUtils
import com.smartinvest.domain.model.AppSettings
import com.smartinvest.domain.model.BankMovement
import com.smartinvest.domain.model.BankStatement
import com.smartinvest.domain.model.CalendarDayExpense
import com.smartinvest.domain.model.CalendarExpenseItem
import com.smartinvest.domain.model.CategoryExpenseStat
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.ExpenseAnalytics
import com.smartinvest.domain.model.ExpenseCalendar
import com.smartinvest.domain.model.ExpenseCategory
import com.smartinvest.domain.model.MonthlyExpenseStat
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong

/**
 * Builds monthly expense statistics, the fixed-expense cushion and the projected
 * calendar from imported bank/wallet movements.
 *
 * Averages use the union of the imported statement periods (coverage days) so partial
 * months at the edges do not skew the cushion, e.g. a statement covering 27/11–24/12.
 */
object ExpenseAnalyticsEngine {

    private const val DAYS_PER_MONTH = 30.4375
    private const val MAX_BACKFILL_MONTHS = 36

    fun analyze(
        movements: List<BankMovement>,
        statements: List<BankStatement>,
        settings: AppSettings,
        calendarMonth: YearMonth,
        today: LocalDate = DateUtils.today(),
    ): ExpenseAnalytics {
        val fixedCategories = settings.fixedExpenseCategories
        val cushionMonths = settings.expenseCushionMonths.coerceIn(1, 6)
        val coverage = coverageOf(statements, movements)

        val outflow = movements.filter {
            it.currency == CurrencyCode.ARS &&
                it.amountCents < 0L &&
                it.category in ExpenseCategory.fixedCandidates
        }
        val fixedMovements = outflow.filter { it.category in fixedCategories }
        val fixedTotal = fixedMovements.sumOf { -it.amountCents }
        val totalOutflow = outflow.sumOf { -it.amountCents }

        val monthlyFixedAverage = when {
            coverage.days > 0 -> (fixedTotal.toDouble() * DAYS_PER_MONTH / coverage.days).roundToLong()
            else -> fallbackMonthlyAverage(fixedMovements)
        }
        val recommendedCushion = monthlyFixedAverage * cushionMonths

        val categoryStats = outflow
            .groupBy { it.category }
            .map { (category, items) ->
                val total = items.sumOf { -it.amountCents }
                val average = if (coverage.days > 0) {
                    (total.toDouble() * DAYS_PER_MONTH / coverage.days).roundToLong()
                } else {
                    0L
                }
                CategoryExpenseStat(
                    category = category,
                    totalCents = total,
                    monthlyAverageCents = average,
                    count = items.size,
                    sharePercent = if (totalOutflow > 0L) total * 100.0 / totalOutflow else 0.0,
                    isFixed = category in fixedCategories,
                )
            }
            .sortedByDescending { it.monthlyAverageCents }

        val monthKeys = mutableSetOf<YearMonth>()
        outflow.forEach { monthKeys += YearMonth.from(it.date) }
        if (coverage.start != null && coverage.end != null) {
            var cursor = YearMonth.from(coverage.start)
            val endMonth = YearMonth.from(coverage.end)
            var guard = 0
            while (!cursor.isAfter(endMonth) && guard < MAX_BACKFILL_MONTHS) {
                monthKeys += cursor
                cursor = cursor.plusMonths(1)
                guard++
            }
        }
        val outflowByMonth = outflow.groupBy { YearMonth.from(it.date) }
        val monthlyStats = monthKeys
            .sortedDescending()
            .map { month ->
                val items = outflowByMonth[month].orEmpty()
                val byCategory = items
                    .groupBy { it.category }
                    .mapValues { (_, list) -> list.sumOf { -it.amountCents } }
                MonthlyExpenseStat(
                    month = month,
                    fixedTotalCents = items
                        .filter { it.category in fixedCategories }
                        .sumOf { -it.amountCents },
                    totalOutflowCents = items.sumOf { -it.amountCents },
                    movementCount = items.size,
                    byCategory = byCategory,
                )
            }

        return ExpenseAnalytics(
            totalMovements = movements.size,
            statementCount = statements.size,
            coverageDays = coverage.days,
            coverageStart = coverage.start,
            coverageEnd = coverage.end,
            fixedCategories = fixedCategories,
            fixedTotalCents = fixedTotal,
            monthlyFixedAverageCents = monthlyFixedAverage,
            cushionMonths = cushionMonths,
            recommendedCushionCents = recommendedCushion,
            categoryStats = categoryStats,
            monthlyStats = monthlyStats,
            calendar = buildCalendar(movements, fixedCategories, calendarMonth, today),
        )
    }

    /**
     * Projects the next month expenses by copying the latest prior month that has
     * fixed-expense movements onto the target month day by day (clamping day 31).
     */
    fun buildCalendar(
        movements: List<BankMovement>,
        fixedCategories: Set<ExpenseCategory>,
        targetMonth: YearMonth,
        today: LocalDate = DateUtils.today(),
    ): ExpenseCalendar {
        val earliestMonth = targetMonth.minusMonths(12)
        val priorFixed = movements.filter {
            it.currency == CurrencyCode.ARS &&
                it.amountCents < 0L &&
                it.category in fixedCategories &&
                YearMonth.from(it.date).isBefore(targetMonth) &&
                !YearMonth.from(it.date).isBefore(earliestMonth)
        }
        val basisMonth = priorFixed.map { YearMonth.from(it.date) }.maxOrNull()
        val emptyDays = (1..targetMonth.lengthOfMonth()).map { day ->
            CalendarDayExpense(date = targetMonth.atDay(day), amountCents = 0L, items = emptyList())
        }
        if (basisMonth == null) {
            return ExpenseCalendar(
                month = targetMonth,
                basisMonth = null,
                days = emptyDays,
                totalCents = 0L,
            )
        }

        val itemsByTargetDay = mutableMapOf<Int, MutableList<CalendarExpenseItem>>()
        priorFixed
            .filter { YearMonth.from(it.date) == basisMonth }
            .forEach { movement ->
                val targetDay = minOf(movement.date.dayOfMonth, targetMonth.lengthOfMonth())
                val bucket = itemsByTargetDay.getOrPut(targetDay) { mutableListOf() }
                bucket += CalendarExpenseItem(
                    description = movement.description,
                    detail = movement.detail,
                    category = movement.category,
                    amountCents = -movement.amountCents,
                    source = movement.source,
                )
            }

        val days = (1..targetMonth.lengthOfMonth()).map { day ->
            val items = itemsByTargetDay[day].orEmpty().sortedByDescending { it.amountCents }
            CalendarDayExpense(
                date = targetMonth.atDay(day),
                amountCents = items.sumOf { it.amountCents },
                items = items,
            )
        }
        return ExpenseCalendar(
            month = targetMonth,
            basisMonth = basisMonth,
            days = days,
            totalCents = days.sumOf { it.amountCents },
        )
    }

    private fun fallbackMonthlyAverage(fixedMovements: List<BankMovement>): Long {
        if (fixedMovements.isEmpty()) return 0L
        val distinctMonths = fixedMovements.map { YearMonth.from(it.date) }.distinct().size.coerceAtLeast(1)
        val total = fixedMovements.sumOf { -it.amountCents }
        return (total.toDouble() / distinctMonths).roundToLong()
    }

    private data class Coverage(
        val days: Int,
        val start: LocalDate?,
        val end: LocalDate?,
    )

    private fun coverageOf(
        statements: List<BankStatement>,
        movements: List<BankMovement>,
    ): Coverage {
        val intervals = statements
            .mapNotNull { statement ->
                if (statement.periodEnd.isBefore(statement.periodStart)) {
                    null
                } else {
                    statement.periodStart to statement.periodEnd
                }
            }
            .sortedBy { it.first }

        if (intervals.isEmpty()) {
            val dates = movements.map { it.date }
            if (dates.isEmpty()) return Coverage(0, null, null)
            val start = dates.min()
            val end = dates.max()
            val days = (ChronoUnit.DAYS.between(start, end) + 1L).toInt().coerceAtLeast(1)
            return Coverage(days, start, end)
        }

        val merged = mutableListOf<Pair<LocalDate, LocalDate>>()
        intervals.forEach { interval ->
            val last = merged.lastOrNull()
            if (last != null && !interval.first.isAfter(last.second.plusDays(1))) {
                if (interval.second.isAfter(last.second)) {
                    merged[merged.lastIndex] = last.first to interval.second
                }
            } else {
                merged += interval
            }
        }
        val days = merged.sumOf { (start, end) ->
            (ChronoUnit.DAYS.between(start, end) + 1L).toInt()
        }
        return Coverage(
            days = days,
            start = merged.first().first,
            end = merged.last().second,
        )
    }
}
