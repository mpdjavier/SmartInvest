package com.smartinvest.domain.engine

import com.smartinvest.core.money.MoneyFormatter
import com.smartinvest.core.time.DateUtils
import com.smartinvest.domain.model.CreditCard
import com.smartinvest.domain.model.ExpenseRecord
import com.smartinvest.domain.model.ExpenseReport
import com.smartinvest.domain.model.HouseholdCategory
import com.smartinvest.domain.model.HouseholdMember
import com.smartinvest.domain.model.WeeklyCoverage
import java.math.BigDecimal
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Builds the exportable versions of an expense report.
 *
 * The CSV uses `;` as separator and comma decimals so it opens directly in Excel /
 * Google Sheets with the Argentine locale. The summary is a plain-text block ready
 * to share over WhatsApp or e-mail.
 */
object ExpenseReportExporter {

    private val csvDate = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val locale = Locale.forLanguageTag("es-AR")

    fun csv(
        records: List<ExpenseRecord>,
        categories: Map<Long, HouseholdCategory>,
        members: Map<Long, HouseholdMember>,
        cards: Map<Long, CreditCard>,
    ): String {
        val header = listOf(
            "Fecha",
            "Mes imputado",
            "Descripción",
            "Categoría",
            "Integrante",
            "Tipo",
            "Medio de pago",
            "Tarjeta",
            "Cuota",
            "Total compra",
            "Monto del mes",
            "Notas",
        )
        val body = records
            .sortedWith(compareBy<ExpenseRecord> { it.date }.thenBy { it.expenseId })
            .map { record ->
                listOf(
                    record.date.format(csvDate),
                    record.month.toString(),
                    record.description,
                    categories[record.categoryId]?.let { "${it.emoji} ${it.name}" } ?: "Sin categoría",
                    members[record.paidByMemberId]?.name ?: "Integrante eliminado",
                    record.scope.label,
                    record.paymentMethod.label,
                    record.creditCardId?.let { cards[it]?.name }.orEmpty(),
                    record.installmentLabel.orEmpty(),
                    amount(record.totalCents),
                    amount(record.impactCents),
                    record.notes.replace("\n", " ").replace("\r", " "),
                )
            }
        val totalRow = listOf(
            "",
            "",
            "TOTAL",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            amount(records.sumOf { it.impactCents }),
            "",
        )
        return buildString {
            append('\uFEFF')
            appendLine(header.joinToString(";") { escape(it) })
            body.forEach { row -> appendLine(row.joinToString(";") { escape(it) }) }
            appendLine(totalRow.joinToString(";") { escape(it) })
        }
    }

