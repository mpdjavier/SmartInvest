package com.smartinvest.domain.model

import java.time.LocalDate
import java.time.YearMonth

data class HouseholdMember(
    val id: Long,
    val name: String,
    val isCurrentUser: Boolean,
    val colorHex: String,
    val isActive: Boolean,
)

data class HouseholdCategory(
    val id: Long,
    val name: String,
    val emoji: String,
    val colorHex: String,
    val isArchived: Boolean,
)

data class CreditCard(
    val id: Long,
    val name: String,
    val issuer: String,
    val brand: String,
    val closingDay: Int,
    val dueDay: Int,
    val colorHex: String,
    val isActive: Boolean,
) {
    val cycleLabel: String get() = "Cierre $closingDay · Vence $dueDay"
}

enum class ExpensePaymentMethod(val label: String, val shortLabel: String) {
    CASH("Efectivo", "Efectivo"),
    TRANSFER("Transferencia", "Transfer."),
    CREDIT("Tarjeta de crédito", "Crédito"),
    COMMON_FUND("Fondo común", "Fondo"),
    WALLET_FCI("FCI billetera", "FCI billetera");

    companion object {
        fun fromDb(value: String): ExpensePaymentMethod =
            entries.firstOrNull { it.name == value } ?: CASH
    }
}

/**
 * Who the expense belongs to.
 *
 * Only [SHARED] expenses enter the month total and the equal split. [OWN] expenses
 * belong to the current user and [OTHER] to the other member: both are personal and
 * are shown for traceability but never divided. Personal expenses of the other party
 * are restricted to cash, so they never move shared money (fund, wallet FCI or credit).
 */
enum class ExpenseScope(val label: String, val shortLabel: String) {
    SHARED("Compartido", "Compartido"),
    OWN("Propio", "Propio"),
    OTHER("Otra parte", "Otra parte");

    val isShared: Boolean get() = this == SHARED

    companion object {
        fun fromDb(value: String): ExpenseScope =
            entries.firstOrNull { it.name == value } ?: SHARED
    }
}

data class HouseholdExpense(
    val id: Long,
    val description: String,
    val totalCents: Long,
    val date: LocalDate,
    val month: YearMonth,
    val categoryId: Long,
    val paidByMemberId: Long,
    val paymentMethod: ExpensePaymentMethod,
    val creditCardId: Long?,
    val installments: Int,
    val notes: String,
    val createdAt: Long,
    val walletHoldingId: Long? = null,
    val scope: ExpenseScope = ExpenseScope.SHARED,
)

data class Installment(
    val id: Long,
    val expenseId: Long,
    val number: Int,
    val count: Int,
    val dueMonth: YearMonth,
    val amountCents: Long,
    val isPaid: Boolean,
)

/**
 * A row as it impacts the selected month. For credit purchases [monthlyCents] is
 * the installment amount, never the full purchase. For cash/transfer/fund it is the total.
 *
 * Credit-card purchases are shown as soon as they are registered, but
 * [pendingClose] marks the ones whose statement has not closed yet: they are not
 * added to the month total (nor to the settlement) until the card closing date.
 */
data class MonthlyExpenseItem(
    val expenseId: Long,
    val installmentId: Long?,
    val description: String,
    val totalCents: Long,
    val monthlyCents: Long,
    val date: LocalDate,
    val categoryId: Long,
    val paidByMemberId: Long,
    val paymentMethod: ExpensePaymentMethod,
    val paidFromFund: Boolean,
    val installmentNumber: Int?,
    val installmentCount: Int?,
    val installmentPaid: Boolean?,
    val creditCardId: Long?,
    /** Closing date of the statement this installment belongs to (credit purchases only). */
    val cardClosingDate: LocalDate? = null,
    /** True when the statement has not closed yet, so this row does not add to the total. */
    val pendingClose: Boolean = false,
    /**
     * True for the "Pagar resumen" expense: it settles card installments that are
     * already counted, so it is shown but never added to the month total.
     */
    val isStatementPayment: Boolean = false,
    /** Shared expenses enter the split; own / other-party expenses do not. */
    val scope: ExpenseScope = ExpenseScope.SHARED,
) {
    val isInstallment: Boolean get() = installmentNumber != null
    val installmentLabel: String?
        get() = if (installmentNumber != null && installmentCount != null) {
            "Cuota $installmentNumber/$installmentCount"
        } else {
            null
        }
}

