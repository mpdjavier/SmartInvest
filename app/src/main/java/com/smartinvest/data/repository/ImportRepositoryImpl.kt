package com.smartinvest.data.repository

import com.smartinvest.data.importer.MovementFileParser
import com.smartinvest.data.local.dao.BankDao
import com.smartinvest.data.local.dao.BrokerMovementDao
import com.smartinvest.data.local.dao.FxRateDao
import com.smartinvest.data.local.dao.InstrumentQuoteDao
import com.smartinvest.data.local.entity.FxRateEntity
import com.smartinvest.data.local.entity.InstrumentQuoteEntity
import com.smartinvest.data.mapper.toEntity
import com.smartinvest.di.IoDispatcher
import com.smartinvest.domain.engine.BrokerMovementImporter
import com.smartinvest.domain.engine.ExpenseCategorizer
import com.smartinvest.domain.importer.ParsedBankStatement
import com.smartinvest.domain.importer.StatementFxHint
import com.smartinvest.domain.importer.StatementQuote
import com.smartinvest.domain.model.BankFingerprint
import com.smartinvest.domain.model.BankMovement
import com.smartinvest.domain.model.BankStatement
import com.smartinvest.domain.model.HoldingCatalog
import com.smartinvest.domain.model.StoredBrokerMovement
import com.smartinvest.domain.repository.BrokerFilePayload
import com.smartinvest.domain.repository.ImportRepository
import com.smartinvest.domain.repository.MovementImportPreview
import com.smartinvest.domain.repository.MovementImportReport
import com.smartinvest.domain.repository.ParsedFileSummary
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ImportRepositoryImpl @Inject constructor(
    private val movementFileParser: MovementFileParser,
    private val brokerMovementDao: BrokerMovementDao,
    private val instrumentQuoteDao: InstrumentQuoteDao,
    private val fxRateDao: FxRateDao,
    private val bankDao: BankDao,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ImportRepository {

    override suspend fun previewMovements(
        files: List<BrokerFilePayload>,
        replaceExisting: Boolean,
    ): MovementImportPreview = withContext(io) {
        val existingFingerprints = if (replaceExisting) {
            emptySet()
        } else {
            brokerMovementDao.getExistingFingerprints().toSet()
        }
        val existingBankMovements = bankDao.getMovementFingerprints().toSet()
        val existingBankStatements = bankDao.getStatementFingerprints().toSet()
        val seenInBatch = mutableSetOf<String>()
        val seenBankInBatch = mutableSetOf<String>()
        val seenStatementsInBatch = mutableSetOf<String>()

        val fileSummaries = mutableListOf<ParsedFileSummary>()
        val newMovements = mutableListOf<StoredBrokerMovement>()
        val newBankMovements = mutableListOf<BankMovement>()
        val newBankStatements = mutableListOf<BankStatement>()
        val allQuotes = mutableListOf<StatementQuote>()
        var latestFxHint: StatementFxHint? = null
        val allWarnings = mutableListOf<String>()
        val allErrors = mutableListOf<String>()
        var totalDuplicates = 0
        var totalBankDuplicates = 0
        val now = System.currentTimeMillis()

        for (payload in files) {
            val parsed = movementFileParser.parse(payload.fileName, payload.bytes)

            if (parsed.bankStatement != null) {
                val bank = parsed.bankStatement
                val (fileNew, fileDup) = collectBankPreview(
                    parsed = bank,
                    fileName = parsed.fileName,
                    now = now,
                    existingMovements = existingBankMovements,
                    existingStatements = existingBankStatements,
                    seenMovements = seenBankInBatch,
                    seenStatements = seenStatementsInBatch,
                    newMovements = newBankMovements,
                    newStatements = newBankStatements,
                )
                totalBankDuplicates += fileDup
                allWarnings += bank.warnings
                allErrors += bank.errors
                fileSummaries += ParsedFileSummary(
                    fileName = parsed.fileName,
                    sourceLabel = parsed.sourceLabel,
                    totalMovements = bank.movements.size,
                    newMovements = 0,
                    duplicateMovements = 0,
                    isBankStatement = true,
                    statementPeriod = formatPeriod(bank),
                    newBankMovements = fileNew,
                    duplicateBankMovements = fileDup,
                    warnings = bank.warnings,
                    errors = bank.errors,
                )
                continue
            }

            var fileNew = 0
            var fileDup = 0

            for (input in parsed.movements) {
                val symbol = HoldingCatalog.resolveSymbol(input.symbol, input.speciesName)
                val fingerprint = BrokerMovementImporter.buildFingerprint(
                    symbol = symbol,
                    date = input.date,
                    operationCode = input.operationCode,
                    signedAmountCents = input.signedAmountCents,
                    quantity = input.quantity,
                    price = input.price,
                    source = input.source,
                )
                if (fingerprint in existingFingerprints || !seenInBatch.add(fingerprint)) {
                    fileDup++
                    totalDuplicates++
                } else {
                    fileNew++
                    newMovements += StoredBrokerMovement(
                        fingerprint = fingerprint,
                        symbol = symbol,
                        speciesName = input.speciesName,
                        date = input.date,
                        operationCode = input.operationCode,
                        signedAmountCents = input.signedAmountCents,
                        quantity = input.quantity,
                        price = input.price,
                        currency = input.currency,
                        source = input.source,
                        fileName = input.fileName,
                        createdAt = now,
                    )
                }
            }

            allQuotes += parsed.quotes
            parsed.fxHint?.let { hint ->
                if (latestFxHint == null || hint.date.isAfter(latestFxHint!!.date)) {
                    latestFxHint = hint
                }
            }
            allWarnings += parsed.warnings
            allErrors += parsed.errors

            fileSummaries += ParsedFileSummary(
                fileName = parsed.fileName,
                sourceLabel = parsed.sourceLabel,
                totalMovements = parsed.movements.size,
                newMovements = fileNew,
                duplicateMovements = fileDup,
                warnings = parsed.warnings,
                errors = parsed.errors,
            )
        }

        val affectedSymbols = newMovements
            .map { it.symbol }
            .distinct()
            .sorted()

        MovementImportPreview(
            files = fileSummaries,
            newMovements = newMovements.sortedBy { it.date },
            duplicateCount = totalDuplicates,
            quotes = allQuotes,
            fxHint = latestFxHint,
            newBankMovements = newBankMovements.sortedBy { it.date },
            newBankStatements = newBankStatements,
            duplicateBankMovements = totalBankDuplicates,
            affectedSymbols = affectedSymbols,
            warnings = allWarnings.distinct(),
            errors = allErrors.distinct(),
        )
    }

    private fun collectBankPreview(
        parsed: ParsedBankStatement,
        fileName: String,
        now: Long,
        existingMovements: Set<String>,
        existingStatements: Set<String>,
        seenMovements: MutableSet<String>,
        seenStatements: MutableSet<String>,
        newMovements: MutableList<BankMovement>,
        newStatements: MutableList<BankStatement>,
    ): Pair<Int, Int> {
        var fileNew = 0
        var fileDup = 0

        for (input in parsed.movements) {
            val fingerprint = BankFingerprint.movement(
                source = parsed.source,
                accountLabel = parsed.accountLabel,
                date = input.date,
                description = input.description,
                detail = input.detail,
                amountCents = input.signedAmountCents,
            )
            if (fingerprint in existingMovements || !seenMovements.add(fingerprint)) {
                fileDup++
                continue
            }
            fileNew++
            newMovements += BankMovement(
                fingerprint = fingerprint,
                source = parsed.source,
                accountLabel = parsed.accountLabel,
                date = input.date,
                description = input.description,
                detail = input.detail,
                amountCents = input.signedAmountCents,
                currency = input.currency,
                category = ExpenseCategorizer.categorize(
                    description = input.description,
                    detail = input.detail,
                    amountCents = input.signedAmountCents,
                ),
                fileName = fileName,
                createdAt = now,
            )
        }

        val start = parsed.periodStart
        val end = parsed.periodEnd
        if (start != null && end != null && !end.isBefore(start)) {
            val statementFingerprint = BankFingerprint.statement(
                source = parsed.source,
                accountLabel = parsed.accountLabel,
                periodStart = start,
                periodEnd = end,
            )
            if (statementFingerprint !in existingStatements &&
                seenStatements.add(statementFingerprint)
            ) {
                newStatements += BankStatement(
                    fingerprint = statementFingerprint,
                    source = parsed.source,
                    accountLabel = parsed.accountLabel,
                    periodStart = start,
                    periodEnd = end,
                    fileName = fileName,
                    movementCount = parsed.movements.size,
                    importedAt = now,
                )
            }
        }
        return fileNew to fileDup
    }

    private fun formatPeriod(parsed: ParsedBankStatement): String? {
        val start = parsed.periodStart ?: return null
        val end = parsed.periodEnd ?: return null
        return "${start.dayOfMonth}/${start.monthValue}/${start.year} – " +
            "${end.dayOfMonth}/${end.monthValue}/${end.year}"
    }

    override suspend fun importMovements(
        preview: MovementImportPreview,
        replaceExisting: Boolean,
    ): MovementImportReport = withContext(io) {
        if (replaceExisting) {
            brokerMovementDao.deleteAll()
        }

        val now = System.currentTimeMillis()
        val entities = preview.newMovements.map { mov ->
            mov.copy(createdAt = now).toEntity()
        }
        val rowIds = if (entities.isNotEmpty()) {
            brokerMovementDao.insertIgnore(entities)
        } else {
            emptyList()
        }
        val insertedCount = rowIds.count { it != -1L }
        val ignoredDuringInsert = rowIds.count { it == -1L }

        val statementEntities = preview.newBankStatements.map { statement ->
            statement.copy(importedAt = now).toEntity()
        }
        val statementIds = if (statementEntities.isNotEmpty()) {
            bankDao.insertStatements(statementEntities)
        } else {
            emptyList()
        }
        val bankStatementsSaved = statementIds.count { it != -1L }

        val bankEntities = preview.newBankMovements.map { movement ->
            movement.copy(createdAt = now).toEntity()
        }
        val bankIds = if (bankEntities.isNotEmpty()) {
            bankDao.insertMovements(bankEntities)
        } else {
            emptyList()
        }
        val bankInserted = bankIds.count { it != -1L }
        val bankIgnored = bankIds.count { it == -1L }

        // Save closing/redemption quotes from the statements with IGNORE conflict so they
        // never overwrite fresher live quotes from Rava/CAFCI, yet make offline valuation work immediately.
        val quoteEntities = preview.quotes.mapNotNull { q ->
            val desc = HoldingCatalog.resolveDescriptor(q.symbol, q.speciesName, q.currency)
            if (desc.marketKey.isBlank() || q.price <= 0.0) return@mapNotNull null
            InstrumentQuoteEntity(
                marketKey = desc.marketKey,
                symbol = desc.symbol,
                source = desc.source,
                price = q.price,
                currency = desc.currency,
                quoteUnit = desc.quoteUnit,
                dateEpochDay = q.date.toEpochDay(),
                fetchedAt = now,
            )
        }
        if (quoteEntities.isNotEmpty()) {
            instrumentQuoteDao.insertIgnoreAll(quoteEntities)
        }

        // Seed FX rate only if no MEP rate is stored yet.
        preview.fxHint?.takeIf { it.rate > 0.0 }?.let { hint ->
            fxRateDao.insertIgnoreAll(
                listOf(
                    FxRateEntity(
                        house = "bolsa",
                        name = "Contado / MEP (Resumen)",
                        buy = hint.rate,
                        sell = hint.rate,
                        updatedAt = now,
                    ),
                ),
            )
        }

        MovementImportReport(
            insertedCount = insertedCount,
            duplicateCount = preview.duplicateCount + ignoredDuringInsert,
            quotesSavedCount = quoteEntities.size,
            affectedSymbols = preview.affectedSymbols,
            replacedExisting = replaceExisting,
            bankMovementsInserted = bankInserted,
            bankDuplicates = preview.duplicateBankMovements + bankIgnored,
            bankStatementsSaved = bankStatementsSaved,
            warnings = preview.warnings,
            errors = preview.errors,
        )
    }
}
