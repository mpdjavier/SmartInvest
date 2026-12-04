package com.smartinvest.ui.household

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartinvest.core.money.MoneyParser
import com.smartinvest.core.time.DateUtils
import com.smartinvest.domain.engine.SettlementCalculator
import com.smartinvest.domain.model.CreditCard
import com.smartinvest.domain.model.HouseholdCategory
import com.smartinvest.domain.model.HouseholdMember
import com.smartinvest.domain.model.HouseholdSummary
import com.smartinvest.domain.model.MonthlyExpenseItem
import com.smartinvest.domain.model.SettlementTransfer
import com.smartinvest.domain.repository.HouseholdRepository
import com.smartinvest.domain.repository.NewSettlement
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

data class HouseholdUiState(
    val month: YearMonth = YearMonth.now(),
    val members: List<HouseholdMember> = emptyList(),
    val categories: List<HouseholdCategory> = emptyList(),
    val cards: List<CreditCard> = emptyList(),
    val expenses: List<MonthlyExpenseItem> = emptyList(),
    val summary: HouseholdSummary? = null,
    val isWorking: Boolean = false,
    val message: String? = null,
)

private data class HouseholdBase(
    val members: List<HouseholdMember>,
    val categories: List<HouseholdCategory>,
    val cards: List<CreditCard>,
)

private data class HouseholdMonthContent(
    val month: YearMonth,
    val expenses: List<MonthlyExpenseItem>,
    val base: HouseholdBase,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HouseholdViewModel @Inject constructor(
    private val repository: HouseholdRepository,
) : ViewModel() {

    private val month = MutableStateFlow(YearMonth.now())
    private val message = MutableStateFlow<String?>(null)
    private val working = MutableStateFlow(false)

    private val base = combine(
        repository.observeMembers(),
        repository.observeCategories(),
        repository.observeCards(),
    ) { members, categories, cards ->
        HouseholdBase(members, categories, cards)
    }

    private val content = month.flatMapLatest { selectedMonth ->
        combine(
            base,
            repository.observeMonthlyExpenses(selectedMonth),
        ) { baseData, expenses ->
            HouseholdMonthContent(
                month = selectedMonth,
                expenses = expenses,
                base = baseData,
            )
        }
    }

    /**
     * Single running balance for the household: every shared expense in history
     * minus every registered payment. It deliberately does not depend on the
     * selected month, so navigating months only changes the lists. The common
     * fund was removed, so its movements and balance are always empty/zero.
     */
    private val debtSummary = combine(
        base,
        repository.observeAllMonthlyExpenses(),
        repository.observeAllSettlements(),
    ) { baseData, expenses, settlements ->
        SettlementCalculator.calculateCumulative(
            members = baseData.members,
            expenses = expenses,
            fundMovements = emptyList(),
            fundBalanceCents = 0L,
            settlements = settlements,
        )
    }

    val uiState = combine(content, debtSummary, message, working) { data, summary, msg, isWorking ->
        HouseholdUiState(
            month = data.month,
            members = data.base.members,
            categories = data.base.categories,
            cards = data.base.cards,
            expenses = data.expenses,
            summary = summary,
            isWorking = isWorking,
            message = msg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HouseholdUiState())

    fun previousMonth() {
        month.value = month.value.minusMonths(1)
    }

    fun nextMonth() {
        month.value = month.value.plusMonths(1)
    }

    fun goToCurrentMonth() {
        month.value = YearMonth.now()
    }

    fun deleteExpense(id: Long) = perform("Gasto eliminado.") {
        repository.deleteExpense(id)
    }

    fun setInstallmentPaid(installmentId: Long, paid: Boolean) = perform(
        if (paid) "Cuota marcada como pagada." else "Cuota marcada como pendiente.",
    ) {
        repository.setInstallmentPaid(installmentId, paid)
    }

    fun registerSettlement(
        transfer: SettlementTransfer,
        amountText: String,
        note: String,
        date: LocalDate = DateUtils.today(),
    ) {
        val parsedAmount = MoneyParser.parseToCents(amountText)
        if (parsedAmount == null || parsedAmount <= 0L) {
            message.value = "Ingresá un monto mayor a cero para registrar la transferencia."
            return
        }
        val isPartial = parsedAmount < transfer.amountCents
        val remainingCents = (transfer.amountCents - parsedAmount).coerceAtLeast(0L)
        val confirmMsg = if (isPartial) {
            "Pago parcial registrado (${com.smartinvest.core.money.MoneyFormatter.ars(parsedAmount)}). " +
                "Quedan ${com.smartinvest.core.money.MoneyFormatter.ars(remainingCents)} de deuda acumulada."
        } else {
            "Pago registrado. La deuda acumulada quedó saldada."
        }
        perform(confirmMsg) {
            repository.registerSettlement(
                NewSettlement(
                    month = month.value,
                    fromMemberId = transfer.fromMemberId,
                    fromName = transfer.fromName,
                    toMemberId = transfer.toMemberId,
                    toName = transfer.toName,
                    amountCents = parsedAmount,
                    date = date,
                    note = note,
                ),
            )
        }
    }

    fun reopenSettlement(settlementId: Long) = perform("Pago anulado. La deuda acumulada fue recalculada.") {
        repository.deleteSettlement(settlementId)
    }

    fun clearMessage() {
        message.value = null
    }

    private fun perform(successMessage: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            working.value = true
            runCatching { block() }
                .onSuccess { message.value = successMessage }
                .onFailure { message.value = it.message ?: "No se pudo completar la operación" }
            working.value = false
        }
    }
}
