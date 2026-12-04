package com.smartinvest.domain.importer

import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.ExpensePaymentMethod
import java.time.LocalDate
import java.time.YearMonth

/** A bank, wallet or broker report the user picked from the device. */
data class StatementFile(
    val fileName: String,
    val bytes: ByteArray,
)

/** Supported report families. */
enum class StatementSource(val label: String, val shortLabel: String) {
    MERCADO_PAGO("Mercado Pago", "MP"),
    GALICIA("Banco Galicia", "Galicia"),
    IEB("IEB+", "IEB"),
    ECO_VALORES("Eco Valores", "Eco"),
    CREDIT_CARD("Tarjeta de crédito", "Tarjeta"),
    UNKNOWN("Desconocido", "?"),
}

/** One expense detected in a report, ready to be created in the household. */
data class StatementExpense(
    val date: LocalDate,
    val description: String,
    val amountCents: Long,
    val source: StatementSource,
    val categoryName: String,
    val paymentMethod: ExpensePaymentMethod = ExpensePaymentMethod.TRANSFER,
    val currency: CurrencyCode = CurrencyCode.ARS,
    val externalId: String = "",
    val notes: String = "",
    /** Credit card that produced this purchase, when the report is a card statement. */
    val cardName: String = "",
    val cardBrand: String = "",
    val installments: Int = 1,
    val firstInstallmentMonth: YearMonth? = null,
    val cardClosingDate: LocalDate? = null,
    val cardDueDate: LocalDate? = null,
)

/** One buy / sell / subscription / redemption detected in a broker report. */
data class StatementAssetMovement(
    val symbol: String,
    val speciesName: String,
    val date: LocalDate,
    /** Positive for purchases/subscriptions, negative for sales/redemptions. */
    val signedAmountCents: Long,
    val operationCode: String,
    val quantity: Double? = null,
    val price: Double? = null,
    val currency: CurrencyCode = CurrencyCode.ARS,
    val source: StatementSource,
)

/** Cash balance detected in a wallet or bank report. */
data class StatementBalance(
    /** Holding symbol that owns this account, e.g. `MP-ARS` or `GALICIA-ARS`. */
    val accountKey: String,
    val label: String,
    val date: LocalDate,
    val amountCents: Long,
    val currency: CurrencyCode = CurrencyCode.ARS,
    val source: StatementSource,
)

/** Open position detected in a broker report. */
data class StatementPosition(
    val symbol: String,
    val label: String,
    val date: LocalDate,
    val quantity: Double?,
    val price: Double?,
    val valueCents: Long,
    val currency: CurrencyCode = CurrencyCode.ARS,
    val source: StatementSource,
)

/** Header data of a credit card statement. */
data class StatementCard(
    val brand: String,
    val cardName: String,
    val statementNumber: String,
    val closingDate: LocalDate,
    val dueDate: LocalDate,
    val totalCents: Long,
    val currency: CurrencyCode = CurrencyCode.ARS,
    val source: StatementSource = StatementSource.CREDIT_CARD,
)

/** Result of parsing a single report. */
data class ParsedStatement(
    val source: StatementSource,
    val fileName: String,
    val expenses: List<StatementExpense> = emptyList(),
    val assetMovements: List<StatementAssetMovement> = emptyList(),
    val balances: List<StatementBalance> = emptyList(),
    val positions: List<StatementPosition> = emptyList(),
    val card: StatementCard? = null,
    val skipped: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
) {
    val isValid: Boolean get() = errors.isEmpty()
    val hasData: Boolean
        get() = expenses.isNotEmpty() ||
            assetMovements.isNotEmpty() ||
            balances.isNotEmpty() ||
            positions.isNotEmpty() ||
            card != null
}

/** A parsed movement already linked to an existing holding. */
data class MatchedAssetMovement(
    val holdingId: Long,
    val holdingLabel: String,
    val movement: StatementAssetMovement,
)

/** A balance already linked to an existing holding. */
data class MatchedStatementBalance(
    val holdingId: Long,
    val holdingLabel: String,
    val balance: StatementBalance,
)

/** A position already linked to an existing holding. */
data class MatchedStatementPosition(
    val holdingId: Long,
    val holdingLabel: String,
    val position: StatementPosition,
)

/** Preview shown before writing anything to the database. */
data class StatementImportPreview(
    val statements: List<ParsedStatement> = emptyList(),
    val newExpenses: List<StatementExpense> = emptyList(),
    val duplicateExpenses: List<StatementExpense> = emptyList(),
    val newMovements: List<MatchedAssetMovement> = emptyList(),
    val duplicateMovements: List<MatchedAssetMovement> = emptyList(),
    val unmatchedMovements: List<StatementAssetMovement> = emptyList(),
    val newBalances: List<MatchedStatementBalance> = emptyList(),
    val skippedBalances: List<MatchedStatementBalance> = emptyList(),
    val newPositions: List<MatchedStatementPosition> = emptyList(),
    val skippedPositions: List<MatchedStatementPosition> = emptyList(),
    val cards: List<StatementCard> = emptyList(),
    val newCategories: List<String> = emptyList(),
    val totalNewExpenseCents: Long = 0L,
    val totalNewMovementCents: Long = 0L,
    val warnings: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
) {
    val newExpenseCount: Int get() = newExpenses.size
    val newMovementCount: Int get() = newMovements.size
    val newBalanceCount: Int get() = newBalances.size
    val newPositionCount: Int get() = newPositions.size
    val duplicateCount: Int get() = duplicateExpenses.size + duplicateMovements.size
    val unmatchedCount: Int get() = unmatchedMovements.size
    val canImport: Boolean
        get() = newExpenseCount > 0 ||
            newMovementCount > 0 ||
            newBalanceCount > 0 ||
            newPositionCount > 0
}

/** Outcome of writing the preview to the database. */
data class StatementImportReport(
    val expensesImported: Int = 0,
    val expenseTotalCents: Long = 0L,
    val movementsImported: Int = 0,
    val movementTotalCents: Long = 0L,
    val duplicateExpensesSkipped: Int = 0,
    val duplicateMovementsSkipped: Int = 0,
    val unmatchedMovementsSkipped: Int = 0,
    val categoriesCreated: List<String> = emptyList(),
    val holdingsUpdated: List<String> = emptyList(),
    val balancesUpdated: Int = 0,
    val positionsUpdated: Int = 0,
    val balancesSkipped: Int = 0,
    val positionsSkipped: Int = 0,
    val installmentsCreated: Int = 0,
    val cardsDetected: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
)
