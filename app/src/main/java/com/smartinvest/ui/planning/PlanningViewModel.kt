package com.smartinvest.ui.planning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartinvest.core.money.MoneyParser
import com.smartinvest.core.time.DateUtils
import com.smartinvest.domain.engine.CarryRiskEngine
import com.smartinvest.domain.engine.ExpenseAnalyticsEngine
import com.smartinvest.domain.engine.PortfolioValuationEngine
import com.smartinvest.domain.engine.SalaryAllocationPlanner
import com.smartinvest.domain.model.AppSettings
import com.smartinvest.domain.model.BankMovement
import com.smartinvest.domain.model.BankStatement
import com.smartinvest.domain.model.CarryRiskAssessment
import com.smartinvest.domain.model.ExpenseAnalytics
import com.smartinvest.domain.model.PortfolioValuation
import com.smartinvest.domain.model.SalaryPlan
import com.smartinvest.domain.repository.BankRepository
import com.smartinvest.domain.repository.InvestmentRepository
import com.smartinvest.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.YearMonth
import javax.inject.Inject

data class PlanningUiState(
    val valuation: PortfolioValuation? = null,
    val assessment: CarryRiskAssessment? = null,
    val plan: SalaryPlan? = null,
    val expenses: ExpenseAnalytics? = null,
    val calendarMonth: YearMonth = YearMonth.from(DateUtils.today()).plusMonths(1),
    val bankMovementCount: Int = 0,
    val bankStatementCount: Int = 0,
    val salaryInput: String = "",
    val isRefreshing: Boolean = false,
    val statusMessage: String? = null,
    val hasHoldings: Boolean = false,
)

private data class PlanningCore(
    val valuation: PortfolioValuation,
    val assessment: CarryRiskAssessment,
    val settings: AppSettings,
)

private data class BankData(
    val movements: List<BankMovement> = emptyList(),
    val statements: List<BankStatement> = emptyList(),
)

private data class PlanningComputed(
    val core: PlanningCore?,
    val expenses: ExpenseAnalytics?,
    val bankMovementCount: Int,
    val bankStatementCount: Int,
    val calendarMonth: YearMonth,
)

