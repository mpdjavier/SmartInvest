package com.smartinvest.ui.household

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartinvest.domain.engine.ExpenseReportEngine
import com.smartinvest.domain.engine.ExpenseReportExporter
import com.smartinvest.domain.engine.LiquiditySources
import com.smartinvest.domain.engine.PortfolioValuationEngine
import com.smartinvest.domain.model.CreditCard
import com.smartinvest.domain.model.ExpensePeriod
import com.smartinvest.domain.model.ExpenseRecord
import com.smartinvest.domain.model.ExpenseReport
import com.smartinvest.domain.model.HouseholdCategory
import com.smartinvest.domain.model.HouseholdMember
import com.smartinvest.domain.model.WeeklyLiquidity
import com.smartinvest.domain.model.YearMonthRange
import com.smartinvest.domain.repository.HouseholdRepository
import com.smartinvest.domain.repository.InvestmentRepository
import com.smartinvest.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.YearMonth
import javax.inject.Inject

data class ExpenseReportUiState(
    val isLoading: Boolean = true,
    val period: ExpensePeriod = ExpensePeriod.CURRENT_MONTH,
    val range: YearMonthRange = ExpensePeriod.CURRENT_MONTH.range(),
    val report: ExpenseReport = ExpenseReport(),
    val records: List<ExpenseRecord> = emptyList(),
    val categories: List<HouseholdCategory> = emptyList(),
    val members: List<HouseholdMember> = emptyList(),
    val cards: List<CreditCard> = emptyList(),
    /** Safety margin selected in the weekly liquidity card. */
    val bufferPercent: Double = WeeklyLiquidity.DEFAULT_BUFFER_PERCENT,
    /** Cash available in wallets and immediate-liquidity funds, in ARS. */
    val liquidAvailableCents: Long = 0L,
    val liquidSourceCount: Int = 0,
    val message: String? = null,
) {
    val fileName: String get() = "smartinvest-gastos-${period.fileSlug}.csv"

    val periodLabel: String get() = period.label
}

private data class LiquidSnapshot(
    val availableCents: Long = 0L,
    val sourceCount: Int = 0,
)

private data class ReportMeta(
    val members: List<HouseholdMember>,
    val categories: List<HouseholdCategory>,
    val cards: List<CreditCard>,
    val liquid: LiquidSnapshot,
    val bufferPercent: Double,
)

/**
 * Builds the expense report for the selected period and exposes the CSV / share
 * renderings. Amounts always use the monthly impact, so installments never inflate
 * a period with the full purchase value.
 *
 * The weekly card also observes the wallet balances to tell whether the available
 * cash covers the recommended weekly expense.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ExpenseReportViewModel @Inject constructor(
    private val repository: HouseholdRepository,
    investments: InvestmentRepository,
    settings: SettingsRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    private val period = MutableStateFlow(ExpensePeriod.CURRENT_MONTH)
    private val message = MutableStateFlow<String?>(null)
    private val today: YearMonth = YearMonth.now()

    private val bufferPercent = MutableStateFlow(
        savedState.get<Double>(KEY_BUFFER_PERCENT) ?: WeeklyLiquidity.DEFAULT_BUFFER_PERCENT,
    )

    /** Cash available today in wallets and immediate-liquidity funds, converted to ARS. */
    private val liquid = combine(
        investments.observeWallets(),
        investments.observeHoldings(),
        investments.observeFxRates(),
        settings.settings,
    ) { wallets, holdings, fx, currentSettings ->
        val (mep, _) = PortfolioValuationEngine.mepRate(fx, currentSettings.fallbackMepRate)
        val sources = LiquiditySources.build(wallets, holdings, mep)
        val emergency = LiquiditySources.emergencySources(sources)
        LiquidSnapshot(
            availableCents = emergency.sumOf { it.availableCents },
            sourceCount = emergency.size,
        )
    }

    private val meta = combine(
        repository.observeMembers(),
        repository.observeCategories(includeArchived = true),
        repository.observeCards(includeInactive = true),
        liquid,
        bufferPercent,
    ) { members, categories, cards, liquidity, buffer ->
        ReportMeta(members, categories, cards, liquidity, buffer)
    }

    private val records = period
        .flatMapLatest { selected -> repository.observeExpenseRecords(selected.range(today)) }

    /**
     * Recurring expenses are detected over the whole history, so they still show up
     * when the report is filtered to a single month.
     */
    private val history = repository.observeExpenseRecords(ExpensePeriod.ALL.range(today))

    val uiState = combine(records, history, period, meta, message) { rows, historyRows, selected, metaData, msg ->
        val report = ExpenseReportEngine.build(
            records = rows,
            categories = metaData.categories.associateBy { it.id },
            members = metaData.members.associateBy { it.id },
            history = historyRows,
            weeklyBufferPercent = metaData.bufferPercent,
        )
        ExpenseReportUiState(
            isLoading = false,
            period = selected,
            range = selected.range(today),
            report = report,
            records = rows,
            categories = metaData.categories,
            members = metaData.members,
            cards = metaData.cards,
            bufferPercent = metaData.bufferPercent,
            liquidAvailableCents = metaData.liquid.availableCents,
            liquidSourceCount = metaData.liquid.sourceCount,
            message = msg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ExpenseReportUiState(),
    )

    fun setPeriod(value: ExpensePeriod) {
        period.value = value
    }

    fun setBufferPercent(value: Double) {
        val safe = value.coerceIn(0.0, 100.0)
        bufferPercent.value = safe
        savedState[KEY_BUFFER_PERCENT] = safe
    }

    fun csv(): String {
        val state = uiState.value
        return ExpenseReportExporter.csv(
            records = state.records,
            categories = state.categories.associateBy { it.id },
            members = state.members.associateBy { it.id },
            cards = state.cards.associateBy { it.id },
        )
    }

    fun summary(): String {
        val state = uiState.value
        val coverage = if (state.liquidSourceCount > 0 && state.report.weekly.hasData) {
            ExpenseReportEngine.weeklyCoverage(
                availableCents = state.liquidAvailableCents,
                weeklyCents = state.report.weekly.recommendedCents,
            )
        } else {
            null
        }
        return ExpenseReportExporter.summary(state.report, state.periodLabel, coverage)
    }

    fun reportExportError(detail: String? = null) {
        message.value = detail?.let { "No se pudo exportar el reporte: $it" }
            ?: "No se pudo exportar el reporte."
    }

    fun clearMessage() {
        message.value = null
    }

    private companion object {
        const val KEY_BUFFER_PERCENT = "expense_report_buffer_percent"
    }
}
