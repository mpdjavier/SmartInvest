package com.smartinvest.domain.engine

import com.smartinvest.domain.model.CreditCard
import com.smartinvest.domain.model.ExpenseBucket
import com.smartinvest.domain.model.ExpenseFilter
import com.smartinvest.domain.model.ExpenseMonthBucket
import com.smartinvest.domain.model.ExpensePaymentMethod
import com.smartinvest.domain.model.ExpenseRecord
import com.smartinvest.domain.model.ExpenseReport
import com.smartinvest.domain.model.ExpenseScope
import com.smartinvest.domain.model.ExpenseTrend
import com.smartinvest.domain.model.HouseholdCategory
import com.smartinvest.domain.model.HouseholdMember
import com.smartinvest.domain.model.RecurringExpense
import com.smartinvest.domain.model.WeeklyCoverage
import com.smartinvest.domain.model.WeeklyLiquidity
import java.text.Normalizer
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Pure aggregation for expense search and reports. No Android or database types,
 * so the numbers shown on screen and exported to CSV always come from the same rules.
 */
object ExpenseReportEngine {

    private const val FUND_BUCKET_KEY = "fund"

    /** Words that describe the transport, not the merchant, so they are ignored when grouping. */
    private val RECURRING_STOPWORDS = setOf(
        "a", "al", "de", "del", "el", "la", "las", "los", "con",
        "pago", "pagos", "servicio", "servicios", "transferencia",
        "enviada", "enviado", "recibida", "recibido", "compra",
        "debito", "automatico", "automatica", "cuota", "suscripcion",
        "qr", "tienda", "fisica", "mensual",
    )

    /** Descriptions that say nothing about the merchant, so they never become "recurring". */
    private val GENERIC_RECURRING_KEYS = setOf(
        "varios", "vario", "otro", "otros", "gasto", "gastos",
        "sin descripcion", "compra", "pago", "transferencia",
    )

    fun filter(
        records: List<ExpenseRecord>,
        filter: ExpenseFilter,
        categories: List<HouseholdCategory>,
        members: List<HouseholdMember>,
        cards: List<CreditCard>,
    ): List<ExpenseRecord> {
        if (!filter.hasActiveFilters) return records
        val categoryNames = categories.associate { it.id to "${it.emoji} ${it.name}" }
        val memberNames = members.associate { it.id to it.name }
        val cardNames = cards.associate { it.id to it.name }
        return records.filter { record ->
            filter.matches(
                record = record,
                categoryName = categoryNames[record.categoryId].orEmpty(),
                memberName = memberNames[record.paidByMemberId].orEmpty(),
                cardName = record.creditCardId?.let(cardNames::get),
            )
        }
    }

