package com.smartinvest.domain.model

import java.text.Normalizer
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.roundToInt

/** Inclusive month range used by the expense search and the reports. */
data class YearMonthRange(
    val from: YearMonth,
    val to: YearMonth,
) {
    fun contains(month: YearMonth): Boolean = !month.isBefore(from) && !month.isAfter(to)

    companion object {
        val ALL: YearMonthRange = YearMonthRange(YearMonth.of(1970, 1), YearMonth.of(2200, 12))
    }
}

/** Quick period presets shared by the search screen and the reports. */
enum class ExpensePeriod(val label: String, val fileSlug: String) {
    CURRENT_MONTH("Este mes", "mes-actual"),
    LAST_3_MONTHS("Últimos 3 meses", "ultimos-3-meses"),
    CURRENT_YEAR("Este año", "anio-actual"),
    ALL("Todo el historial", "historial");

    fun range(today: YearMonth = YearMonth.now()): YearMonthRange = when (this) {
        CURRENT_MONTH -> YearMonthRange(today, today)
        LAST_3_MONTHS -> YearMonthRange(today.minusMonths(2), today)
        CURRENT_YEAR -> YearMonthRange(YearMonth.of(today.year, 1), YearMonth.of(today.year, 12))
        ALL -> YearMonthRange.ALL
    }
}

/**
 * A single expense as it impacts one month.
 *
 * Cash-like expenses appear once, in their own month. Credit purchases appear once
 * per installment, with [month] set to the installment due month and [impactCents]
 * to the installment amount. [totalCents] is always the full purchase.
 */
data class ExpenseRecord(
    val expenseId: Long,
    val installmentId: Long? = null,
    val description: String,
    val notes: String = "",
    val date: LocalDate,
    val month: YearMonth,
    val totalCents: Long,
    val impactCents: Long,
    val categoryId: Long,
    val paidByMemberId: Long,
    val paymentMethod: ExpensePaymentMethod,
    val creditCardId: Long? = null,
    val installmentNumber: Int? = null,
    val installmentCount: Int? = null,
    val installmentPaid: Boolean? = null,
    /** Shared expenses enter the household split; personal ones are only informative. */
    val scope: ExpenseScope = ExpenseScope.SHARED,
    /** Set when the expense was configured to repeat (payment agenda). */
    val isRecurring: Boolean = false,
    /** Months between occurrences for a recurring expense (1 = monthly). */
    val recurrenceMonths: Int = 1,
) {
    val isInstallment: Boolean get() = installmentNumber != null

    val installmentLabel: String?
        get() = if (installmentNumber != null && installmentCount != null) {
            "Cuota $installmentNumber/$installmentCount"
        } else {
            null
        }
}

/**
 * Filters applied to [ExpenseRecord]s.
 *
 * Empty ids (null) mean "no filter". The free-text query matches description, notes,
 * category, member, card and payment method, ignoring case and accents.
 */
data class ExpenseFilter(
    val query: String = "",
    val categoryId: Long? = null,
    val paymentMethod: ExpensePaymentMethod? = null,
    val memberId: Long? = null,
    val period: ExpensePeriod = ExpensePeriod.CURRENT_MONTH,
) {
    val hasActiveFilters: Boolean
        get() = query.isNotBlank() || categoryId != null ||
            paymentMethod != null || memberId != null

    fun matches(
        record: ExpenseRecord,
        categoryName: String,
        memberName: String,
        cardName: String?,
    ): Boolean {
        if (categoryId != null && record.categoryId != categoryId) return false
        if (paymentMethod != null && record.paymentMethod != paymentMethod) return false
        if (memberId != null && record.paidByMemberId != memberId) return false
        val term = query.normalized()
        if (term.isEmpty()) return true
        val haystack = buildString {
            append(record.description)
            append(' ')
            append(record.notes)
            append(' ')
            append(record.installmentLabel.orEmpty())
            append(' ')
            append(categoryName)
            append(' ')
            append(memberName)
            append(' ')
            append(cardName.orEmpty())
            append(' ')
            append(record.paymentMethod.label)
            append(' ')
            append(record.scope.label)
        }.normalized()
        return haystack.contains(term)
    }
}

/** One aggregated slice (category, payment method or member). */
data class ExpenseBucket(
    val key: String,
    val label: String,
    val totalCents: Long,
    val count: Int,
) {
    fun shareOf(total: Long): Double =
        if (total <= 0L) 0.0 else totalCents.toDouble() * 100.0 / total.toDouble()
}

data class ExpenseMonthBucket(
    val month: YearMonth,
    val totalCents: Long,
    val count: Int,
)

/**
 * Month-to-month evolution with the gaps between the first and last month
 * filled with zeroes, so a missing month does not distort the trend.
 */
data class ExpenseTrend(
    /** Chronological, one entry per month in the period. */
    val points: List<ExpenseMonthBucket> = emptyList(),
    val averageCents: Long = 0L,
    val previousCents: Long = 0L,
    val lastCents: Long = 0L,
    val changeCents: Long = 0L,
    /** Null when the previous month had no expenses, so a percentage is undefined. */
    val changePercent: Double? = null,
    val peak: ExpenseMonthBucket? = null,
    val lowest: ExpenseMonthBucket? = null,
) {
    val hasComparison: Boolean get() = points.size > 1
    val isIncrease: Boolean get() = changeCents > 0L
}

/**
 * A description that keeps coming back month after month. It is inferred from the
 * history (same normalized description in several months), unless the user already
 * flagged the expense as recurring.
 *
 * Amounts are per active month: a description paid twice in one month contributes
 * its monthly total, so the estimate is not inflated by an extra purchase.
 */
