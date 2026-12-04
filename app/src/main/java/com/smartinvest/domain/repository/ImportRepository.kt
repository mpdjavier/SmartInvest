package com.smartinvest.domain.repository

import com.smartinvest.domain.importer.SplitHomeParseResult
import com.smartinvest.domain.importer.StatementFile
import com.smartinvest.domain.importer.StatementImportPreview
import com.smartinvest.domain.importer.StatementImportReport

data class SplitHomeImportPreview(
    val parsed: SplitHomeParseResult,
    val existingExpenseCount: Int,
    val newCategories: List<String>,
)

data class SplitHomeImportReport(
    val expensesImported: Int,
    val generatedInstallments: Int,
    val fundInitialCents: Long,
    val fundPurchasesCents: Long,
    val registeredTotalCents: Long,
    val installmentPurchaseTotalCents: Long,
    val categoriesCreated: List<String>,
    val warnings: List<String>,
)

/** Imports data from a previous app so the household history is not lost. */
interface ImportRepository {

    suspend fun previewSplitHome(bytes: ByteArray): SplitHomeImportPreview

    suspend fun importSplitHome(bytes: ByteArray): SplitHomeImportReport

    /** Parses bank / wallet / broker reports and compares them with the current data. */
    suspend fun previewStatements(files: List<StatementFile>): StatementImportPreview

    /** Writes the previewed expenses and appends the new asset movement notes. */
    suspend fun importStatements(preview: StatementImportPreview): StatementImportReport
}
