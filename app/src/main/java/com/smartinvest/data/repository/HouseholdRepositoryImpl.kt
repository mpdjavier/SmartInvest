package com.smartinvest.data.repository

import androidx.room.withTransaction
import com.smartinvest.core.time.DateUtils
import com.smartinvest.data.local.AppDatabase
import com.smartinvest.data.local.dao.CategoryDao
import com.smartinvest.data.local.dao.CreditCardDao
import com.smartinvest.data.local.dao.ExpenseDao
import com.smartinvest.data.local.dao.FundMovementDao
import com.smartinvest.data.local.dao.HoldingDao
import com.smartinvest.data.local.dao.HoldingMovementDao
import com.smartinvest.data.local.dao.InstallmentDao
import com.smartinvest.data.local.dao.MemberDao
import com.smartinvest.data.local.dao.SettlementDao
import com.smartinvest.data.local.entity.CategoryEntity
import com.smartinvest.data.local.entity.CreditCardEntity
import com.smartinvest.data.local.entity.ExpenseEntity
import com.smartinvest.data.local.entity.FundMovementEntity
import com.smartinvest.data.local.entity.HoldingMovementEntity
import com.smartinvest.data.local.entity.InstallmentEntity
import com.smartinvest.data.local.entity.MemberEntity
import com.smartinvest.data.local.entity.SettlementEntity
import com.smartinvest.data.mapper.toDomain
import com.smartinvest.data.mapper.toEntity
import com.smartinvest.data.mapper.toMonthlyItem
import com.smartinvest.data.widget.WidgetRefresher
import com.smartinvest.di.IoDispatcher
import com.smartinvest.domain.engine.CardCycleResolver
import com.smartinvest.domain.engine.HoldingMovementEngine
import com.smartinvest.domain.engine.InstallmentEngine
import com.smartinvest.domain.model.CreditCard
import com.smartinvest.domain.model.ExpensePaymentMethod
import com.smartinvest.domain.model.ExpenseRecord
import com.smartinvest.domain.model.ExpenseScope
import com.smartinvest.domain.model.FundMovement
import com.smartinvest.domain.model.FundMovementType
import com.smartinvest.domain.model.HoldingMovementType
import com.smartinvest.domain.model.HouseholdCategory
import com.smartinvest.domain.model.HouseholdMember
import com.smartinvest.domain.model.MonthlyExpenseItem
import com.smartinvest.domain.model.RegisteredSettlement
import com.smartinvest.domain.model.YearMonthRange
import com.smartinvest.domain.repository.EditableExpense
import com.smartinvest.domain.repository.HouseholdRepository
import com.smartinvest.domain.repository.NewExpense
import com.smartinvest.domain.repository.NewFundMovement
import com.smartinvest.domain.repository.NewSettlement
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.YearMonth
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HouseholdRepositoryImpl @Inject constructor(
    private val db: AppDatabase,
    private val memberDao: MemberDao,
    private val categoryDao: CategoryDao,
    private val cardDao: CreditCardDao,
    private val expenseDao: ExpenseDao,
    private val installmentDao: InstallmentDao,
    private val fundDao: FundMovementDao,
    private val holdingDao: HoldingDao,
    private val holdingMovementDao: HoldingMovementDao,
    private val settlementDao: SettlementDao,
    private val widgetRefresher: WidgetRefresher,
    @IoDispatcher private val io: CoroutineDispatcher,
) : HouseholdRepository {

    override fun observeMembers(): Flow<List<HouseholdMember>> =
        memberDao.observeAll()
            .mapEach { it.toDomain() }
            .flowOn(io)

    override fun observeCategories(includeArchived: Boolean): Flow<List<HouseholdCategory>> {
        val source = if (includeArchived) categoryDao.observeAll() else categoryDao.observeActive()
        return source.mapEach { it.toDomain() }.flowOn(io)
    }

    override fun observeCards(includeInactive: Boolean): Flow<List<CreditCard>> {
        val source = if (includeInactive) cardDao.observeAll() else cardDao.observeActive()
        return source.mapEach { it.toDomain() }.flowOn(io)
    }

    override fun observeMonthlyExpenses(month: YearMonth): Flow<List<MonthlyExpenseItem>> {
        val cash = expenseDao.observeCashForMonth(month.toString())
        val installments = expenseDao.observeInstallmentRows(month.toString())
        return combine(cash, installments, cardDao.observeAll()) { cashRows, installmentRows, cardRows ->
            val today = DateUtils.today()
            val currentMonth = YearMonth.from(today)
            val cardsById = cardRows.associateBy { it.id }
            val items = cashRows.map { row ->
                row.toMonthlyItem(
                    month = month,
                    isStatementPayment = isCardStatementPayment(
                        description = row.description,
                        paymentMethod = row.paymentMethod,
                        cards = cardRows,
                    ),
                )
            } +
                installmentRows.map { row ->
                    val card = row.creditCardId?.let(cardsById::get)
                    val closingDate = card?.let { CardCycleResolver.closingDate(month, it.closingDay) }
                    // Only the running month waits for the closing date: past statements are
                    // already closed and future months keep their full projected installments.
                    val pendingClose = month == currentMonth &&
                        closingDate != null &&
                        today.isBefore(closingDate)
                    row.toMonthlyItem(
                        cardClosingDate = closingDate,
                        pendingClose = pendingClose,
                    )
                }
            items
                // A given expense can only impact the month once. This also protects
                // the LazyColumn keys if a restored backup carries stray installments.
                .distinctBy { it.expenseId to it.installmentId }
                .sortedWith(compareByDescending<MonthlyExpenseItem> { it.date }.thenByDescending { it.expenseId })
        }.flowOn(io)
    }

    override fun observeExpenseDescriptions(): Flow<List<String>> =
        expenseDao.observeDescriptions().flowOn(io)

    override fun observeExpenseRecords(range: YearMonthRange): Flow<List<ExpenseRecord>> =
        combine(
            expenseDao.observeExpenseRecords(range.from.toString(), range.to.toString()),
            cardDao.observeAll(),
        ) { rows, cards ->
            rows.asSequence()
                .filterNot { row ->
                    isCardStatementPayment(
                        description = row.description,
                        paymentMethod = ExpensePaymentMethod.fromDb(row.paymentMethod),
                        cards = cards,
                    )
                }
                .map { it.toDomain() }
                .toList()
        }.flowOn(io)

    /**
     * A "Pagar resumen" expense settles card installments that were already recorded,
     * so counting it again would double the household spend. It is recognized by the
     * generated description ("Resumen <tarjeta>") plus the matching card name.
     */
    private fun isCardStatementPayment(
        description: String,
        paymentMethod: ExpensePaymentMethod,
        cards: List<CreditCardEntity>,
    ): Boolean {
        if (paymentMethod == ExpensePaymentMethod.CREDIT) return false
        val clean = description.trim()
        if (!clean.startsWith("Resumen ", ignoreCase = true)) return false
        val label = clean.substringAfter(' ', "").trim()
        if (label.equals("de tarjeta", ignoreCase = true)) return true
        return cards.any { card ->
            val name = card.name.trim()
            name.isNotBlank() && (
                clean.contains(name, ignoreCase = true) ||
                    (label.isNotBlank() && name.contains(label, ignoreCase = true))
                )
        }
    }

    override fun observeFundMovements(month: YearMonth): Flow<List<FundMovement>> =
        fundDao.observeForMonth(month.toString())
            .mapEach { it.toDomain() }
            .flowOn(io)

    override fun observeSettlements(month: YearMonth): Flow<List<RegisteredSettlement>> =
        settlementDao.observeForMonth(month.toString())
            .mapEach { it.toDomain() }
            .flowOn(io)

    /**
     * Every shared expense occurrence that has already impacted (up to the current
     * month), including past installments. Future card installments are excluded
     * because they are not debt yet, and the running statement keeps its pending-close
     * flag so the accumulated total follows the same policy as the monthly card.
     */
    override fun observeAllMonthlyExpenses(): Flow<List<MonthlyExpenseItem>> =
        combine(
            expenseDao.observeAll(),
            expenseDao.observeAllInstallmentRows(),
            cardDao.observeAll(),
        ) { expenseRows, installmentRows, cardRows ->
            val today = DateUtils.today()
            val currentMonth = YearMonth.from(today)
            val cardsById = cardRows.associateBy { it.id }

            val cashItems = expenseRows
                .filter { it.paymentMethod != ExpensePaymentMethod.CREDIT }
                .filter { YearMonth.parse(it.month) <= currentMonth }
                .map { row ->
                    val month = YearMonth.parse(row.month)
                    row.toMonthlyItem(
                        month = month,
                        isStatementPayment = isCardStatementPayment(
                            description = row.description,
                            paymentMethod = row.paymentMethod,
                            cards = cardRows,
                        ),
                    )
                }

            val installmentItems = installmentRows
                .filter { YearMonth.parse(it.dueMonth) <= currentMonth }
                .map { row ->
                    val dueMonth = YearMonth.parse(row.dueMonth)
                    val card = row.creditCardId?.let(cardsById::get)
                    val closingDate = card?.let { CardCycleResolver.closingDate(dueMonth, it.closingDay) }
                    val pendingClose = dueMonth == currentMonth &&
                        closingDate != null &&
                        today.isBefore(closingDate)
                    row.toMonthlyItem(
                        cardClosingDate = closingDate,
                        pendingClose = pendingClose,
                    )
                }

            (cashItems + installmentItems)
                .distinctBy { it.expenseId to it.installmentId }
                .sortedWith(compareByDescending<MonthlyExpenseItem> { it.date }.thenByDescending { it.expenseId })
        }.flowOn(io)

    override fun observeAllFundMovements(): Flow<List<FundMovement>> =
        fundDao.observeAll()
            .mapEach { it.toDomain() }
            .flowOn(io)

    override fun observeAllSettlements(): Flow<List<RegisteredSettlement>> =
        settlementDao.observeAll()
            .mapEach { it.toDomain() }
            .flowOn(io)

    override fun observeFundBalance(): Flow<Long> = fundDao.observeBalance().flowOn(io)

    override suspend fun currentFundBalance(): Long = withContext(io) { fundDao.currentBalance() }

    override suspend fun addMember(name: String): Long = withContext(io) {
        val clean = name.trim()
        require(clean.isNotBlank()) { "El nombre no puede estar vacío" }
        val palette = listOf("#F59E0B", "#A78BFA", "#38BDF8", "#F472B6", "#4ADE80")
        val index = memberDao.count() % palette.size
        memberDao.insert(
            MemberEntity(
                name = clean,
                isCurrentUser = false,
                colorHex = palette[index],
                isActive = true,
            ),
        )
    }

    override suspend fun renameMember(id: Long, name: String) = withContext(io) {
        val clean = name.trim()
        require(clean.isNotBlank()) { "El nombre no puede estar vacío" }
        val member = memberDao.getById(id) ?: error("Integrante inexistente")
        memberDao.update(member.copy(name = clean))
    }

    override suspend fun setMemberActive(id: Long, active: Boolean) = withContext(io) {
        val member = memberDao.getById(id) ?: error("Integrante inexistente")
        memberDao.update(member.copy(isActive = active))
    }

    override suspend fun addCategory(name: String, emoji: String, colorHex: String): Long = withContext(io) {
        val clean = name.trim()
        require(clean.isNotBlank()) { "La categoría necesita un nombre" }
        categoryDao.insert(
            CategoryEntity(
                name = clean.take(40),
                emoji = emoji.ifBlank { "🏠" },
                colorHex = colorHex,
                sortOrder = categoryDao.count(),
            ),
        )
    }

    override suspend fun updateCategory(id: Long, name: String, emoji: String, colorHex: String) =
        withContext(io) {
            val clean = name.trim()
            require(clean.isNotBlank()) { "La categoría necesita un nombre" }
            val category = categoryDao.getById(id) ?: error("Categoría inexistente")
            categoryDao.update(category.copy(name = clean.take(40), emoji = emoji, colorHex = colorHex))
        }

    override suspend fun setCategoryArchived(id: Long, archived: Boolean) = withContext(io) {
        categoryDao.setArchived(id, archived)
    }

    override suspend fun upsertCard(card: CreditCard): Long = withContext(io) {
        require(card.name.isNotBlank()) { "La tarjeta necesita un nombre" }
        require(card.closingDay in 1..31) { "El día de cierre debe estar entre 1 y 31" }
        require(card.dueDay in 1..31) { "El día de vencimiento debe estar entre 1 y 31" }
        cardDao.upsert(card.toEntity())
    }

    override suspend fun setCardActive(id: Long, active: Boolean) = withContext(io) {
        cardDao.setActive(id, active)
    }

    override suspend fun getExpenseForEdit(expenseId: Long): EditableExpense? = withContext(io) {
        val entity = expenseDao.getById(expenseId) ?: return@withContext null
        EditableExpense(
            id = entity.id,
            description = entity.description,
            totalCents = entity.totalAmountCents,
            date = java.time.LocalDate.ofEpochDay(entity.dateEpochDay),
            categoryId = entity.categoryId,
            paidByMemberId = entity.paidByMemberId,
            paymentMethod = entity.paymentMethod,
            creditCardId = entity.creditCardId,
            installments = entity.installments.coerceAtLeast(1),
            notes = entity.notes,
            walletHoldingId = entity.walletHoldingId,
            walletValueDeltaCents = entity.walletValueDeltaCents,
            isRecurring = entity.isRecurring,
            recurrenceMonths = entity.recurrenceMonths,
            scope = entity.scope,
        )
    }

    override suspend fun addExpense(input: NewExpense): Long {
        val expenseId = withContext(io) {
            db.withTransaction {
                insertExpenseInternal(input)
            }
        }
        widgetRefresher.refresh()
        return expenseId
    }

    override suspend fun updateExpense(expenseId: Long, input: NewExpense): Long {
        val newId = withContext(io) {
            db.withTransaction {
                revertAndRemoveExpenseInternal(expenseId)
                insertExpenseInternal(input)
            }
        }
        widgetRefresher.refresh()
        return newId
    }

    private suspend fun insertExpenseInternal(input: NewExpense): Long {
        require(input.totalCents > 0) { "El monto debe ser mayor a cero" }
        require(input.description.isNotBlank()) { "Agregá una descripción" }
        require(input.installments in InstallmentEngine.MIN_INSTALLMENTS..InstallmentEngine.MAX_INSTALLMENTS) {
            "Las cuotas deben estar entre 1 y ${InstallmentEngine.MAX_INSTALLMENTS}"
        }
        val member = memberDao.getById(input.paidByMemberId) ?: error("Integrante inexistente")
        val category = categoryDao.getById(input.categoryId) ?: error("Categoría inexistente")
        require(!category.isArchived) { "La categoría está archivada" }
        require(input.scope != ExpenseScope.OTHER || input.paymentMethod == ExpensePaymentMethod.CASH) {
            "Los gastos de la otra parte se registran solo en efectivo"
        }
        val recurrenceMonths = if (input.isRecurring) input.recurrenceMonths.coerceAtLeast(1) else 1

        return when (input.paymentMethod) {
            ExpensePaymentMethod.CREDIT -> {
                val cardId = input.creditCardId ?: error("Elegí una tarjeta de crédito")
                val card = cardDao.getById(cardId) ?: error("Tarjeta inexistente")
                require(card.isActive) { "La tarjeta está desactivada" }
                val firstMonth = CardCycleResolver.firstInstallmentMonth(input.date, card.closingDay)
                val schedule = InstallmentEngine.schedule(
                    totalCents = input.totalCents,
                    installments = input.installments,
                    firstInstallmentMonth = firstMonth,
                )
                val id = expenseDao.insert(
                    ExpenseEntity(
                        description = input.description.trim(),
                        totalAmountCents = input.totalCents,
                        dateEpochDay = input.date.toEpochDay(),
                        month = firstMonth.toString(),
                        categoryId = category.id,
                        paidByMemberId = member.id,
                        paymentMethod = input.paymentMethod,
                        creditCardId = card.id,
                        installments = input.installments,
                        firstInstallmentMonth = firstMonth.toString(),
                        notes = input.notes.trim(),
                        isRecurring = input.isRecurring,
                        recurrenceMonths = recurrenceMonths,
                        scope = input.scope,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
                installmentDao.insertAll(
                    schedule.map { slice ->
                        InstallmentEntity(
                            expenseId = id,
                            creditCardId = card.id,
                            number = slice.number,
                            count = slice.count,
                            dueMonth = slice.dueMonth.toString(),
                            amountCents = slice.amountCents,
                        )
                    },
                )
                id
            }

            ExpensePaymentMethod.COMMON_FUND -> {
                val balance = fundDao.currentBalance()
                require(balance >= input.totalCents) {
                    "El fondo común no alcanza. Disponible: ${com.smartinvest.core.money.MoneyFormatter.ars(balance)}"
                }
                val month = YearMonth.from(input.date)
                val id = expenseDao.insert(
                    ExpenseEntity(
                        description = input.description.trim(),
                        totalAmountCents = input.totalCents,
                        dateEpochDay = input.date.toEpochDay(),
                        month = month.toString(),
                        categoryId = category.id,
                        paidByMemberId = member.id,
                        paymentMethod = input.paymentMethod,
                        installments = 1,
                        notes = input.notes.trim(),
                        isRecurring = input.isRecurring,
                        recurrenceMonths = recurrenceMonths,
                        scope = input.scope,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
                fundDao.insert(
                    FundMovementEntity(
                        type = FundMovementType.EXPENSE,
                        amountCents = input.totalCents,
                        dateEpochDay = input.date.toEpochDay(),
                        month = month.toString(),
                        memberId = null,
                        description = "Compra: ${input.description.trim()}",
                        expenseId = id,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
                id
            }

            ExpensePaymentMethod.WALLET_FCI -> {
                val holdingId = input.walletHoldingId ?: error("Elegí el FCI billetera")
                val holding = holdingDao.getById(holdingId) ?: error("FCI billetera inexistente")
                require(holding.isWallet) { "El FCI elegido no está marcado como billetera" }
                require(holding.currentValueCents >= input.totalCents) {
                    "El FCI billetera no alcanza. Disponible: " +
                        com.smartinvest.core.money.MoneyFormatter.ars(holding.currentValueCents)
                }
                HoldingMovementSeeder.ensureSeeded(holding.id, holdingDao, holdingMovementDao, expenseDao)
                val effect = HoldingMovementEngine.apply(
                    holding = holding.toDomain(),
                    type = HoldingMovementType.EGRESO,
                    amountCents = input.totalCents,
                )
                val quantityDelta = (holding.quantity - effect.quantity).coerceAtLeast(0.0)
                val dateLabel = input.date.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                val rescueAmountText = if (holding.currency == com.smartinvest.domain.model.CurrencyCode.USD) {
                    com.smartinvest.core.money.MoneyFormatter.usd(input.totalCents)
                } else {
                    com.smartinvest.core.money.MoneyFormatter.ars(input.totalCents)
                }
                val rescueLogLine = "$dateLabel: -$rescueAmountText (RESCATE: ${input.description.trim()})"
                val updatedHoldingNotes = if (holding.notes.isBlank()) {
                    rescueLogLine
                } else {
                    "${holding.notes.trim()}\n$rescueLogLine"
                }
                val now = System.currentTimeMillis()
                val month = YearMonth.from(input.date)
                val expenseId = expenseDao.insert(
                    ExpenseEntity(
                        description = input.description.trim(),
                        totalAmountCents = input.totalCents,
                        dateEpochDay = input.date.toEpochDay(),
                        month = month.toString(),
                        categoryId = category.id,
                        paidByMemberId = member.id,
                        paymentMethod = input.paymentMethod,
                        installments = 1,
                        notes = input.notes.trim(),
                        walletHoldingId = holding.id,
                        walletQuantityDelta = quantityDelta,
                        walletValueDeltaCents = input.totalCents,
                        isRecurring = input.isRecurring,
                        recurrenceMonths = recurrenceMonths,
                        scope = input.scope,
                        createdAt = now,
                    ),
                )
                holdingMovementDao.insert(
                    HoldingMovementEntity(
                        holdingId = holding.id,
                        type = HoldingMovementType.EGRESO,
                        amountCents = input.totalCents,
                        currency = holding.currency,
                        dateEpochDay = input.date.toEpochDay(),
                        note = "Pago: ${input.description.trim()}",
                        createdAt = now,
                        expenseId = expenseId,
                    ),
                )
                holdingDao.upsert(
                    holding.copy(
                        currentValueCents = effect.valueCents,
                        costCents = effect.costCents,
                        quantity = effect.quantity,
                        notes = updatedHoldingNotes,
                    ),
                )
                expenseId
            }

            else -> {
                val month = YearMonth.from(input.date)
                expenseDao.insert(
                    ExpenseEntity(
                        description = input.description.trim(),
                        totalAmountCents = input.totalCents,
                        dateEpochDay = input.date.toEpochDay(),
                        month = month.toString(),
                        categoryId = category.id,
                        paidByMemberId = member.id,
                        paymentMethod = input.paymentMethod,
                        installments = 1,
                        notes = input.notes.trim(),
                        isRecurring = input.isRecurring,
                        recurrenceMonths = recurrenceMonths,
                        scope = input.scope,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    override suspend fun deleteExpense(expenseId: Long) {
        withContext(io) {
            db.withTransaction {
                revertAndRemoveExpenseInternal(expenseId)
            }
        }
        widgetRefresher.refresh()
    }

    private suspend fun revertAndRemoveExpenseInternal(expenseId: Long) {
        val expense = expenseDao.getById(expenseId) ?: error("Gasto inexistente")
        if (expense.walletHoldingId != null &&
            (expense.walletQuantityDelta > 0.0 || expense.walletValueDeltaCents > 0L)
        ) {
            val holding = holdingDao.getById(expense.walletHoldingId)
            if (holding != null) {
                val dateLabel = java.time.LocalDate.ofEpochDay(expense.dateEpochDay)
                    .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                val rescueAmountText = if (holding.currency == com.smartinvest.domain.model.CurrencyCode.USD) {
                    com.smartinvest.core.money.MoneyFormatter.usd(expense.walletValueDeltaCents)
                } else {
                    com.smartinvest.core.money.MoneyFormatter.ars(expense.walletValueDeltaCents)
                }
                val rescueLogLine = "$dateLabel: -$rescueAmountText (RESCATE: ${expense.description.trim()})"
                val restoredNotes = holding.notes
                    .lineSequence()
                    .filterNot { it.trim() == rescueLogLine }
                    .joinToString("\n")
                    .trim()
                val restoredValue = holding.currentValueCents + expense.walletValueDeltaCents
                val restoredCost = if (holding.isWallet) {
                    restoredValue
                } else if (expense.walletValueDeltaCents > 0L) {
                    HoldingMovementEngine.apply(
                        holding = holding.toDomain(),
                        type = HoldingMovementType.EGRESO,
                        amountCents = expense.walletValueDeltaCents,
                        reverse = true,
                    ).costCents
                } else {
                    holding.costCents
                }
                holdingDao.upsert(
                    holding.copy(
                        quantity = holding.quantity + expense.walletQuantityDelta,
                        currentValueCents = restoredValue,
                        costCents = restoredCost,
                        notes = restoredNotes,
                    ),
                )
            }
        }
        holdingMovementDao.deleteByExpenseId(expenseId)
        fundDao.deleteForExpense(expenseId)
        installmentDao.deleteForExpense(expenseId)
        expenseDao.deleteById(expenseId)
    }

    override suspend fun setInstallmentPaid(installmentId: Long, paid: Boolean) {
        withContext(io) {
            installmentDao.setPaid(
                id = installmentId,
                paid = paid,
                paidAt = if (paid) System.currentTimeMillis() else null,
            )
        }
        widgetRefresher.refresh()
    }

    override suspend fun addFundMovement(input: NewFundMovement): Long {
        val id = withContext(io) {
            require(input.amountCents > 0) { "El monto debe ser mayor a cero" }
            require(input.type != FundMovementType.EXPENSE) {
                "Las compras con fondo se registran desde un gasto"
            }
            val member = input.memberId?.let { memberDao.getById(it) ?: error("Integrante inexistente") }
                ?: error("Elegí quién realiza el movimiento")
            if (input.type == FundMovementType.WITHDRAWAL) {
                val balance = fundDao.currentBalance()
                require(balance >= input.amountCents) {
                    "El fondo común no alcanza. Disponible: ${com.smartinvest.core.money.MoneyFormatter.ars(balance)}"
                }
            }
            val month = YearMonth.from(input.date)
            fundDao.insert(
                FundMovementEntity(
                    type = input.type,
                    amountCents = input.amountCents,
                    dateEpochDay = input.date.toEpochDay(),
                    month = month.toString(),
                    memberId = member.id,
                    description = input.description.trim().ifBlank {
                        if (input.type == FundMovementType.CONTRIBUTION) "Aporte al fondo" else "Extracción del fondo"
                    },
                    createdAt = System.currentTimeMillis(),
                ),
            )
        }
        widgetRefresher.refresh()
        return id
    }

    override suspend fun deleteFundMovement(id: Long) {
        withContext(io) {
            val movement = fundDao.getById(id) ?: error("Movimiento inexistente")
            require(movement.expenseId == null) {
                "Este movimiento pertenece a una compra. Eliminá el gasto asociado."
            }
            fundDao.deleteById(id)
        }
        widgetRefresher.refresh()
    }

    override suspend fun registerSettlement(input: NewSettlement): Long {
        val id = withContext(io) {
            require(input.amountCents >= 0) { "El monto no puede ser negativo" }
            settlementDao.insert(
                SettlementEntity(
                    month = input.month.toString(),
                    fromMemberId = input.fromMemberId,
                    fromName = input.fromName.trim(),
                    toMemberId = input.toMemberId,
                    toName = input.toName.trim(),
                    amountCents = input.amountCents,
                    dateEpochDay = input.date.toEpochDay(),
                    note = input.note.trim(),
                    createdAt = System.currentTimeMillis(),
                ),
            )
        }
        widgetRefresher.refresh()
        return id
    }

    override suspend fun deleteSettlement(id: Long) {
        withContext(io) {
            settlementDao.deleteById(id)
        }
        widgetRefresher.refresh()
    }

    private fun <T, R> Flow<List<T>>.mapEach(transform: (T) -> R): Flow<List<R>> =
        map { list -> list.map(transform) }
}