    fun build(
        records: List<ExpenseRecord>,
        categories: Map<Long, HouseholdCategory>,
        members: Map<Long, HouseholdMember>,
        /** Full history used to detect recurring expenses, even for a one-month period. */
        history: List<ExpenseRecord> = records,
        /** Safety margin added to the weekly average (0, 10 or 20 in the report UI). */
        weeklyBufferPercent: Double = WeeklyLiquidity.DEFAULT_BUFFER_PERCENT,
    ): ExpenseReport {
        if (records.isEmpty()) return ExpenseReport()

        val total = records.sumOf { it.impactCents }
        val monthBuckets = monthBuckets(records)
        val installments = records.filter { it.isInstallment }
        val direct = records.filterNot { it.isInstallment }
        val shared = records.filter { it.scope == ExpenseScope.SHARED }
        val own = records.filter { it.scope == ExpenseScope.OWN }
        val other = records.filter { it.scope == ExpenseScope.OTHER }
        val recurringExpenses = recurring(history, categories)
        val recurringMonthly = recurringExpenses.sumOf { it.monthlyEquivalentCents }
        val averagePerMonth = if (monthBuckets.isEmpty()) 0L else total / monthBuckets.size
        val medianMonth = median(monthBuckets.map { it.totalCents })

        return ExpenseReport(
            totalCents = total,
            count = records.size,
            monthsConsidered = monthBuckets.size,
            averagePerMonthCents = averagePerMonth,
            medianMonthCents = medianMonth,
            averageTicketCents = if (records.isEmpty()) 0L else total / records.size,
            directCents = direct.sumOf { it.impactCents },
            installmentCents = installments.sumOf { it.impactCents },
            installmentCount = installments.size,
            sharedCents = shared.sumOf { it.impactCents },
            ownCents = own.sumOf { it.impactCents },
            otherCents = other.sumOf { it.impactCents },
            largest = records.maxByOrNull { it.impactCents },
            byCategory = buckets(
                records = records,
                total = total,
                key = { it.categoryId.toString() },
                label = { record ->
                    categories[record.categoryId]?.let { "${it.emoji} ${it.name}" } ?: "Sin categoría"
                },
            ),
            byPaymentMethod = buckets(
                records = records,
                total = total,
                key = { it.paymentMethod.name },
                label = { it.paymentMethod.label },
            ),
            byMember = buckets(
                records = records,
                total = total,
                // Fund-covered expenses are paid by the shared pool, not by the member
                // who recorded them. Showing them separately matches the settlement.
                key = { record ->
                    if (record.paymentMethod == ExpensePaymentMethod.COMMON_FUND) {
                        FUND_BUCKET_KEY
                    } else {
                        record.paidByMemberId.toString()
                    }
                },
                label = { record ->
                    if (record.paymentMethod == ExpensePaymentMethod.COMMON_FUND) {
                        "Fondo común"
                    } else {
                        members[record.paidByMemberId]?.name ?: "Integrante eliminado"
                    }
                },
            ),
            monthly = monthBuckets,
            trend = trend(records),
            recurring = recurringExpenses,
            recurringMonthlyCents = recurringMonthly,
            weekly = weeklyLiquidity(
                averagePerMonthCents = averagePerMonth,
                medianMonthCents = medianMonth,
                recurringMonthlyCents = recurringMonthly,
                peakMonthCents = monthBuckets.maxOfOrNull { it.totalCents } ?: 0L,
                bufferPercent = weeklyBufferPercent,
            ),
            topExpenses = records
                .sortedWith(compareByDescending<ExpenseRecord> { it.impactCents }.thenByDescending { it.date })
                .distinctBy { it.expenseId }
                .take(5),
        )
    }

    fun monthBuckets(records: List<ExpenseRecord>): List<ExpenseMonthBucket> =
        records
            .groupBy { it.month }
            .map { (month, rows) ->
                ExpenseMonthBucket(
                    month = month,
                    totalCents = rows.sumOf { it.impactCents },
                    count = rows.size,
                )
            }
            .sortedByDescending { it.month }

    /**
     * Splits the monthly figures into weeks. The recommended amount adds a safety
     * margin over the average so a week with an extra bill does not break the budget.
     */
    fun weeklyLiquidity(
        averagePerMonthCents: Long,
        medianMonthCents: Long,
        recurringMonthlyCents: Long,
        peakMonthCents: Long,
        bufferPercent: Double = WeeklyLiquidity.DEFAULT_BUFFER_PERCENT,
    ): WeeklyLiquidity {
        if (averagePerMonthCents <= 0L && medianMonthCents <= 0L) return WeeklyLiquidity()

        val safeBuffer = bufferPercent.coerceIn(0.0, 100.0)
        val average = perWeek(averagePerMonthCents)
        val fixed = perWeek(recurringMonthlyCents)
        val buffer = (average * safeBuffer / 100.0).roundToLong()
        val target = average + buffer
        return WeeklyLiquidity(
            averageCents = average,
            medianCents = perWeek(medianMonthCents),
            fixedCents = fixed,
            variableCents = (average - fixed).coerceAtLeast(0L),
            peakCents = perWeek(peakMonthCents),
            bufferCents = buffer,
            recommendedCents = roundUpTo(target, roundingStep(target)),
            bufferPercent = safeBuffer,
        )
    }

    /**
     * Compares the money available in wallets with the weekly amount the household
     * needs. A zero weekly need means there is nothing to cover.
     */
    fun weeklyCoverage(availableCents: Long, weeklyCents: Long): WeeklyCoverage {
        val available = availableCents.coerceAtLeast(0L)
        if (weeklyCents <= 0L) return WeeklyCoverage(availableCents = available)
        return WeeklyCoverage(
            availableCents = available,
            weeklyCents = weeklyCents,
            weeksCovered = available.toDouble() / weeklyCents,
            shortfallCents = (weeklyCents - available).coerceAtLeast(0L),
        )
    }

    private fun perWeek(monthlyCents: Long): Long =
        if (monthlyCents <= 0L) 0L else (monthlyCents / WeeklyLiquidity.WEEKS_PER_MONTH).roundToLong()

    /** Rounds up so the recommended cash figure is a round amount without distorting small budgets. */
    private fun roundUpTo(value: Long, step: Long): Long =
        if (value <= 0L || step <= 1L) value else ((value + step - 1) / step) * step

