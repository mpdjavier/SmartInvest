package com.smartinvest.domain.engine

import com.smartinvest.core.money.MoneyFormatter
import com.smartinvest.domain.model.ExpensePaymentMethod
import com.smartinvest.domain.model.ExpenseScope
import com.smartinvest.domain.model.HouseholdMember
import com.smartinvest.domain.model.HouseholdSummary
import com.smartinvest.domain.model.MonthlyExpenseItem
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Builds the plain-text debt breakdown that the user can share with the other party.
 *
 * It intentionally mirrors [SettlementCalculator]'s policy: only shared expenses are
 * split, personal expenses are listed separately, and registered settlements are
 * reported as already paid so both sides see the exact pending amount.
 */
object HouseholdDebtExporter {

    private val locale = Locale.forLanguageTag("es-AR")
    private val monthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
    private val dayFormatter = DateTimeFormatter.ofPattern("dd/MM", locale)

    fun shareText(
        summary: HouseholdSummary,
        expenses: List<MonthlyExpenseItem>,
        members: List<HouseholdMember> = emptyList(),
        detailMonth: YearMonth? = null,
    ): String {
        val memberNames = members.associate { it.id to it.name }
        fun nameFor(id: Long): String =
            memberNames[id]
                ?: summary.members.firstOrNull { it.memberId == id }?.name
                ?: "Integrante"

        fun labelFor(month: YearMonth): String =
            month.format(monthFormatter)
                .replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }

        val detailLabel = detailMonth?.let(::labelFor)

        val shared = expenses.filter {
            it.scope == ExpenseScope.SHARED && !it.pendingClose && !it.isStatementPayment
        }

        return buildString {
            appendLine("Deuda acumulada del hogar")
            appendLine("=".repeat(36))
            appendLine()
            appendLine("Resumen histórico")
            appendLine("• Gasto compartido: ${MoneyFormatter.ars(summary.totalSpendCents)}")
            appendLine("• Aportes netos: ${MoneyFormatter.ars(summary.totalNetContributionsCents)}")
            appendLine("• Objetivo igualitario: ${MoneyFormatter.ars(summary.fairShareCents)} por integrante")
            appendLine()
            appendLine("Aportes netos acumulados por integrante")
            if (summary.members.isEmpty()) {
                appendLine("• Sin integrantes activos.")
            } else {
                summary.members.forEach { member ->
                    val status = when {
                        member.differenceCents < 0 ->
                            "debe transferir ${MoneyFormatter.ars(-member.differenceCents)}"
                        member.differenceCents > 0 ->
                            "debe recibir ${MoneyFormatter.ars(member.differenceCents)}"
                        else -> "en equilibrio"
                    }
                    appendLine(
                        "• ${member.name}: aportó ${MoneyFormatter.ars(member.netContributionCents)}" +
                            " · objetivo ${MoneyFormatter.ars(member.targetCents)} · $status",
                    )
                }
            }
            appendLine()
            appendLine("A saldar")
            if (summary.transfers.isEmpty()) {
                appendLine("• Sin transferencias pendientes.")
            } else {
                summary.transfers.forEach { transfer ->
                    appendLine(
                        "• ${transfer.fromName} → ${transfer.toName}: " +
                            MoneyFormatter.ars(transfer.amountCents),
                    )
                }
            }
            val alreadyPaid = summary.settlements
                .filter { !it.isClosingMarker && it.amountCents > 0L }
                .sumOf { it.amountCents }
            if (alreadyPaid > 0L) {
                appendLine()
                appendLine("Pagos registrados: ${MoneyFormatter.ars(alreadyPaid)}")
            }
            if (summary.ownSpendCents > 0L || summary.otherSpendCents > 0L) {
                appendLine()
                appendLine("Gastos personales (no se reparten)")
                if (summary.ownSpendCents > 0L) {
                    appendLine("• Propios: ${MoneyFormatter.ars(summary.ownSpendCents)}")
                }
                if (summary.otherSpendCents > 0L) {
                    appendLine("• Otra parte: ${MoneyFormatter.ars(summary.otherSpendCents)}")
                }
            }
            appendLine()
            val sharedTitle = if (detailLabel != null) {
                "Gastos compartidos de $detailLabel (${shared.size})"
            } else {
                "Gastos compartidos históricos (${shared.size})"
            }
            appendLine(sharedTitle)
            if (shared.isEmpty()) {
                appendLine("• Sin gastos compartidos imputados.")
            } else {
                shared.sortedBy { it.date }.forEach { expense ->
                    val who = nameFor(expense.paidByMemberId)
                    val installment = expense.installmentLabel?.let { " · $it" }.orEmpty()
                    appendLine(
                        "• ${expense.date.format(dayFormatter)} · ${expense.description}" +
                            "$installment · ${MoneyFormatter.ars(expense.monthlyCents)} · pagó $who",
                    )
                }
            }
            appendLine()
            appendLine("Generado por SmartInvest")
        }
    }
}
