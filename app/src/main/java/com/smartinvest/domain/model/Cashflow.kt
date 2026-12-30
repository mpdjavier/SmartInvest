package com.smartinvest.domain.model

import java.time.LocalDate
import java.time.YearMonth

enum class BankSource(val label: String) {
    UALA("Ualá"),
    GALICIA("Galicia"),
    MERCADO_PAGO("Mercado Pago"),
}

enum class ExpenseCategory(val label: String) {
    SERVICES("Servicios"),
    CARDS("Tarjetas"),
    INSURANCE("Seguros"),
    TAXES("Impuestos y tasas"),
    FOOD("Comercio y consumo"),
    TRANSFERS("Transferencias"),
    FEES("Comisiones"),
    INVESTMENTS("Inversiones"),
    OWN_TRANSFERS("Transferencias propias"),
    REFUNDS("Reintegros"),
    INCOME("Ingresos y rendimientos"),
    OTHER("Otros");

    companion object {
        /** Categories that may be counted as monthly fixed expenses. */
        val fixedCandidates: List<ExpenseCategory> = listOf(
            SERVICES,
            CARDS,
            INSURANCE,
            TAXES,
            FOOD,
            TRANSFERS,
            FEES,
            OTHER,
        )

        val defaultFixed: List<ExpenseCategory> = listOf(SERVICES, CARDS, INSURANCE, TAXES)

        fun fromName(raw: String): ExpenseCategory? =
            entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }

        fun parseSet(raw: String): Set<ExpenseCategory> =
            raw.split(',')
                .mapNotNull { fromName(it) }
                .toSet()

        fun encodeSet(values: Collection<ExpenseCategory>): String =
            values.sortedBy { it.ordinal }.joinToString(",") { it.name }
    }
}

/** A peso movement imported from a bank or wallet statement. Amounts are signed: negative = outflow. */
data class BankMovement(
    val id: Long = 0,
    val fingerprint: String,
    val source: BankSource,
    val accountLabel: String,
    val date: LocalDate,
    val description: String,
    val detail: String,
    val amountCents: Long,
    val currency: CurrencyCode,
    val category: ExpenseCategory,
    val fileName: String,
    val createdAt: Long,
)

/** A bank statement period, used for deduplication and coverage-based averages. */
data class BankStatement(
    val id: Long = 0,
    val fingerprint: String,
    val source: BankSource,
    val accountLabel: String,
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val fileName: String,
    val movementCount: Int,
    val importedAt: Long,
)

data class CategoryExpenseStat(
    val category: ExpenseCategory,
    val totalCents: Long,
    val monthlyAverageCents: Long,
    val count: Int,
    val sharePercent: Double,
    val isFixed: Boolean,
)

data class MonthlyExpenseStat(
    val month: YearMonth,
    val fixedTotalCents: Long,
    val totalOutflowCents: Long,
    val movementCount: Int,
    val byCategory: Map<ExpenseCategory, Long>,
)

data class CalendarExpenseItem(
    val description: String,
    val detail: String,
    val category: ExpenseCategory,
    val amountCents: Long,
    val source: BankSource,
)

data class CalendarDayExpense(
    val date: LocalDate,
    val amountCents: Long,
    val items: List<CalendarExpenseItem>,
)

data class ExpenseCalendar(
    val month: YearMonth,
    val basisMonth: YearMonth?,
    val days: List<CalendarDayExpense>,
    val totalCents: Long,
) {
    val hasProjection: Boolean get() = basisMonth != null && totalCents > 0L
}

data class ExpenseAnalytics(
    val totalMovements: Int = 0,
    val statementCount: Int = 0,
    val coverageDays: Int = 0,
    val coverageStart: LocalDate? = null,
    val coverageEnd: LocalDate? = null,
    val fixedCategories: Set<ExpenseCategory> = emptySet(),
    val fixedTotalCents: Long = 0L,
    val monthlyFixedAverageCents: Long = 0L,
    val cushionMonths: Int = 1,
    val recommendedCushionCents: Long = 0L,
    val categoryStats: List<CategoryExpenseStat> = emptyList(),
    val monthlyStats: List<MonthlyExpenseStat> = emptyList(),
    val calendar: ExpenseCalendar = ExpenseCalendar(
        month = YearMonth.of(1970, 1),
        basisMonth = null,
        days = emptyList(),
        totalCents = 0L,
    ),
) {
    val hasExpenseData: Boolean get() = categoryStats.isNotEmpty()
    val hasFixedData: Boolean get() = fixedTotalCents > 0L && monthlyFixedAverageCents > 0L
}
