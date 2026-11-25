package com.smartinvest.ui.investments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartinvest.core.time.DateUtils
import com.smartinvest.domain.engine.DollarSeasonalityEngine
import com.smartinvest.domain.engine.DollarSeasonalityReport
import com.smartinvest.domain.engine.SeasonalityPeriod
import com.smartinvest.domain.model.DollarSeriesKind
import com.smartinvest.domain.repository.InvestmentRepository
import com.smartinvest.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DollarSeasonalityUiState(
    val kind: DollarSeriesKind = DollarSeriesKind.OFICIAL,
    val period: SeasonalityPeriod = SeasonalityPeriod.MONTH,
    val years: Int = 3,
    val isLoading: Boolean = true,
    val error: String? = null,
    val report: DollarSeasonalityReport? = null,
)

@HiltViewModel
class DollarSeasonalityViewModel @Inject constructor(
    private val investments: InvestmentRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val state = MutableStateFlow(DollarSeasonalityUiState())
    val uiState = state.asStateFlow()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            val years = runCatching { settingsRepository.currentSettings().dollarSeasonalityYears }
                .getOrDefault(3)
                .coerceIn(1, 10)
            state.update { it.copy(years = years) }
            reload()
        }
    }

    fun setKind(kind: DollarSeriesKind) {
        if (state.value.kind == kind) return
        state.update { it.copy(kind = kind) }
        reload()
    }

    fun setPeriod(period: SeasonalityPeriod) {
        if (state.value.period == period) return
        state.update { it.copy(period = period) }
        reload()
    }

    fun setYears(years: Int) {
        val safe = years.coerceIn(1, 10)
        if (state.value.years == safe) return
        state.update { it.copy(years = safe) }
        viewModelScope.launch {
            runCatching {
                val current = settingsRepository.currentSettings()
                settingsRepository.update(current.copy(dollarSeasonalityYears = safe))
            }
        }
        reload()
    }

    fun reload() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val snapshot = state.value
            state.update { it.copy(isLoading = true, error = null) }
            investments.dollarHistory(snapshot.kind)
                .onSuccess { points ->
                    val report = DollarSeasonalityEngine.analyze(
                        points = points,
                        period = snapshot.period,
                        years = snapshot.years,
                        today = DateUtils.today(),
                    )
                    state.update {
                        if (report == null) {
                            it.copy(
                                isLoading = false,
                                report = null,
                                error = "No hay suficientes datos de ${snapshot.kind.label} para " +
                                    "${snapshot.years} años. Probá con más años o otra serie.",
                            )
                        } else {
                            it.copy(isLoading = false, report = report, error = null)
                        }
                    }
                }
                .onFailure { error ->
                    state.update {
                        it.copy(
                            isLoading = false,
                            error = error.message ?: "No se pudo cargar la serie del dólar",
                        )
                    }
                }
        }
    }
}
