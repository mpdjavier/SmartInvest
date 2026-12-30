package com.smartinvest.ui.holdings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartinvest.core.time.DateUtils
import com.smartinvest.domain.engine.PortfolioValuationEngine
import com.smartinvest.domain.model.AppSettings
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.FxRate
import com.smartinvest.domain.model.HoldingCatalog
import com.smartinvest.domain.model.InstrumentQuote
import com.smartinvest.domain.model.ManualInstrumentType
import com.smartinvest.domain.model.ManualPosition
import com.smartinvest.domain.model.PortfolioValuation
import com.smartinvest.domain.model.StoredBrokerMovement
import com.smartinvest.domain.repository.InvestmentRepository
import com.smartinvest.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HoldingsUiState(
    val valuation: PortfolioValuation? = null,
    val hideAmounts: Boolean = false,
    val isRefreshing: Boolean = false,
    val statusMessage: String? = null,
    val hasHoldings: Boolean = false,
    val hasMovements: Boolean = false,
    val isSavingManual: Boolean = false,
    val manualError: String? = null,
)

@HiltViewModel
class HoldingsViewModel @Inject constructor(
    private val investmentRepository: InvestmentRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val isRefreshing = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val isSavingManual = MutableStateFlow(false)
    private val manualError = MutableStateFlow<String?>(null)

    private val coreData = combine(
        investmentRepository.observeMovements(),
        investmentRepository.observeAllQuotes(),
        investmentRepository.observeFxRates(),
        investmentRepository.observeManualPositions(),
        settingsRepository.settings,
    ) { movements, quotes, fxRates, manualPositions, settings ->
        CorePortfolioInput(movements, quotes, fxRates, manualPositions, settings)
    }

    val uiState: StateFlow<HoldingsUiState> = combine(
        coreData,
        isRefreshing,
        statusMessage,
        isSavingManual,
        manualError,
    ) { core, refreshing, message, saving, error ->
        val valuation = PortfolioValuationEngine.calculate(
            movements = core.movements,
            fxRates = core.fxRates,
            fallbackMepRate = core.settings.fallbackMepRate,
            allQuotes = core.quotes,
            today = DateUtils.today(),
            manualPositions = core.manualPositions,
        )
        HoldingsUiState(
            valuation = valuation,
            hideAmounts = core.settings.hideAmounts,
            isRefreshing = refreshing,
            statusMessage = message,
            hasHoldings = core.movements.isNotEmpty() || core.manualPositions.isNotEmpty(),
            hasMovements = core.movements.isNotEmpty(),
            isSavingManual = saving,
            manualError = error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HoldingsUiState())

    fun refreshMarketData() {
        if (isRefreshing.value) return
        viewModelScope.launch {
            isRefreshing.value = true
            statusMessage.value = null
            try {
                val fxResult = investmentRepository.refreshDollarRates()
                val quoteResult = investmentRepository.syncMarketQuotes()
                val macroResult = investmentRepository.refreshMacroMarket(force = true)
                statusMessage.value = buildString {
                    append("Valores actualizados a hoy: ${quoteResult.syncedCount} instrumento(s)")
                    if (fxResult.isSuccess) append(" · MEP al día")
                    if (macroResult.isSuccess) append(" · macro al día")
                    if (quoteResult.errors.isNotEmpty()) {
                        append(" · ${quoteResult.errors.size} con error")
                    }
                }
            } catch (e: Exception) {
                statusMessage.value = "Error al actualizar: ${e.message ?: "sin conexión"}"
            } finally {
                isRefreshing.value = false
            }
        }
    }

    fun addManualPosition(
        ticker: String,
        amountCents: Long,
        investedCurrency: CurrencyCode,
        entryPrice: Double?,
        fallbackType: ManualInstrumentType,
        fallbackCurrency: CurrencyCode,
        onSuccess: () -> Unit,
    ) {
        if (isSavingManual.value) return
        viewModelScope.launch {
            isSavingManual.value = true
            manualError.value = null
            val cleanTicker = ticker.trim().uppercase()
            if (cleanTicker.isBlank()) {
                manualError.value = "Ingresá un ticker, por ejemplo AO27D"
                isSavingManual.value = false
                return@launch
            }
            if (amountCents <= 0L) {
                manualError.value = "Ingresá un monto invertido mayor a cero"
                isSavingManual.value = false
                return@launch
            }
            val descriptor = HoldingCatalog.resolveManualDescriptor(
                rawTicker = cleanTicker,
                fallbackType = fallbackType.toAssetType(),
                fallbackCurrency = fallbackCurrency,
            )
            val position = ManualPosition(
                symbol = descriptor.symbol,
                name = descriptor.name,
                assetType = descriptor.assetType,
                currency = descriptor.currency,
                quoteUnit = descriptor.quoteUnit,
                marketKey = descriptor.marketKey,
                source = descriptor.source,
                investedAmountCents = amountCents,
                investedCurrency = investedCurrency,
                entryPrice = entryPrice ?: 0.0,
                entryDate = DateUtils.today(),
            )
            val result = investmentRepository.addManualPosition(position)
            result.onSuccess { saved ->
                statusMessage.value = "Instrumento manual ${saved.symbol} agregado"
                isSavingManual.value = false
                onSuccess()
            }.onFailure { error ->
                manualError.value = error.message ?: "No se pudo agregar el instrumento"
                isSavingManual.value = false
            }
        }
    }

    fun clearManualError() {
        manualError.value = null
    }

    fun toggleHideAmounts() {
        viewModelScope.launch {
            settingsRepository.update { it.copy(hideAmounts = !it.hideAmounts) }
        }
    }

    fun dismissStatus() {
        statusMessage.value = null
    }

    private data class CorePortfolioInput(
        val movements: List<StoredBrokerMovement>,
        val quotes: List<InstrumentQuote>,
        val fxRates: List<FxRate>,
        val manualPositions: List<ManualPosition>,
        val settings: AppSettings,
    )
}
