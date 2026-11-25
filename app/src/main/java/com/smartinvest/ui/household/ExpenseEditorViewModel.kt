package com.smartinvest.ui.household

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartinvest.core.money.MoneyParser
import com.smartinvest.core.time.DateUtils
import com.smartinvest.domain.model.CreditCard
import com.smartinvest.domain.model.ExpensePaymentMethod
import com.smartinvest.domain.model.ExpenseScope
import com.smartinvest.domain.model.Holding
import com.smartinvest.domain.model.HouseholdCategory
import com.smartinvest.domain.model.HouseholdMember
import com.smartinvest.domain.repository.HouseholdRepository
import com.smartinvest.domain.repository.InvestmentRepository
import com.smartinvest.domain.repository.NewExpense
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import kotlin.math.min

data class ExpenseEditorData(
    val members: List<HouseholdMember> = emptyList(),
    val categories: List<HouseholdCategory> = emptyList(),
    val cards: List<CreditCard> = emptyList(),
    val fundBalanceCents: Long = 0,
    val walletHoldings: List<Holding> = emptyList(),
    /** Descriptions already used, most recent first, for autocomplete. */
    val previousDescriptions: List<String> = emptyList(),
)

data class ExpenseForm(
    val id: Long = 0L,
    val description: String = "",
    val amountText: String = "",
    val date: LocalDate,
    val categoryId: Long? = null,
    val paidByMemberId: Long? = null,
    val scope: ExpenseScope = ExpenseScope.SHARED,
    val paymentMethod: ExpensePaymentMethod = ExpensePaymentMethod.CASH,
    val cardId: Long? = null,
    val walletHoldingId: Long? = null,
    val installments: Int = 1,
    val notes: String = "",
    /** Marks the expense as recurring so it appears in the payment calendar with this cadence. */
    val isRecurring: Boolean = false,
    /** Months between occurrences (1 = monthly, 2 = bimonthly, 3 = quarterly, 6 = semiannual, 12 = annual). */
    val recurrenceMonths: Int = 1,
    val originalPaymentMethod: ExpensePaymentMethod? = null,
    val originalAmountCents: Long = 0L,
    val originalWalletHoldingId: Long? = null,
    val originalWalletDeltaCents: Long = 0L,
    val isSaving: Boolean = false,
    val error: String? = null,
    val saved: Boolean = false,
)

data class ExpenseEditorUiState(
    val data: ExpenseEditorData = ExpenseEditorData(),
    val form: ExpenseForm,
)