    private fun roundingStep(cents: Long): Long = when {
        cents >= 10_000_00L -> 1_000_00L // $ 10.000 o más: múltiplos de $ 1.000
        cents >= 1_000_00L -> 100_00L // $ 1.000 o más: múltiplos de $ 100
        else -> 10_00L // múltiplos de $ 10
    }

    /**
     * Finds descriptions that repeat over the months: services, subscriptions, rent,
     * regular transfers, etc.
     *
     * Rules, tuned to be conservative:
     * - installments are ignored (a 12-installment purchase is not a recurring bill);
     * - the same normalized description must appear in at least two months;
     * - it must cover at least 60% of the months between its first and last appearance;
     * - a description with several payments per month is still recurring when it does
     *   so regularly every month (rent split in two), but not when it is a merchant
     *   visited sporadically;
     * - expenses explicitly flagged as recurring are always included, even with a
     *   single occurrence.
     */
    fun recurring(
        records: List<ExpenseRecord>,
        categories: Map<Long, HouseholdCategory> = emptyMap(),
    ): List<RecurringExpense> = records
        .asSequence()
        .filterNot { it.isInstallment }
        .mapNotNull { record ->
            val key = recurringKey(record.description)
            if (key.isEmpty() || key in GENERIC_RECURRING_KEYS || key.none { it.isLetter() }) {
                null
            } else {
                key to record
            }
        }
        .groupBy({ it.first }, { it.second })
        .mapNotNull { (key, rows) -> buildRecurring(key, rows, categories) }
        .sortedWith(
            compareByDescending<RecurringExpense> { it.monthlyEquivalentCents }
                .thenByDescending { it.monthsSeen }
                .thenByDescending { it.lastDate }
                .thenBy { it.description },
        )
        .toList()

    private fun buildRecurring(
        key: String,
        rows: List<ExpenseRecord>,
        categories: Map<Long, HouseholdCategory>,
    ): RecurringExpense? {
        val months = rows.map { it.month }.distinct().sorted()
        if (months.isEmpty()) return null
        val flagged = rows.any { it.isRecurring }

        if (!flagged) {
            if (months.size < 2) return null
            val span = monthsBetween(months)
            if (months.size.toDouble() / span < 0.6) return null
            if (rows.size > months.size + 1) {
                // A regular multiple payment per month (rent split in two, a weekly
                // cleaner) is still recurring; a merchant visited only now and then is not.
                val perMonth = rows.groupingBy { it.month }.eachCount().values
                val minPerMonth = perMonth.min()
                val maxPerMonth = perMonth.max()
                val regular = minPerMonth >= 2 && maxPerMonth - minPerMonth <= 1 &&
                    maxPerMonth <= 8
                if (!regular) return null
            }
        }

        val byMonth = rows
            .groupBy { it.month }
            .mapValues { (_, monthRows) -> monthRows.sumOf { it.impactCents } }
        val total = byMonth.values.sum()
        val average = total / byMonth.size
        val last = rows.maxWithOrNull(compareBy<ExpenseRecord> { it.date }.thenBy { it.expenseId })
            ?: return null

        val declaredCadence = rows
            .filter { it.isRecurring }
            .map { it.recurrenceMonths }
            .filter { it in 1..12 }
            .maxOrNull()
        val cadence = declaredCadence ?: cadenceMonths(months)
        val days = rows.map { it.date.dayOfMonth }.sorted()
        val expectedDay = days[days.size / 2]
        val expectedMonth = last.month.plusMonths(cadence.toLong())
        val nextExpected = expectedMonth.atDay(
            expectedDay.coerceAtMost(expectedMonth.lengthOfMonth()),
        )
        val minMonth = byMonth.values.min()
        val maxMonth = byMonth.values.max()

        return RecurringExpense(
            key = key,
            description = last.description.trim(),
            categoryId = last.categoryId,
            categoryLabel = categories[last.categoryId]
                ?.let { "${it.emoji} ${it.name}" }
                ?: "Sin categoría",
            occurrences = rows.size,
            monthsSeen = byMonth.size,
            occurrencesPerMonth = rows.size.toDouble() / byMonth.size,
            spanMonths = monthsBetween(months),
            totalCents = total,
            averageCents = average,
            monthlyEquivalentCents = if (cadence <= 1) average else average / cadence,
            minMonthCents = minMonth,
            maxMonthCents = maxMonth,
            lastDate = last.date,
            lastMonth = last.month,
            lastExpenseId = last.expenseId,
            expectedDay = expectedDay,
            nextExpectedDate = nextExpected,
            cadenceMonths = cadence,
            isVariable = average > 0L &&
                (maxMonth - minMonth).toDouble() * 100.0 / average > 15.0,
            isMarkedRecurring = flagged,
        )
    }

