package com.smartinvest.ui.holdings

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartinvest.core.time.DateUtils
import com.smartinvest.domain.engine.PortfolioValuationEngine
import com.smartinvest.domain.model.HoldingValuation
import com.smartinvest.domain.model.InstrumentQuote
import com.smartinvest.domain.model.StoredBrokerMovement
import com.smartinvest.domain.repository.InvestmentRepository
import com.smartinvest.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HoldingDetailUiState(
    val symbol: String = "",
    val valuation: HoldingValuation? = null,
    val movements: List<StoredBrokerMovement> = emptyList(),
    val quoteSeries: List<InstrumentQuote> = emptyList(),
    val mepRate: Double = 1000.0,
)

@HiltViewModel
class HoldingDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val investmentRepository: InvestmentRepository,
    settingsRepository: SettingsRepository,
) : ViewModel() {

    private val symbol: String = savedStateHandle.get<String>("symbol").orEmpty()
    private val manualId: Long = savedStateHandle.get<Long>("manualId") ?: -1L

    val uiState: StateFlow<HoldingDetailUiState> = combine(
        investmentRepository.observeMovements(),
        investmentRepository.observeAllQuotes(),
        investmentRepository.observeFxRates(),
        investmentRepository.observeManualPositions(),
        settingsRepository.settings,
    ) { allMovements, allQuotes, fxRates, manualPositions, settings ->
        val portfolio = PortfolioValuationEngine.calculate(
            movements = allMovements,
            fxRates = fxRates,
            fallbackMepRate = settings.fallbackMepRate,
            allQuotes = allQuotes,
            today = DateUtils.today(),
            manualPositions = manualPositions,
        )
        val hv = if (manualId >= 0L) {
            portfolio.holdings.firstOrNull { it.holding.manualPositionId == manualId }
        } else {
            portfolio.holdings.firstOrNull {
                it.holding.manualPositionId == null && it.holding.symbol.equals(symbol, ignoreCase = true)
            } ?: portfolio.holdings.firstOrNull {
                it.holding.symbol.equals(symbol, ignoreCase = true)
            }
        }
        val symbolMovements = allMovements
            .filter { it.symbol.equals(symbol, ignoreCase = true) }
            .sortedWith(compareByDescending<StoredBrokerMovement> { it.date }.thenByDescending { it.id })
        val marketKey = hv?.holding?.marketKey.orEmpty()
        val quotes = if (marketKey.isNotBlank()) {
            PortfolioValuationEngine.sanitizeQuoteSeries(
                allQuotes.filter { it.marketKey == marketKey },
            )
        } else {
            emptyList()
        }
        HoldingDetailUiState(
            symbol = symbol,
            valuation = hv,
            movements = symbolMovements,
            quoteSeries = quotes,
            mepRate = portfolio.mepRate,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HoldingDetailUiState(symbol = symbol))

    fun deleteManualPosition(id: Long, onDeleted: () -> Unit) {
        viewModelScope.launch {
            investmentRepository.deleteManualPosition(id)
            onDeleted()
        }
    }
}