data class RecurringExpense(
    val key: String,
    val description: String,
    val categoryId: Long,
    val categoryLabel: String,
    val occurrences: Int,
    val monthsSeen: Int,
    /** Average occurrences per active month: 2.0 for a payment split in two. */
    val occurrencesPerMonth: Double,
    val spanMonths: Int,
    val totalCents: Long,
    val averageCents: Long,
    /** Average per month normalized by the cadence (quarterly = average / 3). */
    val monthlyEquivalentCents: Long,
    val minMonthCents: Long,
    val maxMonthCents: Long,
    val lastDate: LocalDate,
    val lastMonth: YearMonth,
    val lastExpenseId: Long,
    val expectedDay: Int,
    val nextExpectedDate: LocalDate,
    val cadenceMonths: Int,
    val isVariable: Boolean,
    val isMarkedRecurring: Boolean,
) {
    val cadenceLabel: String
        get() = when (cadenceMonths) {
            1 -> "Mensual"
            2 -> "Bimestral"
            3 -> "Trimestral"
            4 -> "Cuatrimestral"
            6 -> "Semestral"
            12 -> "Anual"
            else -> "Cada $cadenceMonths meses"
        }

    /** "2 por mes" for split payments, otherwise the regular cadence. */
    val frequencyLabel: String
        get() = if (occurrencesPerMonth >= 1.75) {
            "${occurrencesPerMonth.roundToInt()} por mes"
        } else {
            cadenceLabel
        }

    val coverageLabel: String
        get() = when {
            spanMonths <= 1 -> "1 mes"
            monthsSeen == spanMonths -> "$monthsSeen meses seguidos"
            else -> "$monthsSeen de $spanMonths meses"
        }
}

/**
 * How much money is needed for one week of expenses.
 *
 * A month has 52 / 12 = 4.333 weeks, so every monthly amount is divided by that
 * factor. Using 4 weeks would overstate the weekly budget by about 8%.
 *
 * - [averageCents]: the period average per month, split per week.
 * - [medianCents]: the median month per week; a typical week, not distorted by a spike.
 * - [fixedCents]: recurring commitment per week.
 * - [variableCents]: the rest of the average per week.
 * - [peakCents]: the highest month per week, useful as a worst-case reference.
 * - [recommendedCents]: average plus [bufferPercent], rounded up to the nearest
 *   1,000 pesos so the number is easy to keep in cash.
 */
data class WeeklyLiquidity(
    val averageCents: Long = 0L,
    val medianCents: Long = 0L,
    val fixedCents: Long = 0L,
    val variableCents: Long = 0L,
    val peakCents: Long = 0L,
    val bufferCents: Long = 0L,
    val recommendedCents: Long = 0L,
    val bufferPercent: Double = DEFAULT_BUFFER_PERCENT,
) {
    val hasData: Boolean get() = averageCents > 0L || medianCents > 0L

    companion object {
        /** 52 weeks / 12 months. */
        const val WEEKS_PER_MONTH: Double = 52.0 / 12.0
        const val DEFAULT_BUFFER_PERCENT: Double = 10.0
    }
}

/**
 * Compares the cash available in wallets with the weekly expense need.
 * A coverage of 1 means the available money pays for exactly one recommended week.
 */
data class WeeklyCoverage(
    val availableCents: Long = 0L,
    val weeklyCents: Long = 0L,
    val weeksCovered: Double = 0.0,
    val shortfallCents: Long = 0L,
) {
    val hasWeeklyNeed: Boolean get() = weeklyCents > 0L
    val isCovered: Boolean get() = hasWeeklyNeed && availableCents >= weeklyCents
    /** True when the available cash covers at least a full average month. */
    val coversMonth: Boolean get() = weeksCovered >= WeeklyLiquidity.WEEKS_PER_MONTH
}

/**
 * Ready-to-render summary of the expenses in a period.
 * All amounts are already the monthly impact (installments use the installment value).
 */
data class ExpenseReport(
    val totalCents: Long = 0L,
    val count: Int = 0,
    val monthsConsidered: Int = 0,
    val averagePerMonthCents: Long = 0L,
    val medianMonthCents: Long = 0L,
    val averageTicketCents: Long = 0L,

    val directCents: Long = 0L,
    val installmentCents: Long = 0L,
    val installmentCount: Int = 0,
    /** Totals by scope: shared expenses are the ones split with the household. */
    val sharedCents: Long = 0L,
    val ownCents: Long = 0L,
    val otherCents: Long = 0L,
    val largest: ExpenseRecord? = null,
    val byCategory: List<ExpenseBucket> = emptyList(),
    val byPaymentMethod: List<ExpenseBucket> = emptyList(),
    val byMember: List<ExpenseBucket> = emptyList(),
    val monthly: List<ExpenseMonthBucket> = emptyList(),
    val trend: ExpenseTrend = ExpenseTrend(),
    /** Recurring expenses detected over the whole history (independent of the period). */
    val recurring: List<RecurringExpense> = emptyList(),
    /** Sum of every recurring expense normalized to a monthly value. */
    val recurringMonthlyCents: Long = 0L,
    /** Weekly split of the monthly figures, ready to display. */
    val weekly: WeeklyLiquidity = WeeklyLiquidity(),
    val topExpenses: List<ExpenseRecord> = emptyList(),
) {
    val isEmpty: Boolean get() = count == 0
}

private val accentMarks = Regex("\\p{M}+")

private fun String.normalized(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD)
        .replace(accentMarks, "")
        .lowercase(Locale.ROOT)
        .trim()
