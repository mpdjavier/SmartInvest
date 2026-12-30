package com.smartinvest.data.repository

import android.content.Context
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "smartinvest_settings")

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : SettingsRepository {

    private object Keys {
        val HIDE_AMOUNTS = booleanPreferencesKey("hide_amounts")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val THEME_STYLE = stringPreferencesKey("theme_style")
        val FALLBACK_MEP = doublePreferencesKey("fallback_mep")

        val SALARY_FCI = intPreferencesKey("salary_fci_percent")
        val SALARY_LECAP = intPreferencesKey("salary_lecap_percent")
        val SALARY_MEP = intPreferencesKey("salary_mep_percent")
        val SALARY_BOND = intPreferencesKey("salary_bond_percent")
        val SALARY_LIQUIDITY = longPreferencesKey("salary_liquidity_cents")
        val USE_EXPENSE_CUSHION = booleanPreferencesKey("use_expense_cushion")
        val EXPENSE_CUSHION_MONTHS = intPreferencesKey("expense_cushion_months")
        val EXPENSE_CUSHION_CATEGORIES = stringPreferencesKey("expense_cushion_categories")

        val REBALANCE_TARGET_PESO = intPreferencesKey("rebalance_target_peso_percent")
        val RED_TARGET_PESO = intPreferencesKey("red_target_peso_percent")
        val REBALANCE_TOLERANCE = doublePreferencesKey("rebalance_tolerance_pp")
        val MONTHLY_DEVALUATION = doublePreferencesKey("monthly_devaluation_percent")
        val PESO_REFERENCE_TNA = doublePreferencesKey("peso_reference_tna_percent")
        val COUNTRY_RISK_POINTS = intPreferencesKey("country_risk_points")
        val COUNTRY_RISK_30D_CHANGE = intPreferencesKey("country_risk_30d_change")
        val PREVIOUS_FX_GAP = doublePreferencesKey("previous_fx_gap_percent")
        val COUNTRY_RISK_TREND_ACTIVE = booleanPreferencesKey("country_risk_trend_active")
        val ELECTORAL_CALENDAR = booleanPreferencesKey("electoral_calendar_enabled")
        val LIQUIDITY_GUARDRAIL = booleanPreferencesKey("liquidity_guardrail_enabled")
        val LIQUIDITY_GUARDRAIL_MONTHS = intPreferencesKey("liquidity_guardrail_max_months")
        val PREVIOUS_CARRY_BAND = stringPreferencesKey("previous_carry_band")
        val MACRO_MARKET_JSON = stringPreferencesKey("macro_market_json")
    }

    override val settings: Flow<AppSettings> = context.dataStore.data.map(::fromPrefs)

    override suspend fun currentSettings(): AppSettings = settings.first()

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val updated = transform(fromPrefs(prefs))
            prefs[Keys.HIDE_AMOUNTS] = updated.hideAmounts
            prefs[Keys.THEME_MODE] = updated.themeMode.name
            prefs[Keys.THEME_STYLE] = updated.themeStyle.name
            prefs[Keys.FALLBACK_MEP] = updated.fallbackMepRate

            prefs[Keys.SALARY_FCI] = updated.salaryFciPercent
            prefs[Keys.SALARY_LECAP] = updated.salaryLecapPercent
            prefs[Keys.SALARY_MEP] = updated.salaryMepPercent
            prefs[Keys.SALARY_BOND] = updated.salaryBondPercent
            prefs[Keys.SALARY_LIQUIDITY] = updated.salaryLiquidityCents
            prefs[Keys.USE_EXPENSE_CUSHION] = updated.useExpenseCushion
            prefs[Keys.EXPENSE_CUSHION_MONTHS] = updated.expenseCushionMonths
            prefs[Keys.EXPENSE_CUSHION_CATEGORIES] = updated.expenseCushionCategories

            prefs[Keys.REBALANCE_TARGET_PESO] = updated.rebalanceTargetPesoPercent
            prefs[Keys.RED_TARGET_PESO] = updated.redTargetPesoPercent
            prefs[Keys.REBALANCE_TOLERANCE] = updated.rebalanceTolerancePp
            prefs[Keys.MONTHLY_DEVALUATION] = updated.monthlyDevaluationPercent
            prefs[Keys.PESO_REFERENCE_TNA] = updated.pesoReferenceTnaPercent
            prefs[Keys.COUNTRY_RISK_POINTS] = updated.countryRiskPoints
            prefs[Keys.COUNTRY_RISK_30D_CHANGE] = updated.countryRisk30dChange
            prefs[Keys.PREVIOUS_FX_GAP] = updated.previousFxGapPercent
            prefs[Keys.COUNTRY_RISK_TREND_ACTIVE] = updated.countryRiskTrendActive
            prefs[Keys.ELECTORAL_CALENDAR] = updated.electoralCalendarEnabled
            prefs[Keys.LIQUIDITY_GUARDRAIL] = updated.liquidityGuardrailEnabled
            prefs[Keys.LIQUIDITY_GUARDRAIL_MONTHS] = updated.liquidityGuardrailMaxMonths
            prefs[Keys.PREVIOUS_CARRY_BAND] = updated.previousCarryBandName
            prefs[Keys.MACRO_MARKET_JSON] = updated.macroMarketJson
        }
    }

    private fun fromPrefs(prefs: Preferences): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            hideAmounts = prefs[Keys.HIDE_AMOUNTS] ?: defaults.hideAmounts,
            themeMode = prefs[Keys.THEME_MODE]?.let { raw ->
                ThemeMode.entries.firstOrNull { it.name == raw }
            } ?: defaults.themeMode,
            themeStyle = prefs[Keys.THEME_STYLE]?.let { raw ->
                ThemeStyle.entries.firstOrNull { it.name == raw }
            } ?: defaults.themeStyle,
            fallbackMepRate = prefs[Keys.FALLBACK_MEP] ?: defaults.fallbackMepRate,
            salaryFciPercent = prefs[Keys.SALARY_FCI] ?: defaults.salaryFciPercent,
            salaryLecapPercent = prefs[Keys.SALARY_LECAP] ?: defaults.salaryLecapPercent,
            salaryMepPercent = prefs[Keys.SALARY_MEP] ?: defaults.salaryMepPercent,
            salaryBondPercent = prefs[Keys.SALARY_BOND] ?: defaults.salaryBondPercent,
            salaryLiquidityCents = prefs[Keys.SALARY_LIQUIDITY] ?: defaults.salaryLiquidityCents,
            useExpenseCushion = prefs[Keys.USE_EXPENSE_CUSHION] ?: defaults.useExpenseCushion,
            expenseCushionMonths = prefs[Keys.EXPENSE_CUSHION_MONTHS] ?: defaults.expenseCushionMonths,
            expenseCushionCategories = prefs[Keys.EXPENSE_CUSHION_CATEGORIES] ?: defaults.expenseCushionCategories,
            rebalanceTargetPesoPercent = prefs[Keys.REBALANCE_TARGET_PESO] ?: defaults.rebalanceTargetPesoPercent,
            redTargetPesoPercent = prefs[Keys.RED_TARGET_PESO] ?: defaults.redTargetPesoPercent,
            rebalanceTolerancePp = prefs[Keys.REBALANCE_TOLERANCE] ?: defaults.rebalanceTolerancePp,
            monthlyDevaluationPercent = prefs[Keys.MONTHLY_DEVALUATION] ?: defaults.monthlyDevaluationPercent,
            pesoReferenceTnaPercent = prefs[Keys.PESO_REFERENCE_TNA] ?: defaults.pesoReferenceTnaPercent,
            countryRiskPoints = prefs[Keys.COUNTRY_RISK_POINTS] ?: defaults.countryRiskPoints,
            countryRisk30dChange = prefs[Keys.COUNTRY_RISK_30D_CHANGE] ?: defaults.countryRisk30dChange,
            previousFxGapPercent = prefs[Keys.PREVIOUS_FX_GAP] ?: defaults.previousFxGapPercent,
            countryRiskTrendActive = prefs[Keys.COUNTRY_RISK_TREND_ACTIVE] ?: defaults.countryRiskTrendActive,
            electoralCalendarEnabled = prefs[Keys.ELECTORAL_CALENDAR] ?: defaults.electoralCalendarEnabled,
            liquidityGuardrailEnabled = prefs[Keys.LIQUIDITY_GUARDRAIL] ?: defaults.liquidityGuardrailEnabled,
            liquidityGuardrailMaxMonths = prefs[Keys.LIQUIDITY_GUARDRAIL_MONTHS] ?: defaults.liquidityGuardrailMaxMonths,
            previousCarryBandName = prefs[Keys.PREVIOUS_CARRY_BAND] ?: defaults.previousCarryBandName,
            macroMarketJson = prefs[Keys.MACRO_MARKET_JSON] ?: defaults.macroMarketJson,
        )
    }
}
