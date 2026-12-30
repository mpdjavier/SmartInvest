package com.smartinvest.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartinvest.domain.model.AppSettings
import com.smartinvest.domain.model.ThemeMode
import com.smartinvest.domain.model.ThemeStyle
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

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val isSyncing: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val investmentRepository: InvestmentRepository,
) : ViewModel() {

    private val isSyncing = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.settings,
        isSyncing,
        message,
    ) { settings, syncing, msg ->
        SettingsUiState(settings = settings, isSyncing = syncing, message = msg)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    private fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsRepository.update(transform) }
    }

    fun setThemeMode(mode: ThemeMode) = update { it.copy(themeMode = mode) }

    fun setThemeStyle(style: ThemeStyle) = update { it.copy(themeStyle = style) }

    fun setHideAmounts(hide: Boolean) = update { it.copy(hideAmounts = hide) }

    fun setFallbackMep(rate: Double) {
        if (rate <= 0.0) return
        viewModelScope.launch {
            settingsRepository.update { it.copy(fallbackMepRate = rate) }
            message.value = "Dólar MEP de respaldo actualizado."
        }
    }

    fun setSalaryFciPercent(value: Int) = update { it.copy(salaryFciPercent = value.coerceIn(0, 100)) }

    fun setSalaryLecapPercent(value: Int) = update { it.copy(salaryLecapPercent = value.coerceIn(0, 100)) }

    fun setSalaryMepPercent(value: Int) = update { it.copy(salaryMepPercent = value.coerceIn(0, 100)) }

    fun setSalaryBondPercent(value: Int) = update { it.copy(salaryBondPercent = value.coerceIn(0, 100)) }

    fun setSalaryLiquidity(cents: Long) = update { it.copy(salaryLiquidityCents = cents.coerceAtLeast(0L)) }

    fun setTargetPesoPercent(value: Int) = update {
        it.copy(rebalanceTargetPesoPercent = value.coerceIn(0, 100))
    }

    fun setRedTargetPesoPercent(value: Int) = update {
        it.copy(redTargetPesoPercent = value.coerceIn(0, 100))
    }

    fun setRebalanceTolerance(value: Double) = update {
        it.copy(rebalanceTolerancePp = value.coerceAtLeast(0.0))
    }

    fun setMonthlyDevaluation(value: Double) = update {
        it.copy(monthlyDevaluationPercent = value.coerceAtLeast(0.0))
    }

    fun setPesoReferenceTna(value: Double) = update {
        it.copy(pesoReferenceTnaPercent = value.coerceAtLeast(0.0))
    }

    fun setCountryRiskPoints(value: Int) = update {
        it.copy(countryRiskPoints = value.coerceAtLeast(0))
    }

    fun setCountryRisk30dChange(value: Int) = update {
        it.copy(countryRisk30dChange = value)
    }

    fun setPreviousFxGap(value: Double) = update {
        it.copy(previousFxGapPercent = if (value < 0.0) -1.0 else value)
    }

    fun setElectoralCalendarEnabled(enabled: Boolean) = update {
        it.copy(electoralCalendarEnabled = enabled)
    }

    fun setLiquidityGuardrailEnabled(enabled: Boolean) = update {
        it.copy(liquidityGuardrailEnabled = enabled)
    }

    fun setLiquidityGuardrailMonths(months: Int) = update {
        it.copy(liquidityGuardrailMaxMonths = months.coerceIn(1, 24))
    }

    fun syncNow() {
        if (isSyncing.value) return
        viewModelScope.launch {
            isSyncing.value = true
            message.value = null
            val fx = investmentRepository.refreshDollarRates()
            val quotes = investmentRepository.syncMarketQuotes()
            val macro = investmentRepository.refreshMacroMarket(force = true)
            isSyncing.value = false
            message.value = buildString {
                append("Sincronizado: ${quotes.syncedCount} instrumento(s)")
                if (fx.isSuccess) append(" · Dólar MEP actualizado")
                if (macro.isSuccess) append(" · macro actualizada")
                if (macro.isFailure) append(" · macro sin conexión")
                if (quotes.errors.isNotEmpty()) append(" · ${quotes.errors.size} error(es)")
            }
        }
    }

    fun clearAllMovements() {
        viewModelScope.launch {
            investmentRepository.clearAllMovements()
            message.value = "Se eliminaron todos los movimientos importados."
        }
    }
}
