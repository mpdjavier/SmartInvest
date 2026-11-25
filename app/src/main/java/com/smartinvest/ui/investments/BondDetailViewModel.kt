package com.smartinvest.ui.investments

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartinvest.domain.engine.PortfolioValuationEngine
import com.smartinvest.domain.engine.SovereignBondAnalysis
import com.smartinvest.domain.engine.SovereignBondEngine
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.Holding
import com.smartinvest.domain.model.SovereignBondCatalog
import com.smartinvest.domain.model.SovereignBondProfile
import com.smartinvest.domain.repository.InvestmentRepository
import com.smartinvest.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BondDetailUiState(
    val holding: Holding? = null,
    val analysis: SovereignBondAnalysis? = null,
    val mepRate: Double = 1_600.0,
    val isLoading: Boolean = true,
    val error: String? = null,
)

@HiltViewModel
class BondDetailViewModel @Inject constructor(
    private val investments: InvestmentRepository,
    settingsRepository: SettingsRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val holdingId: Long = savedStateHandle.get<String>("holdingId")?.toLongOrNull() ?: 0L

    val uiState = combine(
        investments.observeHoldings(),
        investments.observeFxRates(),
        settingsRepository.settings,
    ) { holdings, fxRates, settings ->
        val holding = holdings.firstOrNull { it.id == holdingId }
        val (liveMep, mepIsEstimated) = PortfolioValuationEngine.mepRate(
            rates = fxRates,
            fallback = settings.fallbackMepRate,
        )
        val effectiveMep = resolveBondMepRate(
            holding = holding,
            allHoldings = holdings,
            liveMep = liveMep,
            mepIsEstimated = mepIsEstimated,
        )
        BondDetailUiState(
            holding = holding,
            analysis = holding?.let { SovereignBondEngine.analyze(it, mepRate = effectiveMep) },
            mepRate = effectiveMep,
            isLoading = false,
            error = if (holding == null) "El bono ya no existe en la cartera" else null,
        )
    }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            BondDetailUiState(),
        )

    fun setHoldToMaturity(enabled: Boolean) {
        val current = uiState.value.holding ?: return
        val baseProfile = current.bondProfile
            ?: SovereignBondCatalog.profileFor(current.symbol)
            ?: SovereignBondProfile()
        val updated = current.copy(
            bondProfile = baseProfile.copy(holdToMaturity = enabled),
        )
        viewModelScope.launch {
            investments.upsertHolding(updated)
            runCatching { investments.refreshSnapshot() }
        }
    }

    private fun resolveBondMepRate(
        holding: Holding?,
        allHoldings: List<Holding>,
        liveMep: Double,
        mepIsEstimated: Boolean,
    ): Double {
        if (!mepIsEstimated && liveMep > 0.0) return liveMep
        if (holding != null && holding.currency == CurrencyCode.ARS) {
            val baseSymbol = holding.symbol.trim().uppercase().removeSuffix("D")
            val usdSibling = allHoldings.firstOrNull {
                it.currency == CurrencyCode.USD &&
                    it.symbol.trim().uppercase().removeSuffix("D") == baseSymbol &&
                    it.quantity > 0.0 &&
                    it.currentValueCents > 0L
            }
            val arsPer100 = SovereignBondEngine.cleanPriceNativePer100(holding)
            val usdPer100 = usdSibling?.let(SovereignBondEngine::cleanPriceNativePer100)
            if (arsPer100 != null && usdPer100 != null && usdPer100 > 0.0) {
                return arsPer100 / usdPer100
            }
        }
        return if (liveMep > 1_100.0) liveMep else 1_600.0
    }
}