    fun summary(
        report: ExpenseReport,
        periodLabel: String,
        coverage: WeeklyCoverage? = null,
    ): String = buildString {
        appendLine("SMARTINVEST · REPORTE DE GASTOS")
        appendLine("Período: $periodLabel")
        appendLine()
        appendLine("Total: ${MoneyFormatter.ars(report.totalCents)}")
        appendLine("Movimientos: ${report.count} (${report.monthsConsidered} meses)")
        appendLine("Promedio por mes: ${MoneyFormatter.ars(report.averagePerMonthCents)}")
        appendLine("Mediana por mes: ${MoneyFormatter.ars(report.medianMonthCents)}")
        appendLine("Ticket promedio: ${MoneyFormatter.ars(report.averageTicketCents)}")
        if (report.weekly.hasData) {
            val weekly = report.weekly
            appendLine()
            appendLine("LIQUIDEZ SEMANAL")
            appendLine("Promedio por semana: ${MoneyFormatter.ars(weekly.averageCents)}")
            val bufferLabel = if (weekly.bufferPercent <= 0.0) {
                "sin colchón"
            } else {
                "+${weekly.bufferPercent.toInt()}% de colchón"
            }
            appendLine(
                "Recomendado por semana: ${MoneyFormatter.ars(weekly.recommendedCents)} " +
                    "($bufferLabel)",
            )
            appendLine("Fijos por semana: ${MoneyFormatter.ars(weekly.fixedCents)}")
            appendLine("Variables por semana: ${MoneyFormatter.ars(weekly.variableCents)}")
            appendLine("Semana típica: ${MoneyFormatter.ars(weekly.medianCents)}")
            appendLine("Semana más alta: ${MoneyFormatter.ars(weekly.peakCents)}")
            if (coverage != null) {
                appendLine(
                    "Disponible en billeteras: " +
                        MoneyFormatter.ars(coverage.availableCents),
                )
                appendLine(
                    "Semanas cubiertas: ${weeksLabel(coverage.weeksCovered)} " +
                        "de liquidez recomendada",
                )
                if (!coverage.isCovered && coverage.shortfallCents > 0L) {
                    appendLine(
                        "Faltante para esta semana: " +
                            MoneyFormatter.ars(coverage.shortfallCents),
                    )
                }
            }
        }
        appendLine("Compartido: ${MoneyFormatter.ars(report.sharedCents)}")
        if (report.ownCents > 0L) {
            appendLine("Propios: ${MoneyFormatter.ars(report.ownCents)}")
        }
        if (report.otherCents > 0L) {
            appendLine("Otra parte: ${MoneyFormatter.ars(report.otherCents)}")
        }
        report.largest?.let {
            appendLine("Mayor gasto: ${it.description} · ${MoneyFormatter.ars(it.impactCents)}")
        }
        appendLine()
        if (report.byCategory.isNotEmpty()) {
            appendLine("POR CATEGORÍA")
            report.byCategory.forEach { bucket ->
                appendLine(
                    "· ${bucket.label}: ${MoneyFormatter.ars(bucket.totalCents)} " +
                        "(${percent(bucket.shareOf(report.totalCents))})",
                )
            }
            appendLine()
        }
        if (report.byPaymentMethod.isNotEmpty()) {
            appendLine("POR MEDIO DE PAGO")
            report.byPaymentMethod.forEach { bucket ->
                appendLine(
                    "· ${bucket.label}: ${MoneyFormatter.ars(bucket.totalCents)} " +
                        "(${percent(bucket.shareOf(report.totalCents))})",
                )
            }
            appendLine()
        }
        if (report.byMember.isNotEmpty()) {
            appendLine("POR INTEGRANTE")
            report.byMember.forEach { bucket ->
                appendLine("· ${bucket.label}: ${MoneyFormatter.ars(bucket.totalCents)}")
            }
            appendLine()
        }
        if (report.monthly.size > 1) {
            appendLine("EVOLUCIÓN MENSUAL")
            report.monthly.sortedBy { it.month }.forEach { bucket ->
                appendLine("· ${DateUtils.monthLabel(bucket.month)}: ${MoneyFormatter.ars(bucket.totalCents)}")
            }
        }
        if (report.recurring.isNotEmpty()) {
            appendLine()
            appendLine("GASTOS RECURRENTES (HISTORIAL)")
            report.recurring.take(10).forEach { item ->
                appendLine(
                    "· ${item.description}: ${MoneyFormatter.ars(item.averageCents)} " +
                        "${item.frequencyLabel.lowercase()} (${item.coverageLabel})",
                )
            }
            appendLine(
                "Compromiso mensual estimado: " +
                    MoneyFormatter.ars(report.recurringMonthlyCents),
            )
        }
        append("Generado con SmartInvest")
    }

    private fun amount(cents: Long): String =
        BigDecimal.valueOf(cents, 2).toPlainString().replace('.', ',')

    private fun percent(value: Double): String =
        String.format(locale, "%.1f%%", value)

    private fun weeksLabel(weeks: Double): String =
        String.format(locale, "%.1f", weeks)

    /** Quotes fields containing the separator, quotes or line breaks. */
    private fun escape(value: String): String {
        val clean = value.trim()
        return if (clean.contains(';') || clean.contains('"') || clean.contains('\n') || clean.contains('\r')) {
            '"' + clean.replace("\"", "\"\"") + '"'
        } else {
            clean
        }
    }
}
