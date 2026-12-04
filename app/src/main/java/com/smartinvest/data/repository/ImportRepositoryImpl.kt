package com.smartinvest.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.smartinvest.data.importer.ReceiptTextExtractor
import com.smartinvest.data.importer.XlsxReader
import com.smartinvest.data.local.AppDatabase
import com.smartinvest.data.local.dao.CategoryDao
import com.smartinvest.data.local.dao.CreditCardDao
import com.smartinvest.data.local.dao.ExpenseDao
import com.smartinvest.data.local.dao.HoldingDao
import com.smartinvest.data.local.dao.InstallmentDao
import com.smartinvest.data.local.dao.InstrumentQuoteDao
import com.smartinvest.data.local.dao.MemberDao
import com.smartinvest.data.local.entity.CategoryEntity
import com.smartinvest.data.local.entity.CreditCardEntity
import com.smartinvest.data.local.entity.ExpenseEntity
import com.smartinvest.data.local.entity.HoldingEntity
import com.smartinvest.data.local.entity.InstallmentEntity
import com.smartinvest.data.local.entity.MemberEntity
import com.smartinvest.data.widget.WidgetRefresher
import com.smartinvest.di.IoDispatcher
import com.smartinvest.domain.engine.BrokerMovementImporter
import com.smartinvest.domain.engine.CardCycleResolver
import com.smartinvest.domain.engine.InstallmentEngine
import com.smartinvest.domain.engine.PortfolioReconciliationEngine
import com.smartinvest.domain.importer.GaliciaStatementParser
import com.smartinvest.domain.importer.MatchedAssetMovement
import com.smartinvest.domain.importer.MatchedStatementBalance
import com.smartinvest.domain.importer.MatchedStatementPosition
import com.smartinvest.domain.importer.ParsedStatement
import com.smartinvest.domain.importer.SplitHomeParseResult
import com.smartinvest.domain.importer.SplitHomeParser
import com.smartinvest.domain.importer.SplitHomePayer
import com.smartinvest.domain.importer.StatementAssetMovement
import com.smartinvest.domain.importer.StatementDedupe
import com.smartinvest.domain.importer.StatementExpense
import com.smartinvest.domain.importer.StatementFile
import com.smartinvest.domain.importer.StatementImportPreview
import com.smartinvest.domain.importer.StatementImportReport
import com.smartinvest.domain.importer.StatementParser
import com.smartinvest.domain.importer.StatementPosition
import com.smartinvest.domain.importer.StatementSource
import com.smartinvest.domain.model.ExpensePaymentMethod
import com.smartinvest.domain.model.ExpenseScope
import com.smartinvest.domain.repository.ImportRepository
import com.smartinvest.domain.repository.SplitHomeImportPreview
import com.smartinvest.domain.repository.SplitHomeImportReport
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Singleton
class ImportRepositoryImpl @Inject constructor(
    private val db: AppDatabase,
    private val memberDao: MemberDao,
    private val categoryDao: CategoryDao,
    private val cardDao: CreditCardDao,
    private val expenseDao: ExpenseDao,
    private val installmentDao: InstallmentDao,
    private val holdingDao: HoldingDao,
    private val instrumentQuoteDao: InstrumentQuoteDao,
    private val widgetRefresher: WidgetRefresher,
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ImportRepository {

    override suspend fun previewSplitHome(bytes: ByteArray): SplitHomeImportPreview = withContext(io) {
        val parsed = parse(bytes)
        val existing = categoryDao.getAll()
        val newCategories = parsed.categories.filter { name ->
            existing.none { SplitHomeParser.normalize(it.name) == SplitHomeParser.normalize(name) }
        }
        SplitHomeImportPreview(
            parsed = parsed,
            existingExpenseCount = expenseDao.count(),
            newCategories = newCategories,
        )
    }

    override suspend fun importSplitHome(bytes: ByteArray): SplitHomeImportReport = withContext(io) {
        val parsed = parse(bytes)
        require(parsed.errors.isEmpty()) { parsed.errors.first() }
        require(parsed.expenses.isNotEmpty()) { "El archivo no tiene gastos para importar" }

        val report = db.withTransaction { insert(parsed) }
        widgetRefresher.refresh()
        report
    }

    override suspend fun previewStatements(files: List<StatementFile>): StatementImportPreview = withContext(io) {
        if (files.isEmpty()) {
            return@withContext StatementImportPreview(
                errors = listOf("Elegí al menos un archivo para importar."),
            )
        }

        val statements = files.map(::parseStatementFile)
        val parseErrors = statements.flatMap { statement ->
            statement.errors.map { error -> "${statement.fileName}: $error" }
        }
        val validStatements = statements.filter { it.isValid }

        val existingExpenses = expenseDao.getAll()
        val existingCategories = categoryDao.getAll()
        val existingCards = cardDao.getAll()
        val cardsByName = existingCards.associateBy { StatementDedupe.searchable(it.name) }

        val parsedCards = validStatements.mapNotNull { it.card }
        val resolvedCardIds = mutableMapOf<String, Long?>()
        parsedCards.forEach { card ->
            val key = StatementDedupe.searchable(card.cardName)
            if (!resolvedCardIds.containsKey(key)) {
                resolvedCardIds[key] = cardsByName[key]?.id
            }
        }

        // Existing card expenses, consumed one by one so two identical purchases
        // in the same statement are not collapsed into one.
        val cardExpensePools = existingExpenses
            .filter { it.creditCardId != null }
            .groupBy { it.creditCardId!! }
            .mapValues { (_, list) -> list.toMutableList() }

        val newExpenses = mutableListOf<StatementExpense>()
        val duplicateExpenses = mutableListOf<StatementExpense>()
        val seenExpenses = mutableSetOf<String>()

        validStatements.flatMap { it.expenses }.forEach { expense ->
            val key = StatementDedupe.expenseKey(expense)
            if (expense.source == StatementSource.CREDIT_CARD) {
                if (key in seenExpenses) {
                    duplicateExpenses += expense
                    return@forEach
                }
                seenExpenses += key
                val cardId = resolvedCardIds[StatementDedupe.searchable(expense.cardName)]
                val pool = cardId?.let { cardExpensePools[it] }
                val matchIndex = pool?.indexOfFirst { existing ->
                    StatementDedupe.matchesCardExpense(
                        candidate = expense,
                        existingDateEpochDay = existing.dateEpochDay,
                        existingDescription = existing.description,
                        existingInstallments = existing.installments,
                    )
                } ?: -1
                if (matchIndex >= 0) {
                    pool!!.removeAt(matchIndex)
                    duplicateExpenses += expense
                } else {
                    newExpenses += expense
                }
            } else {
                val sameDayAndAmount = existingExpenses.filter { entity ->
                    entity.dateEpochDay == expense.date.toEpochDay() &&
                        entity.totalAmountCents == expense.amountCents
                }
                val duplicate = key in seenExpenses || sameDayAndAmount.any {
                    StatementDedupe.matchesExpenseDescription(expense.description, it.description)
                }
                if (duplicate) {
                    duplicateExpenses += expense
                } else {
                    newExpenses += expense
                    seenExpenses += key
                }
            }
        }

        val holdings = holdingDao.getAll()
        val existingMovements = holdings.associate { holding ->
            holding.id to BrokerMovementImporter.parseMovementNotes(holding.notes)
        }
        val newMovements = mutableListOf<MatchedAssetMovement>()
        val duplicateMovements = mutableListOf<MatchedAssetMovement>()
        val unmatchedMovements = mutableListOf<StatementAssetMovement>()
        val seenMovements = mutableSetOf<String>()

        validStatements.flatMap { it.assetMovements }.forEach { movement ->
            val holding = holdings.firstOrNull { matchesHolding(it, movement) }
            if (holding == null) {
                unmatchedMovements += movement
            } else {
                val known = existingMovements[holding.id].orEmpty()
                val key = StatementDedupe.movementKey(holding.id, movement)
                val duplicate = key in seenMovements || known.any {
                    StatementDedupe.matchesMovement(it, movement)
                }
                val matched = MatchedAssetMovement(
                    holdingId = holding.id,
                    holdingLabel = "${holding.symbol} · ${holding.name}",
                    movement = movement,
                )
                if (duplicate) {
                    duplicateMovements += matched
                } else {
                    newMovements += matched
                    seenMovements += key
                }
            }
        }

        // Balances and positions are only applied when the report is not older
        // than the current manual valuation (or the latest stored quote).
        val warnings = validStatements.flatMap { it.warnings }.toMutableList()

        val balanceCandidates = mutableListOf<MatchedStatementBalance>()
        val skippedBalances = mutableListOf<MatchedStatementBalance>()
        validStatements.flatMap { it.balances }.forEach { balance ->
            val holding = holdings.firstOrNull {
                it.symbol.equals(balance.accountKey, ignoreCase = true)
            }
            if (holding == null) {
                warnings += "No encontré la cuenta ${balance.accountKey} para actualizar el saldo."
                return@forEach
            }
            val matched = MatchedStatementBalance(
                holdingId = holding.id,
                holdingLabel = "${holding.symbol} · ${holding.name}",
                balance = balance,
            )
            val manualDate = PortfolioReconciliationEngine.manualValuationDate(holding.notes)
            if (manualDate != null && balance.date.isBefore(manualDate)) {
                skippedBalances += matched
                warnings += "El saldo de ${holding.symbol} del ${balance.date} es anterior al ajuste " +
                    "manual del ${manualDate}; se omite para no pisar un dato más nuevo."
            } else {
                balanceCandidates += matched
            }
        }

        // When several reports of the same account are imported together, only
        // the newest balance is applied; an older file must never overwrite it.
        val newBalances = mutableListOf<MatchedStatementBalance>()
        balanceCandidates.groupBy { it.holdingId }.values.forEach { group ->
            val newest = group.maxByOrNull { it.balance.date } ?: return@forEach
            group.forEach { candidate ->
                when {
                    candidate === newest -> newBalances += candidate
                    candidate.balance.date.isBefore(newest.balance.date) -> {
                        skippedBalances += candidate
                        warnings += "El saldo de ${candidate.holdingLabel} del " +
                            "${candidate.balance.date} es anterior al del ${newest.balance.date} " +
                            "en esta importación; se omite."
                    }
                }
            }
        }

        val latestQuoteDateByMarket = instrumentQuoteDao.getAll()
            .groupBy { it.marketKey }
            .mapValues { (_, quotes) -> quotes.maxOf { it.dateEpochDay } }

        val positionCandidates = mutableListOf<MatchedStatementPosition>()
        val skippedPositions = mutableListOf<MatchedStatementPosition>()
        validStatements.flatMap { it.positions }.forEach { position ->
            val holding = matchPositionHolding(holdings, position)
            if (holding == null) {
                warnings += "No encontré el activo ${position.symbol} para actualizar la tenencia."
                return@forEach
            }
            val matched = MatchedStatementPosition(
                holdingId = holding.id,
                holdingLabel = "${holding.symbol} · ${holding.name}",
                position = position,
            )
            val manualDate = PortfolioReconciliationEngine.manualValuationDate(holding.notes)
            val latestQuote = holding.marketKey
                .takeIf { it.isNotBlank() }
                ?.let { latestQuoteDateByMarket[it] }
            val latestKnown = listOfNotNull(manualDate?.toEpochDay(), latestQuote).maxOrNull()
            if (latestKnown != null && position.date.toEpochDay() < latestKnown) {
                skippedPositions += matched
                warnings += "La tenencia de ${holding.symbol} del ${position.date} es anterior al " +
                    "dato más nuevo (${LocalDate.ofEpochDay(latestKnown)}); se omite."
            } else {
                positionCandidates += matched
            }
        }

        val newPositions = mutableListOf<MatchedStatementPosition>()
        positionCandidates.groupBy { it.holdingId }.values.forEach { group ->
            val newest = group.maxByOrNull { it.position.date } ?: return@forEach
            group.forEach { candidate ->
                when {
                    candidate === newest -> newPositions += candidate
                    candidate.position.date.isBefore(newest.position.date) -> {
                        skippedPositions += candidate
                        warnings += "La tenencia de ${candidate.holdingLabel} del " +
                            "${candidate.position.date} es anterior a la del " +
                            "${newest.position.date} en esta importación; se omite."
                    }
                }
            }
        }

        val existingCategoryKeys = existingCategories
            .map { SplitHomeParser.normalize(it.name) }
            .toSet()
        val newCategories = newExpenses
            .map { it.categoryName }
            .distinct()
            .filter { SplitHomeParser.normalize(it) !in existingCategoryKeys }

        StatementImportPreview(
            statements = statements,
            newExpenses = newExpenses,
            duplicateExpenses = duplicateExpenses,
            newMovements = newMovements,
            duplicateMovements = duplicateMovements,
            unmatchedMovements = unmatchedMovements,
            newBalances = newBalances,
            skippedBalances = skippedBalances,
            newPositions = newPositions,
            skippedPositions = skippedPositions,
            cards = parsedCards.distinctBy { StatementDedupe.searchable(it.cardName) },
            newCategories = newCategories,
            totalNewExpenseCents = newExpenses.sumOf { it.amountCents },
            totalNewMovementCents = newMovements.sumOf { abs(it.movement.signedAmountCents) },
            warnings = warnings,
            errors = parseErrors,
        )
    }

    override suspend fun importStatements(preview: StatementImportPreview): StatementImportReport = withContext(io) {
        if (!preview.canImport) {
            return@withContext StatementImportReport(
                duplicateExpensesSkipped = preview.duplicateExpenses.size,
                duplicateMovementsSkipped = preview.duplicateMovements.size,
                unmatchedMovementsSkipped = preview.unmatchedMovements.size,
                warnings = listOf("No hay datos nuevos para importar."),
            )
        }

        val report = db.withTransaction { writeStatements(preview) }
        widgetRefresher.refresh()
        report
    }

    private fun parseStatementFile(file: StatementFile): ParsedStatement {
        val bytes = file.bytes
        if (bytes.isEmpty()) {
            return ParsedStatement(
                source = StatementSource.UNKNOWN,
                fileName = file.fileName,
                errors = listOf("El archivo está vacío."),
            )
        }

        val isZip = bytes.size >= 2 &&
            bytes[0] == 'P'.code.toByte() &&
            bytes[1] == 'K'.code.toByte()
        if (isZip) {
            val sheets = runCatching { XlsxReader.read(bytes) }.getOrElse { error ->
                return ParsedStatement(
                    source = StatementSource.UNKNOWN,
                    fileName = file.fileName,
                    errors = listOf(error.message ?: "No pude abrir la planilla."),
                )
            }
            val rows = sheets.firstOrNull()?.rows.orEmpty()
            val looksGalicia = SplitHomeParser.normalize(file.fileName).contains("galicia") ||
                rows.any { row ->
                    row.any { cell ->
                        val normalized = SplitHomeParser.normalize(cell)
                        normalized.contains("pago de servicios") ||
                            normalized.contains("banco galicia")
                    }
                }
            return if (looksGalicia) {
                GaliciaStatementParser.parse(rows, file.fileName)
            } else {
                ParsedStatement(
                    source = StatementSource.UNKNOWN,
                    fileName = file.fileName,
                    errors = listOf("La planilla no parece un reporte de Galicia."),
                )
            }
        }

        val isPdf = bytes.size >= 4 &&
            bytes[0] == '%'.code.toByte() &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'D'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        val text = if (isPdf) extractPdfText(bytes) else bytes.toString(Charsets.UTF_8)
        if (text.isBlank()) {
            return ParsedStatement(
                source = StatementSource.UNKNOWN,
                fileName = file.fileName,
                errors = listOf("No pude extraer texto del PDF."),
            )
        }

        val source = StatementParser.detectSource(text, file.fileName)
            ?: return ParsedStatement(
                source = StatementSource.UNKNOWN,
                fileName = file.fileName,
                errors = listOf("No pude reconocer el banco, billetera o bróker del reporte."),
            )
        return StatementParser.parse(text, file.fileName, source)
    }

    private fun extractPdfText(bytes: ByteArray): String {
        val temp = runCatching {
            File.createTempFile("smartinvest-statement-", ".pdf", context.cacheDir)
        }.getOrNull() ?: return ""
        return try {
            temp.writeBytes(bytes)
            ReceiptTextExtractor.extract(context, temp)
        } catch (_: Exception) {
            ""
        } finally {
            temp.delete()
        }
    }

    private suspend fun writeStatements(preview: StatementImportPreview): StatementImportReport {
        val members = memberDao.getAll()
        val primary = members.firstOrNull { it.isCurrentUser }
            ?: createMember(name = "Vos", isCurrentUser = true)

        val categoryIndex = categoryDao.getAll()
            .associateBy { SplitHomeParser.normalize(it.name) }
            .toMutableMap()
        var nextSortOrder = (categoryIndex.values.maxOfOrNull { it.sortOrder } ?: 0) + 1
        val createdCategories = mutableListOf<String>()

        suspend fun categoryId(name: String): Long {
            val key = SplitHomeParser.normalize(name)
            categoryIndex[key]?.let { return it.id }
            val (emoji, color) = categoryPreset(name)
            val id = categoryDao.insert(
                CategoryEntity(
                    name = name,
                    emoji = emoji,
                    colorHex = color,
                    sortOrder = nextSortOrder++,
                ),
            )
            val entity = requireNotNull(categoryDao.getById(id))
            categoryIndex[key] = entity
            createdCategories += name
            return id
        }

        // Create (or reuse) the credit cards named in the statements.
        val cardIndex = cardDao.getAll()
            .associateBy { StatementDedupe.searchable(it.name) }
            .toMutableMap()
        preview.cards.forEach { card ->
            val key = StatementDedupe.searchable(card.cardName)
            if (cardIndex.containsKey(key)) return@forEach
            val id = cardDao.upsert(
                CreditCardEntity(
                    name = card.cardName,
                    issuer = "Galicia",
                    brand = card.brand,
                    closingDay = card.closingDate.dayOfMonth,
                    dueDay = card.dueDate.dayOfMonth,
                    colorHex = if (card.brand == "MASTERCARD") "#111827" else "#1A1F71",
                    isActive = true,
                ),
            )
            cardIndex[key] = requireNotNull(cardDao.getById(id))
        }

        val now = System.currentTimeMillis()
        var expenseTotal = 0L
        var installmentsCreated = 0

        preview.newExpenses.forEach { expense ->
            require(expense.amountCents > 0L) { "Monto inválido en \"${expense.description}\"" }
            val isCard = expense.source == StatementSource.CREDIT_CARD
            val cardId = if (isCard) {
                cardIndex[StatementDedupe.searchable(expense.cardName)]?.id
            } else {
                null
            }
            val firstMonth = if (isCard) {
                expense.firstInstallmentMonth ?: YearMonth.from(expense.date)
            } else {
                YearMonth.from(expense.date)
            }
            val expenseId = expenseDao.insert(
                ExpenseEntity(
                    description = expense.description,
                    totalAmountCents = expense.amountCents,
                    dateEpochDay = expense.date.toEpochDay(),
                    month = YearMonth.from(expense.date).toString(),
                    categoryId = categoryId(expense.categoryName),
                    paidByMemberId = primary.id,
                    paymentMethod = expense.paymentMethod,
                    creditCardId = cardId,
                    installments = expense.installments,
                    firstInstallmentMonth = if (isCard) firstMonth.toString() else null,
                    notes = expense.notes.ifBlank { "Importado de ${expense.source.label}" },
                    scope = ExpenseScope.OWN,
                    createdAt = now,
                ),
            )
            expenseTotal += expense.amountCents

            if (isCard) {
                val currentInstMonth = expense.cardClosingDate?.let { closing ->
                    if (closing.dayOfMonth <= 5) {
                        YearMonth.from(closing).minusMonths(1)
                    } else {
                        YearMonth.from(closing)
                    }
                } ?: firstMonth.plusMonths((expense.installments - 1).toLong())
                val schedule = InstallmentEngine.schedule(
                    totalCents = expense.amountCents,
                    installments = expense.installments,
                    firstInstallmentMonth = firstMonth,
                )
                installmentDao.insertAll(
                    schedule.map { slice ->
                        val paid = slice.dueMonth <= currentInstMonth
                        InstallmentEntity(
                            expenseId = expenseId,
                            creditCardId = cardId,
                            number = slice.number,
                            count = slice.count,
                            dueMonth = slice.dueMonth.toString(),
                            amountCents = slice.amountCents,
                            isPaid = paid,
                            paidAt = if (paid) now else null,
                        )
                    },
                )
                installmentsCreated += schedule.size
            }
        }

        val updatedHoldings = mutableListOf<String>()
        var movementTotal = 0L

        preview.newMovements.groupBy { it.holdingId }.forEach { (holdingId, matchedList) ->
            val holding = holdingDao.getById(holdingId) ?: return@forEach
            val existingLines = holding.notes.lineSequence()
                .map { it.trim() }
                .filter { line -> BrokerMovementImporter.parseMovementNotes(line).isNotEmpty() }
                .toList()
            val newLines = matchedList.map { matched ->
                val movement = matched.movement
                BrokerMovementImporter.formatMovementNoteLine(
                    date = movement.date,
                    signedAmountCents = movement.signedAmountCents,
                    currency = movement.currency,
                    note = movement.operationCode,
                    quantityDelta = movement.quantity,
                )
            }
            val allLines = (existingLines + newLines).distinct()
            val manualDate = PortfolioReconciliationEngine.manualValuationDate(holding.notes)
            val accountTag = when (matchedList.first().movement.source) {
                StatementSource.IEB -> "IEB"
                StatementSource.ECO_VALORES -> "ECOVALORES"
                StatementSource.MERCADO_PAGO -> "MERCADO PAGO"
                StatementSource.GALICIA -> "GALICIA"
                StatementSource.CREDIT_CARD -> ""
                StatementSource.UNKNOWN -> ""
            }
            val newNotes = PortfolioReconciliationEngine.composeNotes(
                existingNotes = holding.notes,
                accountTag = accountTag,
                movementsBlock = allLines.joinToString("\n"),
                manualLocked = manualDate != null,
                manualDate = manualDate ?: LocalDate.of(2026, 11, 14),
            )
            holdingDao.upsert(holding.copy(notes = newNotes))
            if (holding.symbol !in updatedHoldings) updatedHoldings += holding.symbol
            movementTotal += matchedList.sumOf { abs(it.movement.signedAmountCents) }
        }

        var balancesUpdated = 0
        preview.newBalances.forEach { matched ->
            val holding = holdingDao.getById(matched.holdingId) ?: return@forEach
            val balance = matched.balance
            holdingDao.upsert(
                holding.copy(
                    currentValueCents = balance.amountCents,
                    costCents = if (holding.isWallet) balance.amountCents else holding.costCents,
                    notes = PortfolioReconciliationEngine.withManualValuationLock(
                        notes = holding.notes,
                        locked = true,
                        date = balance.date,
                    ),
                ),
            )
            balancesUpdated++
            if (holding.symbol !in updatedHoldings) updatedHoldings += holding.symbol
        }

        var positionsUpdated = 0
        preview.newPositions.forEach { matched ->
            val holding = holdingDao.getById(matched.holdingId) ?: return@forEach
            val position = matched.position
            holdingDao.upsert(
                holding.copy(
                    currentValueCents = position.valueCents,
                    quantity = position.quantity ?: holding.quantity,
                    notes = PortfolioReconciliationEngine.withManualValuationLock(
                        notes = holding.notes,
                        locked = true,
                        date = position.date,
                    ),
                ),
            )
            positionsUpdated++
            if (holding.symbol !in updatedHoldings) updatedHoldings += holding.symbol
        }

        return StatementImportReport(
            expensesImported = preview.newExpenses.size,
            expenseTotalCents = expenseTotal,
            movementsImported = preview.newMovements.size,
            movementTotalCents = movementTotal,
            duplicateExpensesSkipped = preview.duplicateExpenses.size,
            duplicateMovementsSkipped = preview.duplicateMovements.size,
            unmatchedMovementsSkipped = preview.unmatchedMovements.size,
            categoriesCreated = createdCategories.toList(),
            holdingsUpdated = updatedHoldings,
            balancesUpdated = balancesUpdated,
            positionsUpdated = positionsUpdated,
            balancesSkipped = preview.skippedBalances.size,
            positionsSkipped = preview.skippedPositions.size,
            installmentsCreated = installmentsCreated,
            cardsDetected = preview.cards.map { it.cardName }.distinct(),
            warnings = preview.errors + preview.warnings,
        )
    }

    private fun matchesHolding(holding: HoldingEntity, movement: StatementAssetMovement): Boolean {
        val symbol = movement.symbol.uppercase(Locale.ROOT)
        val holdingSymbol = holding.symbol.uppercase(Locale.ROOT)
        val marketKey = holding.marketKey.uppercase(Locale.ROOT)

        if (movement.source == StatementSource.ECO_VALORES || symbol == "ADCAP-BAL3") {
            return holdingSymbol.contains("ADCAP") ||
                marketKey.contains("1402:4070") ||
                StatementDedupe.searchable(holding.name).contains("balanceado")
        }
        if (symbol == "MM-PESOS") {
            val label = StatementDedupe.searchable("${holding.symbol} ${holding.name}")
            return label.contains("mm pesos") ||
                label.contains("money market") ||
                label.contains("ciclo nova")
        }
        if (holdingSymbol == symbol) return true
        if (holdingSymbol.isNotBlank() && symbol.isNotBlank() &&
            (holdingSymbol.startsWith(symbol) || symbol.startsWith(holdingSymbol))
        ) {
            return true
        }
        return marketKey == symbol || marketKey.endsWith(":$symbol")
    }

    /**
     * Links a broker position to its holding. Exact symbol wins so `AO27` never
     * matches `AO27D`; the market key is only a fallback.
     */
    private fun matchPositionHolding(
        holdings: List<HoldingEntity>,
        position: StatementPosition,
    ): HoldingEntity? {
        val symbol = position.symbol.uppercase(Locale.ROOT)
        holdings.firstOrNull { it.symbol.uppercase(Locale.ROOT) == symbol }?.let { return it }
        return holdings.firstOrNull { holding ->
            val marketKey = holding.marketKey.uppercase(Locale.ROOT)
            marketKey == symbol || marketKey.endsWith(":$symbol")
        }
    }

    private fun parse(bytes: ByteArray): SplitHomeParseResult {
        val sheets = XlsxReader.read(bytes).associate { it.name to it.rows }
        return SplitHomeParser.parse(sheets)
    }

    private suspend fun insert(parsed: SplitHomeParseResult): SplitHomeImportReport {
        val members = memberDao.getAll()
        val primary = members.firstOrNull { it.isCurrentUser }
            ?: createMember(name = "Vos", isCurrentUser = true)
        val secondary = members.firstOrNull {
            !it.isCurrentUser && SplitHomeParser.normalize(it.name).contains("mama")
        } ?: members.firstOrNull { !it.isCurrentUser }
            ?: createMember(name = "Mamá", isCurrentUser = false)

        val categoryIndex = categoryDao.getAll()
            .associateBy { SplitHomeParser.normalize(it.name) }
            .toMutableMap()
        var nextSortOrder = (categoryIndex.values.maxOfOrNull { it.sortOrder } ?: 0) + 1
        val createdCategories = mutableListOf<String>()

        suspend fun categoryId(name: String): Long {
            val key = SplitHomeParser.normalize(name)
            categoryIndex[key]?.let { return it.id }
            val (emoji, color) = categoryPreset(name)
            val id = categoryDao.insert(
                CategoryEntity(
                    name = name,
                    emoji = emoji,
                    colorHex = color,
                    sortOrder = nextSortOrder++,
                ),
            )
            val entity = requireNotNull(categoryDao.getById(id))
            categoryIndex[key] = entity
            createdCategories += name
            return id
        }

        val card = if (parsed.expenses.any { it.isInstallmentPurchase }) {
            cardDao.getAll().firstOrNull { it.name == IMPORTED_CARD_NAME }
                ?: run {
                    val id = cardDao.upsert(
                        CreditCardEntity(
                            name = IMPORTED_CARD_NAME,
                            issuer = "SplitHome",
                            brand = "",
                            closingDay = 31,
                            dueDay = 10,
                            colorHex = "#38BDF8",
                            isActive = true,
                        ),
                    )
                    requireNotNull(cardDao.getById(id))
                }
        } else {
            null
        }

        val now = System.currentTimeMillis()

        var installmentsCreated = 0
        parsed.expenses.forEach { row ->
            val totalCents = row.totalCents
            require(totalCents > 0) { "Monto inválido en \"${row.description}\"" }

            val method = when {
                row.isInstallmentPurchase -> ExpensePaymentMethod.CREDIT
                else -> ExpensePaymentMethod.CASH
            }
            val paidBy = if (row.payer == SplitHomePayer.SECONDARY) secondary.id else primary.id
            val firstMonth = if (method == ExpensePaymentMethod.CREDIT) {
                val closingDay = requireNotNull(card).closingDay
                CardCycleResolver.firstInstallmentMonth(row.date, closingDay)
            } else {
                YearMonth.from(row.date)
            }

            val expenseId = expenseDao.insert(
                ExpenseEntity(
                    description = row.description,
                    totalAmountCents = totalCents,
                    dateEpochDay = row.date.toEpochDay(),
                    month = firstMonth.toString(),
                    categoryId = categoryId(row.categoryName),
                    paidByMemberId = paidBy,
                    paymentMethod = method,
                    creditCardId = if (method == ExpensePaymentMethod.CREDIT) card?.id else null,
                    installments = if (row.isInstallmentPurchase) row.installments else 1,
                    firstInstallmentMonth = if (method == ExpensePaymentMethod.CREDIT) {
                        firstMonth.toString()
                    } else {
                        null
                    },
                    notes = "Importado de SplitHome",
                    createdAt = now,
                ),
            )

            if (row.isInstallmentPurchase) {
                val schedule = InstallmentEngine.schedule(
                    totalCents = totalCents,
                    installments = row.installments,
                    firstInstallmentMonth = firstMonth,
                )
                installmentDao.insertAll(
                    schedule.map { slice ->
                        InstallmentEntity(
                            expenseId = expenseId,
                            creditCardId = card?.id,
                            number = slice.number,
                            count = slice.count,
                            dueMonth = slice.dueMonth.toString(),
                            amountCents = slice.amountCents,
                        )
                    },
                )
                installmentsCreated += schedule.size
            }
        }

        return SplitHomeImportReport(
            expensesImported = parsed.expenses.size,
            generatedInstallments = installmentsCreated,
            fundInitialCents = parsed.fundInitialCents,
            fundPurchasesCents = parsed.fundPurchaseCents,
            registeredTotalCents = parsed.totalCents,
            installmentPurchaseTotalCents = parsed.expenses
                .filter { it.isInstallmentPurchase }
                .sumOf { it.totalCents },
            categoriesCreated = createdCategories.toList(),
            warnings = parsed.warnings,
        )
    }

    private suspend fun createMember(name: String, isCurrentUser: Boolean): MemberEntity {
        val id = memberDao.insert(
            MemberEntity(
                name = name,
                isCurrentUser = isCurrentUser,
                colorHex = if (isCurrentUser) "#22C55E" else "#A78BFA",
                isActive = true,
            ),
        )
        return requireNotNull(memberDao.getById(id))
    }

    private fun categoryPreset(name: String): Pair<String, String> =
        when (SplitHomeParser.normalize(name)) {
            "servicios" -> "🧾" to "#38BDF8"
            "mantenimiento" -> "🔧" to "#F59E0B"
            "comida", "supermercado" -> "🛒" to "#22C55E"
            "limpieza" -> "🧹" to "#A78BFA"
            "sueldos" -> "💼" to "#F87171"
            "equipamiento" -> "🛋️" to "#FBBF24"
            "transferencias" -> "🔁" to "#38BDF8"
            "transporte" -> "🚌" to "#F59E0B"
            "salud" -> "💊" to "#F87171"
            "otros" -> "📦" to "#94A3B8"
            else -> "🏠" to "#38BDF8"
        }

    private companion object {
        const val IMPORTED_CARD_NAME = "SplitHome (importada)"
    }
}
