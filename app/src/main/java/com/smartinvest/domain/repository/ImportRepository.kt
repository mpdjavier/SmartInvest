package com.smartinvest.domain.repository

import com.smartinvest.domain.importer.StatementFxHint
import com.smartinvest.domain.importer.StatementQuote
import com.smartinvest.domain.model.BankMovement
import com.smartinvest.domain.model.BankStatement
import com.smartinvest.domain.model.StoredBrokerMovement

data class BrokerFilePayload(
    val fileName: String,
    val bytes: ByteArray,
)

data class ParsedFileSummary(
    val fileName: String,
    val sourceLabel: String,
    val totalMovements: Int,
    val newMovements: Int,
    val duplicateMovements: Int,
    val isBankStatement: Boolean = false,
    val statementPeriod: String? = null,
    val newBankMovements: Int = 0,
    val duplicateBankMovements: Int = 0,
    val warnings: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
)

data class MovementImportPreview(
    val files: List<ParsedFileSummary>,
    val newMovements: List<StoredBrokerMovement>,
    val duplicateCount: Int,
    val quotes: List<StatementQuote> = emptyList(),
    val fxHint: StatementFxHint? = null,
    val newBankMovements: List<BankMovement> = emptyList(),
    val newBankStatements: List<BankStatement> = emptyList(),
    val duplicateBankMovements: Int = 0,
    val affectedSymbols: List<String>,
    val warnings: List<String>,
    val errors: List<String>,
) {
    val hasImportableData: Boolean
        get() = newMovements.isNotEmpty() ||
            quotes.isNotEmpty() ||
            newBankMovements.isNotEmpty() ||
            newBankStatements.isNotEmpty()
}

data class MovementImportReport(
    val insertedCount: Int,
    val duplicateCount: Int,
    val quotesSavedCount: Int,
    val affectedSymbols: List<String>,
    val replacedExisting: Boolean,
    val bankMovementsInserted: Int = 0,
    val bankDuplicates: Int = 0,
    val bankStatementsSaved: Int = 0,
    val warnings: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
)

interface ImportRepository {
    suspend fun previewMovements(
        files: List<BrokerFilePayload>,
        replaceExisting: Boolean = false,
    ): MovementImportPreview

    suspend fun importMovements(
        preview: MovementImportPreview,
        replaceExisting: Boolean = false,
    ): MovementImportReport
}