enum class FundMovementType(val label: String) {
    CONTRIBUTION("Aporte"),
    WITHDRAWAL("Extracción"),
    EXPENSE("Compra con fondo"),
}

data class FundMovement(
    val id: Long,
    val type: FundMovementType,
    val amountCents: Long,
    val date: LocalDate,
    val month: YearMonth,
    val memberId: Long?,
    val description: String,
    val expenseId: Long?,
)

enum class SettlementRole { RECEIVES, OWES, SETTLED }

data class MemberSettlement(
    val memberId: Long,
    val name: String,
    val colorHex: String,
    val directPaidCents: Long,
    val fundContributionsCents: Long,
    val fundWithdrawalsCents: Long,
    val netContributionCents: Long,
    val targetCents: Long,
    /**
     * Pending difference after subtracting the manual settlements already registered
     * for the month: positive means the member still receives, negative means they
     * still owe. Before any settlement it is exactly `netContributionCents - targetCents`.
     */
    val differenceCents: Long,
    /** Signed adjustment applied by registered settlements (+ for the payer, - for the receiver). */
    val settledAdjustmentCents: Long = 0L,
) {
    val role: SettlementRole
        get() = when {
            differenceCents > 0 -> SettlementRole.RECEIVES
            differenceCents < 0 -> SettlementRole.OWES
            else -> SettlementRole.SETTLED
        }
}

data class SettlementTransfer(
    val fromMemberId: Long,
    val fromName: String,
    val toMemberId: Long,
    val toName: String,
    val amountCents: Long,
)

/**
 * A payment manually registered by the user to close a month.
 *
 * Settlement is deliberately manual: the month may be closed on any day, not
 * only the first day of the next month. A single record can also be a "close
 * without transfer" marker (amount 0, no members) for balanced months.
 */
data class RegisteredSettlement(
    val id: Long,
    val month: YearMonth,
    val fromMemberId: Long,
    val fromName: String,
    val toMemberId: Long,
    val toName: String,
    val amountCents: Long,
    val date: LocalDate,
    val note: String,
    val createdAt: Long,
) {
    val isClosingMarker: Boolean get() = amountCents == 0L && fromMemberId == 0L

    val label: String
        get() = if (isClosingMarker) {
            "Mes cerrado sin transferencia"
        } else {
            "$fromName → $toName"
        }
}

data class HouseholdSummary(
    val month: YearMonth,
    val directSpendCents: Long,
    val fundSpendCents: Long,
    val totalSpendCents: Long,
    /** Personal expenses of the current user: shown, never split. */
    val ownSpendCents: Long = 0L,
    /** Personal expenses of the other member: shown, never split. */
    val otherSpendCents: Long = 0L,
    val installmentSpendCents: Long,
    val installmentCount: Int,
    val pendingInstallmentsCents: Long,
    /** Credit-card rows whose statement has not closed yet: shown but not added to the total. */
    val pendingCloseCents: Long = 0L,
    val pendingCloseCount: Int = 0,
    /** "Pagar resumen" expenses: they settle already-counted installments, so they don't add. */
    val statementPaymentCents: Long = 0L,
    val statementPaymentCount: Int = 0,
    val fundContributionsCents: Long,
    val fundWithdrawalsCents: Long,
    val fundBalanceCents: Long,
    val totalNetContributionsCents: Long,
    val fairShareCents: Long,
    val members: List<MemberSettlement>,
    val transfers: List<SettlementTransfer>,
    val settlements: List<RegisteredSettlement> = emptyList(),
) {
    val hasActivity: Boolean
        get() = totalSpendCents > 0 || ownSpendCents > 0 || otherSpendCents > 0 ||
            pendingCloseCents > 0 || statementPaymentCents > 0 ||
            fundContributionsCents > 0 || fundWithdrawalsCents > 0

    val isBalanced: Boolean get() = transfers.isEmpty()

    /** True when the user already registered the manual close of this month. */
    val isMonthClosed: Boolean get() = settlements.isNotEmpty()

    val registeredSettlementCents: Long get() = settlements.sumOf { it.amountCents }

    val settlementDate: LocalDate? get() = settlements.maxOfOrNull { it.date }

    val lowestContributor: MemberSettlement? =
        members.minByOrNull { it.netContributionCents }

    val highestContributor: MemberSettlement? =
        members.maxByOrNull { it.netContributionCents }

    val mainTransfer: SettlementTransfer? get() = transfers.firstOrNull()
}
