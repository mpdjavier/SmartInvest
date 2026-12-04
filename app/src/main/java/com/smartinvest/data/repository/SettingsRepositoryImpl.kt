package com.smartinvest.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.smartinvest.domain.model.AppSettings
import com.smartinvest.domain.model.ThemeMode
import com.smartinvest.domain.model.ThemeStyle
import com.smartinvest.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "smartinvest_settings")

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : SettingsRepository {

    private object Keys {
        val initialized = booleanPreferencesKey("initialized_v1")
        val notifications = booleanPreferencesKey("notifications_enabled")
        val fci = intPreferencesKey("salary_fci_percent")
        val lecap = intPreferencesKey("salary_lecap_percent")
        val mep = intPreferencesKey("salary_mep_percent")
        val bond = intPreferencesKey("salary_bond_percent")
        val liquidity = longPreferencesKey("salary_liquidity_cents")
        val ao27d = longPreferencesKey("ao27d_threshold_usd_cents")
        val rebalanceTarget = intPreferencesKey("rebalance_target_peso_percent")
        val redTarget = intPreferencesKey("rebalance_red_target_peso_percent")
        val rebalanceTolerance = doublePreferencesKey("rebalance_tolerance_pp")
        val maturityDays = intPreferencesKey("maturity_alert_days")
        val rateDrop = doublePreferencesKey("rate_drop_threshold_pp")
        val fallbackMep = doublePreferencesKey("fallback_mep_rate")
        val monthlyDevaluation = doublePreferencesKey("monthly_devaluation_percent")
        val pesoReferenceTna = doublePreferencesKey("peso_reference_tna_percent")
        val countryRiskPoints = intPreferencesKey("country_risk_points")
        val countryRisk30dChange = intPreferencesKey("country_risk_30d_change")
        val previousFxGap = doublePreferencesKey("previous_fx_gap_percent")
        val electoralCalendar = booleanPreferencesKey("electoral_calendar_enabled")
        val liquidityGuardrail = booleanPreferencesKey("liquidity_guardrail_enabled")
        val liquidityGuardrailMonths = intPreferencesKey("liquidity_guardrail_max_months")
        val previousCarryBand = stringPreferencesKey("previous_carry_band")
        val countryRiskTrendActive = booleanPreferencesKey("country_risk_trend_active")
        val macroMarket = stringPreferencesKey("macro_market_json")
        val carryExcludedPatterns = stringPreferencesKey("carry_excluded_patterns")
        val lastSync = stringPreferencesKey("last_sync_at")
        val hideAmounts = booleanPreferencesKey("hide_amounts")
        val themeMode = stringPreferencesKey("theme_mode")
        val themeStyle = stringPreferencesKey("theme_style")
        val paymentAgenda = stringPreferencesKey("payment_agenda_json")
        val fundWatchlist = stringPreferencesKey("fund_watchlist_json")
        val remConfig = stringPreferencesKey("rem_config_json")
        val comparaTasasConfig = stringPreferencesKey("comparatasas_config_json")
        val dollarSeasonalityYears = intPreferencesKey("dollar_seasonality_years")
    }

    override val settings: Flow<AppSettings> = context.settingsDataStore.data
        .catch { error ->
            if (error is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw error
        }
        .map { prefs -> prefs.toSettings() }

    override suspend fun currentSettings(): AppSettings = settings.first()

    override suspend fun update(settings: AppSettings) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.fci] = settings.salaryFciPercent
            prefs[Keys.lecap] = settings.salaryLecapPercent
            prefs[Keys.mep] = settings.salaryMepPercent
            prefs[Keys.bond] = settings.salaryBondPercent
            prefs[Keys.liquidity] = settings.salaryLiquidityCents
            prefs[Keys.ao27d] = settings.ao27dThresholdUsdCents
            prefs[Keys.rebalanceTarget] = settings.rebalanceTargetPesoPercent
            prefs[Keys.redTarget] = settings.redTargetPesoPercent
            prefs[Keys.rebalanceTolerance] = settings.rebalanceTolerancePp
            prefs[Keys.maturityDays] = settings.maturityAlertDays
            prefs[Keys.rateDrop] = settings.rateDropThresholdPp
            prefs[Keys.fallbackMep] = settings.fallbackMepRate
            prefs[Keys.monthlyDevaluation] = settings.monthlyDevaluationPercent
            prefs[Keys.pesoReferenceTna] = settings.pesoReferenceTnaPercent
            prefs[Keys.countryRiskPoints] = settings.countryRiskPoints
            prefs[Keys.countryRisk30dChange] = settings.countryRisk30dChange
            prefs[Keys.previousFxGap] = settings.previousFxGapPercent
            prefs[Keys.electoralCalendar] = settings.electoralCalendarEnabled
            prefs[Keys.liquidityGuardrail] = settings.liquidityGuardrailEnabled
            prefs[Keys.liquidityGuardrailMonths] = settings.liquidityGuardrailMaxMonths
            prefs[Keys.previousCarryBand] = settings.previousCarryBandName
            prefs[Keys.countryRiskTrendActive] = settings.countryRiskTrendActive
            prefs[Keys.macroMarket] = settings.macroMarketJson
            prefs[Keys.carryExcludedPatterns] = settings.carryExcludedPatterns
            prefs[Keys.notifications] = settings.notificationsEnabled
            prefs[Keys.hideAmounts] = settings.hideAmounts
            prefs[Keys.themeMode] = settings.themeMode.name
            prefs[Keys.themeStyle] = settings.themeStyle.name
            prefs[Keys.paymentAgenda] = settings.paymentAgendaJson
            prefs[Keys.fundWatchlist] = settings.fundWatchlistJson
            prefs[Keys.remConfig] = settings.remConfigJson
            prefs[Keys.comparaTasasConfig] = settings.comparaTasasConfigJson
            prefs[Keys.dollarSeasonalityYears] = settings.dollarSeasonalityYears
            prefs[Keys.initialized] = true
        }
    }

    override suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.notifications] = enabled }
    }

    override suspend fun setPreviousCarryBand(bandName: String) {
        context.settingsDataStore.edit { it[Keys.previousCarryBand] = bandName }
    }

    override suspend fun setMacroMarket(snapshotJson: String) {
        context.settingsDataStore.edit { it[Keys.macroMarket] = snapshotJson }
    }

    override suspend fun setCountryRiskTrendActive(active: Boolean) {
        context.settingsDataStore.edit { it[Keys.countryRiskTrendActive] = active }
    }

    override suspend fun isInitialized(): Boolean =
        context.settingsDataStore.data.first()[Keys.initialized] ?: false

    override suspend fun markInitialized() {
        context.settingsDataStore.edit { it[Keys.initialized] = true }
    }

    private fun Preferences.toSettings(): AppSettings = AppSettings(
        salaryFciPercent = this[Keys.fci] ?: 45,
        salaryLecapPercent = this[Keys.lecap] ?: 15,
        salaryMepPercent = this[Keys.mep] ?: 25,
        salaryBondPercent = this[Keys.bond] ?: 15,
        salaryLiquidityCents = this[Keys.liquidity] ?: 0L,
        ao27dThresholdUsdCents = this[Keys.ao27d] ?: 2_000_000L,
        rebalanceTargetPesoPercent = this[Keys.rebalanceTarget] ?: 60,
        redTargetPesoPercent = this[Keys.redTarget] ?: 50,
        rebalanceTolerancePp = this[Keys.rebalanceTolerance] ?: 5.0,
        maturityAlertDays = this[Keys.maturityDays] ?: 30,
        rateDropThresholdPp = this[Keys.rateDrop] ?: 0.5,
        fallbackMepRate = this[Keys.fallbackMep] ?: 1_000.0,
        monthlyDevaluationPercent = this[Keys.monthlyDevaluation] ?: 1.0,
        pesoReferenceTnaPercent = this[Keys.pesoReferenceTna] ?: 0.0,
        countryRiskPoints = this[Keys.countryRiskPoints] ?: 0,
        countryRisk30dChange = this[Keys.countryRisk30dChange] ?: 0,
        previousFxGapPercent = this[Keys.previousFxGap] ?: -1.0,
        countryRiskTrendActive = this[Keys.countryRiskTrendActive] ?: false,
        electoralCalendarEnabled = this[Keys.electoralCalendar] ?: true,
        liquidityGuardrailEnabled = this[Keys.liquidityGuardrail] ?: true,
        liquidityGuardrailMaxMonths = this[Keys.liquidityGuardrailMonths] ?: 6,
        previousCarryBandName = this[Keys.previousCarryBand] ?: "",
        carryExcludedPatterns = this[Keys.carryExcludedPatterns] ?: "Mercado Pago, viaje",
        notificationsEnabled = this[Keys.notifications] ?: true,
        hideAmounts = this[Keys.hideAmounts] ?: false,
        themeMode = this[Keys.themeMode]
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.SYSTEM,
        themeStyle = this[Keys.themeStyle]
            ?.let { runCatching { ThemeStyle.valueOf(it) }.getOrNull() }
            ?: ThemeStyle.TERMINAL,
        paymentAgendaJson = this[Keys.paymentAgenda] ?: "",
        fundWatchlistJson = this[Keys.fundWatchlist] ?: "",
        remConfigJson = this[Keys.remConfig] ?: "",
        macroMarketJson = this[Keys.macroMarket] ?: "",
        comparaTasasConfigJson = this[Keys.comparaTasasConfig] ?: "",
        dollarSeasonalityYears = this[Keys.dollarSeasonalityYears] ?: 3,
    )
}