@HiltViewModel
class PlanningViewModel @Inject constructor(
    private val investmentRepository: InvestmentRepository,
    private val settingsRepository: SettingsRepository,
    private val bankRepository: BankRepository,
) : ViewModel() {

    private val salaryInput = MutableStateFlow("")
    private val isRefreshing = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val calendarMonth = MutableStateFlow(
        YearMonth.from(DateUtils.today()).plusMonths(1),
    )

    private val planningCore: StateFlow<PlanningCore?> = combine(
        investmentRepository.observeMovements(),
        investmentRepository.observeAllQuotes(),
        investmentRepository.observeFxRates(),
        investmentRepository.observeManualPositions(),
        settingsRepository.settings,
    ) { movements, quotes, fxRates, manualPositions, settings ->
        val today = DateUtils.today()
        val valuation = PortfolioValuationEngine.calculate(
            movements = movements,
            fxRates = fxRates,
            fallbackMepRate = settings.fallbackMepRate,
            allQuotes = quotes,
            today = today,
            manualPositions = manualPositions,
        )
        val referenceTna = CarryRiskEngine.referencePesoRate(valuation, settings)
        val market = settings.macroMarket.takeIf { it.hasAnyData }
        val assessment = CarryRiskEngine.assess(
            valuation = valuation,
            fxRates = fxRates,
            settings = settings,
            referenceTnaPercent = referenceTna,
            market = market,
            countryRiskTrendActive = settings.countryRiskTrendActive,
            today = today,
        )
        PlanningCore(valuation = valuation, assessment = assessment, settings = settings)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val bankData: StateFlow<BankData> = combine(
        bankRepository.observeMovements(),
        bankRepository.observeStatements(),
    ) { movements, statements ->
        BankData(movements = movements, statements = statements)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, BankData())

    private val computed: StateFlow<PlanningComputed> = combine(
        planningCore,
        bankData,
        calendarMonth,
    ) { core, bank, month ->
        val expenses = core?.let {
            ExpenseAnalyticsEngine.analyze(
                movements = bank.movements,
                statements = bank.statements,
                settings = it.settings,
                calendarMonth = month,
                today = DateUtils.today(),
            )
        }
        PlanningComputed(
            core = core,
            expenses = expenses,
            bankMovementCount = bank.movements.size,
            bankStatementCount = bank.statements.size,
            calendarMonth = month,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PlanningComputed(
        core = null,
        expenses = null,
        bankMovementCount = 0,
        bankStatementCount = 0,
        calendarMonth = calendarMonth.value,
    ))

    val uiState: StateFlow<PlanningUiState> = combine(
        computed,
        salaryInput,
        isRefreshing,
        statusMessage,
    ) { computed, salary, refreshing, message ->
        val core = computed.core
        if (core == null) {
            return@combine PlanningUiState(
                salaryInput = salary,
                isRefreshing = refreshing,
                statusMessage = message,
                calendarMonth = computed.calendarMonth,
                bankMovementCount = computed.bankMovementCount,
                bankStatementCount = computed.bankStatementCount,
            )
        }
        val salaryCents = MoneyParser.parseToCents(salary) ?: 0L
        val cushion = computed.expenses?.recommendedCushionCents ?: 0L
        val plan = if (salaryCents > 0L) {
            SalaryAllocationPlanner.plan(
                month = YearMonth.from(DateUtils.today()),
                netSalaryCents = salaryCents,
                settings = core.settings,
                targetPesoPercent = core.assessment.riskAdjustedTargetPesoPercent,
                band = core.assessment.band,
                fixedExpenseCushionCents = cushion,
            )
        } else {
            null
        }
        PlanningUiState(
            valuation = core.valuation,
            assessment = core.assessment,
            plan = plan,
            expenses = computed.expenses,
            calendarMonth = computed.calendarMonth,
            bankMovementCount = computed.bankMovementCount,
            bankStatementCount = computed.bankStatementCount,
            salaryInput = salary,
            isRefreshing = refreshing,
            statusMessage = message,
            hasHoldings = core.valuation.holdings.isNotEmpty(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlanningUiState())

    init {
        // Persist the effective band and trend flag so hysteresis survives across sessions.
        viewModelScope.launch {
            planningCore.filterNotNull().collect { core ->
                val current = settingsRepository.currentSettings()
                val newBand = core.assessment.band.name
                val newTrend = core.assessment.countryRiskTrendActive
                if (current.previousCarryBandName != newBand ||
                    current.countryRiskTrendActive != newTrend
                ) {
                    settingsRepository.update {
                        it.copy(
                            previousCarryBandName = newBand,
                            countryRiskTrendActive = newTrend,
                        )
                    }
                }
            }
        }
        // Load the automatic macro snapshot if missing or older than the TTL.
        viewModelScope.launch {
            investmentRepository.refreshMacroMarket(force = false)
        }
    }

    fun setSalaryInput(value: String) {
        salaryInput.value = value
    }

    fun previousCalendarMonth() {
        calendarMonth.value = calendarMonth.value.minusMonths(1)
    }

    fun nextCalendarMonth() {
        calendarMonth.value = calendarMonth.value.plusMonths(1)
    }

    fun refreshAll() {
        if (isRefreshing.value) return
        viewModelScope.launch {
            isRefreshing.value = true
            statusMessage.value = null
            try {
                val fxResult = investmentRepository.refreshDollarRates()
                val quoteResult = investmentRepository.syncMarketQuotes()
                val macroResult = investmentRepository.refreshMacroMarket(force = true)
                statusMessage.value = buildString {
                    append("Actualizado: ${quoteResult.syncedCount} instrumento(s)")
                    if (fxResult.isSuccess) append(" · MEP")
                    if (macroResult.isSuccess) append(" · macro")
                    if (macroResult.isFailure) append(" · macro sin conexión")
                    if (quoteResult.errors.isNotEmpty()) append(" · ${quoteResult.errors.size} error(es)")
                }
            } catch (e: Exception) {
                statusMessage.value = "Error al actualizar: ${e.message ?: "sin conexión"}"
            } finally {
                isRefreshing.value = false
            }
        }
    }
}