@HiltViewModel
class ExpenseEditorViewModel @Inject constructor(
    private val repository: HouseholdRepository,
    private val investments: InvestmentRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val month: YearMonth = savedStateHandle.get<String>("month")
        ?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
        ?: YearMonth.now()
    private val expenseId: Long = savedStateHandle.get<String>("expenseId")
        ?.toLongOrNull()
        ?: 0L

    private val today = DateUtils.today()
    private val defaultDate: LocalDate = if (YearMonth.from(today) == month) {
        today
    } else {
        month.atDay(min(today.dayOfMonth, month.lengthOfMonth()))
    }

    private val form = MutableStateFlow(ExpenseForm(id = expenseId, date = defaultDate))
    private var latestData = ExpenseEditorData()
    private var defaultsApplied = false

    private val baseDataFlow = combine(
        repository.observeMembers(),
        repository.observeCategories(includeArchived = false),
        repository.observeCards(includeInactive = false),
    ) { members, categories, cards ->
        ExpenseEditorData(members = members, categories = categories, cards = cards)
    }

    private val dataFlow = combine(
        baseDataFlow,
        repository.observeFundBalance(),
        investments.observeWalletHoldings(),
        repository.observeExpenseDescriptions(),
    ) { base, fundBalance, walletHoldings, previousDescriptions ->
        base.copy(
            fundBalanceCents = fundBalance,
            walletHoldings = walletHoldings,
            previousDescriptions = previousDescriptions,
        )
    }

    val uiState = combine(dataFlow, form) { data, currentForm ->
        ExpenseEditorUiState(data = data, form = currentForm)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ExpenseEditorUiState(form = ExpenseForm(id = expenseId, date = defaultDate)),
    )

    init {
        if (expenseId > 0L) {
            viewModelScope.launch {
                val existing = repository.getExpenseForEdit(expenseId)
                if (existing != null) {
                    defaultsApplied = true
                    val amountStr = String.format(
                        java.util.Locale.forLanguageTag("es-AR"),
                        "%.2f",
                        existing.totalCents / 100.0,
                    )
                    form.update { current ->
                        current.copy(
                            id = existing.id,
                            description = existing.description,
                            amountText = amountStr,
                            date = existing.date,
                            categoryId = existing.categoryId,
                            paidByMemberId = existing.paidByMemberId,
                            scope = existing.scope,
                            paymentMethod = existing.paymentMethod,
                            cardId = existing.creditCardId ?: current.cardId,
                            walletHoldingId = existing.walletHoldingId ?: current.walletHoldingId,
                            installments = existing.installments.coerceAtLeast(1),
                            notes = existing.notes,
                            isRecurring = existing.isRecurring,
                            recurrenceMonths = existing.recurrenceMonths,
                            originalPaymentMethod = existing.paymentMethod,
                            originalAmountCents = existing.totalCents,
                            originalWalletHoldingId = existing.walletHoldingId,
                            originalWalletDeltaCents = existing.walletValueDeltaCents,
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            dataFlow.collect { data ->
                latestData = data
                val currentUser = data.members.firstOrNull { it.isCurrentUser }
                    ?: data.members.firstOrNull()
                val otherUser = data.members.firstOrNull { !it.isCurrentUser }
                form.update { current ->
                    current.copy(
                        categoryId = current.categoryId
                            ?: data.categories.firstOrNull()?.id,
                        paidByMemberId = when (current.scope) {
                            ExpenseScope.OWN -> currentUser?.id ?: current.paidByMemberId
                            ExpenseScope.OTHER -> otherUser?.id ?: current.paidByMemberId
                            ExpenseScope.SHARED -> current.paidByMemberId ?: currentUser?.id
                        },
                        cardId = current.cardId ?: data.cards.firstOrNull()?.id,
                        walletHoldingId = current.walletHoldingId ?: data.walletHoldings.firstOrNull()?.id,
                        paymentMethod = when {
                            current.scope == ExpenseScope.OTHER -> ExpensePaymentMethod.CASH
                            !defaultsApplied && expenseId <= 0L && data.walletHoldings.isNotEmpty() ->
                                ExpensePaymentMethod.WALLET_FCI
                            else -> current.paymentMethod
                        },
                    )
                }
                defaultsApplied = true
            }
        }
    }

    fun setDescription(value: String) = form.update { it.copy(description = value, error = null) }
    fun setAmount(value: String) = form.update { it.copy(amountText = value, error = null) }
    fun setNotes(value: String) = form.update { it.copy(notes = value) }
    fun setDate(value: LocalDate) = form.update { it.copy(date = value) }
    fun setCategory(id: Long) = form.update { it.copy(categoryId = id) }
    fun setMember(id: Long) = form.update {
        if (it.scope == ExpenseScope.SHARED) it.copy(paidByMemberId = id) else it
    }
    fun setCard(id: Long) = form.update { it.copy(cardId = id) }

    fun setScope(scope: ExpenseScope) = form.update { current ->
        val currentUser = latestData.members.firstOrNull { it.isCurrentUser }
            ?: latestData.members.firstOrNull()
        val otherUser = latestData.members.firstOrNull { !it.isCurrentUser }
        when (scope) {
            ExpenseScope.SHARED -> current.copy(scope = scope, error = null)
            ExpenseScope.OWN -> current.copy(
                scope = scope,
                paidByMemberId = currentUser?.id ?: current.paidByMemberId,
                error = null,
            )
            ExpenseScope.OTHER -> current.copy(
                scope = scope,
                paidByMemberId = otherUser?.id ?: current.paidByMemberId,
                paymentMethod = ExpensePaymentMethod.CASH,
                installments = 1,
                error = null,
            )
        }
    }

    fun setPaymentMethod(method: ExpensePaymentMethod) = form.update {
        val effective = if (it.scope == ExpenseScope.OTHER) ExpensePaymentMethod.CASH else method
        it.copy(
            paymentMethod = effective,
            installments = if (effective == ExpensePaymentMethod.CREDIT) it.installments.coerceAtLeast(1) else 1,
            walletHoldingId = if (effective == ExpensePaymentMethod.WALLET_FCI) {
                it.walletHoldingId ?: latestData.walletHoldings.firstOrNull()?.id
            } else {
                it.walletHoldingId
            },
            error = null,
        )
    }

    fun setWalletHolding(id: Long) = form.update { it.copy(walletHoldingId = id, error = null) }

    fun setInstallments(count: Int) = form.update { it.copy(installments = count.coerceIn(1, 60)) }

    fun setRecurring(value: Boolean) = form.update { it.copy(isRecurring = value) }

    fun setRecurrenceMonths(months: Int) =
        form.update { it.copy(recurrenceMonths = months.coerceAtLeast(1)) }

    fun clearError() = form.update { it.copy(error = null) }

    fun save() {
        val current = form.value
        if (current.isSaving || current.saved) return

        val amount = MoneyParser.parseToCents(current.amountText)
        if (current.description.isBlank()) {
            form.update { it.copy(error = "Agregá una descripción") }
            return
        }
        if (amount == null || amount <= 0) {
            form.update { it.copy(error = "Ingresá un monto válido") }
            return
        }
        val categoryId = current.categoryId
        if (categoryId == null) {
            form.update { it.copy(error = "Elegí una categoría") }
            return
        }
        val memberId = current.paidByMemberId
        if (memberId == null) {
            form.update { it.copy(error = "Elegí quién pagó") }
            return
        }
        if (current.scope == ExpenseScope.OTHER && latestData.members.none { !it.isCurrentUser }) {
            form.update {
                it.copy(error = "Cargá otro integrante para registrar gastos de la otra parte")
            }
            return
        }
        // Personal expenses of the other party are cash-only by design.
        val method = if (current.scope == ExpenseScope.OTHER) {
            ExpensePaymentMethod.CASH
        } else {
            current.paymentMethod
        }
        if (method == ExpensePaymentMethod.CREDIT && current.cardId == null) {
            form.update { it.copy(error = "Elegí una tarjeta de crédito") }
            return
        }
        val effectiveFundBalance = latestData.fundBalanceCents +
            if (current.originalPaymentMethod == ExpensePaymentMethod.COMMON_FUND) current.originalAmountCents else 0L
        if (method == ExpensePaymentMethod.COMMON_FUND && amount > effectiveFundBalance) {
            form.update { it.copy(error = "El fondo común no alcanza para este gasto") }
            return
        }
        if (method == ExpensePaymentMethod.WALLET_FCI) {
            val walletId = current.walletHoldingId
            if (walletId == null) {
                form.update { it.copy(error = "Marcá un FCI como billetera para pagar desde ahí") }
                return
            }
            val wallet = latestData.walletHoldings.firstOrNull { it.id == walletId }
            if (wallet == null) {
                form.update { it.copy(error = "El FCI billetera ya no está disponible") }
                return
            }
            val restoredFromOriginal = if (
                current.originalPaymentMethod == ExpensePaymentMethod.WALLET_FCI &&
                current.originalWalletHoldingId == wallet.id
            ) {
                current.originalWalletDeltaCents
            } else {
                0L
            }
            if (amount > wallet.currentValueCents + restoredFromOriginal) {
                form.update { it.copy(error = "El FCI billetera no alcanza para este gasto") }
                return
            }
        }

        form.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            val payload = NewExpense(
                description = current.description.trim(),
                totalCents = amount,
                date = current.date,
                categoryId = categoryId,
                paidByMemberId = memberId,
                paymentMethod = method,
                creditCardId = if (method == ExpensePaymentMethod.CREDIT) current.cardId else null,
                installments = if (method == ExpensePaymentMethod.CREDIT) current.installments else 1,
                notes = current.notes.trim(),
                walletHoldingId = if (method == ExpensePaymentMethod.WALLET_FCI) {
                    current.walletHoldingId
                } else {
                    null
                },
                isRecurring = current.isRecurring,
                recurrenceMonths = if (current.isRecurring) current.recurrenceMonths else 1,
                scope = current.scope,
            )
            runCatching {
                if (current.id > 0L) {
                    repository.updateExpense(current.id, payload)
                } else {
                    repository.addExpense(payload)
                }
            }.onSuccess {
                form.update { it.copy(isSaving = false, saved = true) }
            }.onFailure { error ->
                form.update {
                    it.copy(
                        isSaving = false,
                        error = error.message ?: "No se pudo guardar el gasto",
                    )
                }
            }
        }
    }
}