    /** Normalized merchant key: accents, punctuation and the operation wording are dropped. */
    private fun recurringKey(description: String): String {
        val words = normalizeText(description)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .split(' ')
            .filter { it.isNotBlank() }
        val meaningful = words.filterNot { it in RECURRING_STOPWORDS }
        return (meaningful.ifEmpty { words }).joinToString(" ")
    }

    private fun normalizeText(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .trim()

    /** Most frequent gap between consecutive months (1 = monthly, 2 = bimonthly, ...). */
    private fun cadenceMonths(months: List<YearMonth>): Int {
        if (months.size < 2) return 1
        val gaps = months.sorted()
            .zipWithNext { from, to -> ChronoUnit.MONTHS.between(from, to).toInt() }
            .filter { it > 0 }
        if (gaps.isEmpty()) return 1
        return gaps.groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key })
            .first()
            .key
            .coerceIn(1, 12)
    }

    private fun monthsBetween(months: List<YearMonth>): Int {
        if (months.isEmpty()) return 1
        return ChronoUnit.MONTHS.between(months.first(), months.last()).toInt() + 1
    }

    private fun median(values: List<Long>): Long {
        if (values.isEmpty()) return 0L
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[middle]
        } else {
            (sorted[middle - 1] + sorted[middle]) / 2
        }
    }

    /**
     * Fills missing months with zeroes between the first and the last month with
     * data and compares the latest month with the one immediately before it.
     */
    fun trend(records: List<ExpenseRecord>): ExpenseTrend {
        if (records.isEmpty()) return ExpenseTrend()
        val byMonth = records
            .groupBy { it.month }
            .mapValues { (month, rows) ->
                ExpenseMonthBucket(
                    month = month,
                    totalCents = rows.sumOf { it.impactCents },
                    count = rows.size,
                )
            }
        val first = byMonth.keys.minOrNull() ?: return ExpenseTrend()
        val last = byMonth.keys.maxOrNull() ?: return ExpenseTrend()

        val points = mutableListOf<ExpenseMonthBucket>()
        var cursor = first
        while (!cursor.isAfter(last)) {
            points += byMonth[cursor] ?: ExpenseMonthBucket(cursor, 0L, 0)
            cursor = cursor.plusMonths(1)
        }

        val lastPoint = points.last()
        val previous = points.getOrNull(points.lastIndex - 1)
        val change = if (previous != null) lastPoint.totalCents - previous.totalCents else 0L
        val changePercent = previous
            ?.takeIf { it.totalCents > 0L }
            ?.let { previousPoint ->
                (lastPoint.totalCents - previousPoint.totalCents) * 100.0 / previousPoint.totalCents
            }
        val nonZero = points.filter { it.totalCents > 0L }.ifEmpty { points }

        return ExpenseTrend(
            points = points,
            averageCents = if (points.isEmpty()) 0L else points.sumOf { it.totalCents } / points.size,
            previousCents = previous?.totalCents ?: 0L,
            lastCents = lastPoint.totalCents,
            changeCents = change,
            changePercent = changePercent,
            peak = nonZero.maxByOrNull { it.totalCents },
            lowest = nonZero.minByOrNull { it.totalCents },
        )
    }

    /** Maps a bucket total back to its share of [total] (0..100). */
    fun sharePercent(part: Long, total: Long): Double =
        if (total <= 0L) 0.0 else part.toDouble() * 100.0 / total.toDouble()

    private fun buckets(
        records: List<ExpenseRecord>,
        total: Long,
        key: (ExpenseRecord) -> String,
        label: (ExpenseRecord) -> String,
    ): List<ExpenseBucket> = records
        .groupBy(key)
        .map { (bucketKey, rows) ->
            ExpenseBucket(
                key = bucketKey,
                label = label(rows.first()),
                totalCents = rows.sumOf { it.impactCents },
                count = rows.size,
            )
        }
        .sortedWith(compareByDescending<ExpenseBucket> { it.totalCents }.thenBy { it.label })

    /** Kept for callers that want the label of a method without building a bucket. */
    fun paymentMethodLabel(method: ExpensePaymentMethod): String = method.label
}
