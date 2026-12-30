package com.smartinvest.domain.engine

import com.smartinvest.core.money.MoneyFormatter
import com.smartinvest.core.time.DateUtils
import com.smartinvest.domain.model.AppSettings
import com.smartinvest.domain.model.AssetType
import com.smartinvest.domain.model.CarryRiskAssessment
import com.smartinvest.domain.model.CarryRiskBand
import com.smartinvest.domain.model.CarryRiskBreakdown
import com.smartinvest.domain.model.CarryRiskComponent
import com.smartinvest.domain.model.CarryRiskDataPoint
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.FxRate
import com.smartinvest.domain.model.LiquidityGuardrail
import com.smartinvest.domain.model.MacroMarketSnapshot
import com.smartinvest.domain.model.MacroRiskFactor
import com.smartinvest.domain.model.PortfolioValuation
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * Macro carry-risk semaphore (0..100):
 *
 *   MEP gap level (30) + gap speed (15) + blue gap (10) + carry cushion (30)
 *   + country risk level (20) + country risk 30-day trend (10)
 *
 * Portfolio deviation is excluded from the score: it is the control variable used
 * to size the salary/investment flow.
 *
 * Carry cushion = short peso TEM − monthly crawl, where the short TNA comes from
 * ArgentinaDatos (BCRA 30-day fixed-term median) when available, otherwise from the
 * TNA of the peso holdings (or a manual reference rate).
 */
object CarryRiskEngine {

    private val localeAr: Locale = Locale.forLanguageTag("es-AR")

    private const val GAP_LEVEL_MAX_SCORE = 30
    private const val GAP_SPEED_MAX_SCORE = 15
    private const val BLUE_GAP_MAX_SCORE = 10
    private const val CUSHION_MAX_SCORE = 30
    private const val COUNTRY_LEVEL_MAX_SCORE = 20
    private const val COUNTRY_TREND_MAX_SCORE = 10
    private const val TOTAL_CAP = 100

    private const val CALM_FX_GAP = 5.0
    private const val TENSE_FX_GAP = 12.0
    private const val FX_GAP_SPEED_PP = 5.0
    private const val BLUE_GAP_ALERT = 5.0

    private const val CUSHION_FULL = 1.5
    private const val CUSHION_HALF = 0.5

    private const val COUNTRY_LEVEL_LOW = 600
    private const val COUNTRY_LEVEL_HIGH = 800
    private const val COUNTRY_TREND_ENTER = 150
    private const val COUNTRY_TREND_EXIT = 75

    private const val HIGH_ENTER = 66
    private const val HIGH_EXIT = 55
    private const val LOW_ENTER = 30
    private const val LOW_EXIT_IMPROVE = 20

    private const val GREEN_MAX_PESO = 70.0

    private val PESO_CARRY_TYPES = setOf(
        AssetType.LECAP,
        AssetType.FCI,
        AssetType.OTHER,
    )

    /**
     * Reference peso rate: the explicit setting when configured (> 0), otherwise a
     * value-weighted average of the peso carry holdings' 7-day TNA.
     */
    fun referencePesoRate(
        valuation: PortfolioValuation,
        settings: AppSettings,
    ): Double {
        if (settings.pesoReferenceTnaPercent > 0.0) return settings.pesoReferenceTnaPercent

        var weighted = 0.0
        var total = 0L
        valuation.holdings.filter {
            val h = it.holding
            h.currency == CurrencyCode.ARS &&
                !it.isDollarExposure &&
                h.assetType in PESO_CARRY_TYPES &&
                (it.tna7dPercent ?: 0.0) > 0.0 &&
                it.valueArsCents > 0L
        }.forEach { hv ->
            val tna = hv.tna7dPercent ?: 0.0
            weighted += tna * hv.valueArsCents
            total += hv.valueArsCents
        }
        return if (total > 0L) weighted / total.toDouble() else 0.0
    }

    fun officialRate(rates: List<FxRate>): Double? =
        rates.firstOrNull { it.house.equals("oficial", ignoreCase = true) }
            ?.sell
            ?.takeIf { it > 0.0 }

    /**
     * Green peso ceiling imposed by the electoral calendar.
     *
     * - Up to Feb 2027: 70%
     * - Mar–Jun 2027: 65%
     * - Jul–Nov 2027 (general election + runoff): 60%
     * - After Nov 2027: back to the normal 70%
     */
    fun electoralGreenCapPercent(date: LocalDate, enabled: Boolean): Double {
        if (!enabled) return GREEN_MAX_PESO
        return when {
            !date.isAfter(LocalDate.of(2027, 2, 28)) -> GREEN_MAX_PESO
            !date.isAfter(LocalDate.of(2027, 6, 30)) -> 65.0
            !date.isAfter(LocalDate.of(2027, 11, 30)) -> 60.0
            else -> GREEN_MAX_PESO
        }
    }

    fun assess(
        valuation: PortfolioValuation,
        fxRates: List<FxRate>,
        settings: AppSettings,
        referenceTnaPercent: Double,
        market: MacroMarketSnapshot? = null,
        countryRiskTrendActive: Boolean = false,
        today: LocalDate = DateUtils.today(),
    ): CarryRiskAssessment {
        val total = valuation.totalArsCents.coerceAtLeast(0L)
        val pesos = valuation.arsExposureCents.coerceIn(0L, total)
        val pesoShare = if (total > 0L) pesos * 100.0 / total else 0.0
        val target = settings.rebalanceTargetPesoPercent.toDouble().coerceIn(0.0, 100.0)
        val redTarget = settings.redTargetPesoPercent.toDouble().coerceIn(0.0, 100.0)

        val (liveMep, _) = PortfolioValuationEngine.mepRate(fxRates, settings.fallbackMepRate)
        val official = officialRate(fxRates) ?: market?.officialRate ?: liveMep
        val mep = market?.mepRate?.takeIf { it > 0.0 } ?: liveMep
        val wholesale = market?.wholesaleRate?.takeIf { it > 0.0 } ?: official
        val blue = market?.blueRate?.takeIf { it > 0.0 } ?: 0.0

        val fxGap = market?.fxGapPercent ?: if (wholesale > 0.0) {
            ((mep / wholesale - 1.0) * 100.0).coerceAtLeast(0.0)
        } else {
            0.0
        }
        val previousGap = market?.fxGap14dAgoPercent
            ?: settings.previousFxGapPercent.takeIf { it >= 0.0 }
        val gapSpeed = previousGap?.let { fxGap - it } ?: 0.0
        val blueGap = market?.blueGapPercent ?: if (blue > 0.0 && wholesale > 0.0) {
            ((blue / wholesale - 1.0) * 100.0).coerceAtLeast(0.0)
        } else {
            0.0
        }

        val shortTna = market?.shortTnaPercent?.takeIf { it > 0.0 }
            ?: referenceTnaPercent.takeIf { it > 0.0 }
        val shortTem = (shortTna ?: 0.0) / 12.0
        val devaluation = settings.monthlyDevaluationPercent.coerceAtLeast(0.0)
        val realMonthly = if (shortTna != null) {
            ((1.0 + shortTem / 100.0) / (1.0 + devaluation / 100.0) - 1.0) * 100.0
        } else {
            0.0
        }
        val realAnnual = if (shortTna != null) {
            ((1.0 + realMonthly / 100.0).pow(12.0) - 1.0) * 100.0
        } else {
            0.0
        }
        val carryCushion = if (shortTna != null) shortTem - devaluation else 0.0

        val gapLevelScore = when {
            fxGap < CALM_FX_GAP -> 0
            fxGap <= TENSE_FX_GAP -> 15
            else -> GAP_LEVEL_MAX_SCORE
        }
        val gapDoubled = previousGap != null && previousGap > 0.0 && fxGap >= previousGap * 2.0
        val gapRoseFive = previousGap != null && gapSpeed >= FX_GAP_SPEED_PP
        val gapSpeedScore = if (gapDoubled || gapRoseFive) GAP_SPEED_MAX_SCORE else 0
        val blueGapScore = if (blueGap > BLUE_GAP_ALERT) BLUE_GAP_MAX_SCORE else 0
        val cushionScore = when {
            shortTna == null -> 20
            carryCushion >= CUSHION_FULL -> 0
            carryCushion >= CUSHION_HALF -> 10
            carryCushion >= 0.0 -> 20
            else -> CUSHION_MAX_SCORE
        }

        val countryLevel = market?.countryRiskPoints ?: settings.countryRiskPoints
        val countryChange = market?.countryRisk30dChange ?: settings.countryRisk30dChange
        val countryConfigured = countryLevel > 0
        val countryLevelScore = when {
            !countryConfigured -> 0
            countryLevel < COUNTRY_LEVEL_LOW -> 0
            countryLevel <= COUNTRY_LEVEL_HIGH -> 10
            else -> COUNTRY_LEVEL_MAX_SCORE
        }
        val trendActive = countryConfigured && when {
            countryChange > COUNTRY_TREND_ENTER -> true
            countryRiskTrendActive && countryChange >= COUNTRY_TREND_EXIT -> true
            else -> false
        }
        val countryTrendScore = if (trendActive) COUNTRY_TREND_MAX_SCORE else 0
        val countryScore = countryLevelScore + countryTrendScore
        val countryCeiling = countryConfigured &&
            (countryLevel > COUNTRY_LEVEL_HIGH || trendActive)

        val scoreBeforeCap = gapLevelScore + gapSpeedScore + blueGapScore +
            cushionScore + countryScore
        val score = scoreBeforeCap.coerceAtMost(TOTAL_CAP)

        val plainBand = when {
            score >= HIGH_ENTER -> CarryRiskBand.HIGH
            score <= LOW_ENTER -> CarryRiskBand.LOW
            else -> CarryRiskBand.MODERATE
        }
        val previousBand = settings.previousCarryBand
        val hysteresisBand = when {
            previousBand == CarryRiskBand.HIGH ->
                if (score > HIGH_EXIT) CarryRiskBand.HIGH else plainBand
            previousBand == CarryRiskBand.MODERATE && score <= LOW_ENTER ->
                if (score <= LOW_EXIT_IMPROVE) CarryRiskBand.LOW else CarryRiskBand.MODERATE
            previousBand == CarryRiskBand.LOW && score <= LOW_ENTER -> CarryRiskBand.LOW
            else -> plainBand
        }
        val hysteresisApplied = hysteresisBand != plainBand

        var band = hysteresisBand
        if (countryCeiling) band = atLeast(band, CarryRiskBand.MODERATE)

        val electoralCap = electoralGreenCapPercent(today, settings.electoralCalendarEnabled)
        val riskAdjustedTarget = when (band) {
            CarryRiskBand.LOW -> minOf(GREEN_MAX_PESO, electoralCap)
            CarryRiskBand.MODERATE -> target
            CarryRiskBand.HIGH -> redTarget
        }.coerceIn(0.0, 100.0)
        val electoralCapApplied = band == CarryRiskBand.LOW && electoralCap < GREEN_MAX_PESO

        val deviation = pesoShare - target
        val guardrail = liquidityGuardrail(valuation, target, settings, today)

        val suggestion = buildSuggestion(
            band = band,
            target = target,
            redTarget = redTarget,
            greenTarget = riskAdjustedTarget,
            electoralCapApplied = electoralCapApplied,
            countryCeiling = countryCeiling,
            countryLevel = countryLevel,
            trendActive = trendActive,
            countryChange = countryChange,
            gapSpeedAlert = gapSpeedScore > 0,
            guardrailMonths = settings.liquidityGuardrailMaxMonths,
            hasOverweight = guardrail.overweightCents > 0L,
        )

        val gapSpeedDetail = if (previousGap == null) {
            "Sin lectura de 14 días atrás: no se puede medir la velocidad."
        } else {
            "Hace 14 días ${formatPercent(previousGap, 1)} → " +
                "${formatSignedPp(gapSpeed)} en dos semanas" +
                if (gapDoubled) " (se duplicó)." else "."
        }
        val factors = listOf(
            MacroRiskFactor(
                key = "fx_gap",
                label = "Brecha MEP",
                score = gapLevelScore,
                maxScore = GAP_LEVEL_MAX_SCORE,
                detail = "MEP ${formatFx(mep)} ÷ mayorista ${formatFx(wholesale)} → " +
                    "brecha ${formatPercent(fxGap, 1)} (0 si <5%; 15 si 5–12%; " +
                    "30 si >12%).",
            ),
            MacroRiskFactor(
                key = "gap_speed",
                label = "Velocidad de la brecha (14 días)",
                score = gapSpeedScore,
                maxScore = GAP_SPEED_MAX_SCORE,
                detail = gapSpeedDetail,
            ),
            MacroRiskFactor(
                key = "blue_gap",
                label = "Brecha del blue",
                score = blueGapScore,
                maxScore = BLUE_GAP_MAX_SCORE,
                detail = "Blue ${formatFx(blue)} ÷ mayorista → " +
                    "${formatPercent(blueGap, 1)} · +10 si supera 5%.",
            ),
            MacroRiskFactor(
                key = "carry_cushion",
                label = "Colchón de carry",
                score = cushionScore,
                maxScore = CUSHION_MAX_SCORE,
                detail = if (shortTna != null) {
                    "TEM corta ${formatPercent(shortTem, 2)} − crawl " +
                        "${formatPercent(devaluation, 1)} = " +
                        "${formatSignedPercent(carryCushion, 2)}/mes " +
                        "(0 si ≥1,5; 10 si 0,5–1,5; 20 si 0–0,5; 30 si negativo)."
                } else {
                    "Sin TNA corta en pesos. Se usa un puntaje neutro (20/30)."
                },
            ),
            MacroRiskFactor(
                key = "country_risk",
                label = "Riesgo país",
                score = countryScore,
                maxScore = COUNTRY_LEVEL_MAX_SCORE + COUNTRY_TREND_MAX_SCORE,
                detail = if (countryConfigured) {
                    "Nivel $countryLevel pts ($countryLevelScore/20) · " +
                        "30 días ${formatSignedPoints(countryChange)} pts " +
                        "($countryTrendScore/10, entrada +150, salida +75)."
                } else {
                    "Sin dato. Se puede cargar a mano en Ajustes."
                },
            ),
            MacroRiskFactor(
                key = "deviation",
                label = "Desvío de cartera",
                score = 0,
                maxScore = 0,
                detail = "Cartera ${formatPercent(pesoShare, 1)} vs. meta " +
                    "${formatPercent(target, 1)} → ${formatPp(deviation)}. " +
                    "No suma al índice: se usa para dimensionar el flujo.",
            ),
        )

        val components = listOf(
            CarryRiskComponent(
                key = "fx_gap",
                label = "Brecha MEP",
                points = gapLevelScore,
                maxPoints = GAP_LEVEL_MAX_SCORE,
                input = "Brecha ${formatPercent(fxGap, 2)}",
                rule = "<5% → 0 · 5–12% → 15 · >12% → 30",
                detail = "MEP ${formatFx(mep)} ÷ mayorista ${formatFx(wholesale)} − 1.",
            ),
            CarryRiskComponent(
                key = "gap_speed",
                label = "Velocidad de la brecha",
                points = gapSpeedScore,
                maxPoints = GAP_SPEED_MAX_SCORE,
                input = if (previousGap == null) {
                    "Sin dato previo"
                } else {
                    "${formatSignedPp(gapSpeed)} en 14 días"
                },
                rule = "+15 si se duplicó en 2 semanas o subió ≥5 pp",
                detail = gapSpeedDetail,
            ),
            CarryRiskComponent(
                key = "blue_gap",
                label = "Brecha del blue",
                points = blueGapScore,
                maxPoints = BLUE_GAP_MAX_SCORE,
                input = "Brecha ${formatPercent(blueGap, 2)}",
                rule = ">5% → +10; si no, 0",
                detail = "Blue ${formatFx(blue)} ÷ mayorista − 1.",
            ),
            CarryRiskComponent(
                key = "carry_cushion",
                label = "Colchón de carry",
                points = cushionScore,
                maxPoints = CUSHION_MAX_SCORE,
                input = if (shortTna == null) {
                    "Sin dato"
                } else {
                    "${formatSignedPercent(carryCushion, 2)}/mes"
                },
                rule = "≥1,5% → 0 · 0,5–1,5% → 10 · 0–0,5% → 20 · negativo → 30",
                detail = "TEM corta ${formatPercent(shortTem, 2)} − crawl " +
                    "${formatPercent(devaluation, 1)}.",
            ),
            CarryRiskComponent(
                key = "country_level",
                label = "Riesgo país (nivel)",
                points = countryLevelScore,
                maxPoints = COUNTRY_LEVEL_MAX_SCORE,
                input = if (countryConfigured) "$countryLevel pts" else "Sin dato",
                rule = "<600 → 0 · 600–800 → 10 · >800 → 20",
                detail = "Nivel del último cierre disponible.",
            ),
            CarryRiskComponent(
                key = "country_trend",
                label = "Riesgo país (30 días)",
                points = countryTrendScore,
                maxPoints = COUNTRY_TREND_MAX_SCORE,
                input = formatSignedPoints(countryChange) + " pts",
                rule = "+10 con suba >150; se apaga recién por debajo de +75",
                detail = "Entrada en +150 y salida con histéresis en +75 " +
                    (if (trendActive) "(activo)." else "(inactivo)."),
            ),
            CarryRiskComponent(
                key = "deviation",
                label = "Desvío de cartera",
                points = 0,
                maxPoints = 0,
                input = formatPp(deviation),
                rule = "Informativo: no suma al índice",
                detail = "Cartera ${formatPercent(pesoShare, 1)} vs. meta " +
                    "${formatPercent(target, 1)}. Se usa para dimensionar el flujo.",
                isInformational = true,
            ),
        )

        val marketMep = market?.mepRate != null
        val marketCountry = market?.countryRiskPoints != null
        val marketTna = market?.shortTnaPercent != null
        val dataPoints = listOf(
            CarryRiskDataPoint(
                label = "Dólar MEP",
                value = formatFx(mep),
                source = if (marketMep) "ArgentinaDatos · bolsa" else "DolarAPI / respaldo",
                asOf = market?.fxDate,
                isFallback = !marketMep,
            ),
            CarryRiskDataPoint(
                label = "Dólar mayorista",
                value = formatFx(wholesale),
                source = if (market?.wholesaleRate != null) {
                    "ArgentinaDatos · mayorista"
                } else {
                    "Dólar oficial / respaldo"
                },
                asOf = market?.fxDate,
                isFallback = market?.wholesaleRate == null,
            ),
            CarryRiskDataPoint(
                label = "Dólar blue",
                value = formatFx(blue),
                source = if (market?.blueRate != null) {
                    "ArgentinaDatos · blue"
                } else {
                    "Sin dato automático"
                },
                asOf = market?.fxDate,
                isFallback = market?.blueRate == null,
            ),
            CarryRiskDataPoint(
                label = "Riesgo país",
                value = if (countryConfigured) "$countryLevel pts" else "Sin dato",
                source = if (marketCountry) "ArgentinaDatos · riesgo país" else "Ajustes (manual)",
                asOf = market?.countryRiskDate,
                isFallback = !marketCountry,
            ),
            CarryRiskDataPoint(
                label = "Variación 30 d del riesgo país",
                value = formatSignedPoints(countryChange) + " pts",
                source = if (marketCountry) "ArgentinaDatos · riesgo país" else "Ajustes (manual)",
                asOf = market?.countryRiskDate,
                isFallback = !marketCountry,
            ),
            CarryRiskDataPoint(
                label = "TNA plazo fijo 30 d (mediana)",
                value = if (shortTna != null) formatPercent(shortTna, 2) else "Sin dato",
                source = if (marketTna) {
                    "ArgentinaDatos · BCRA"
                } else if (referenceTnaPercent > 0.0) {
                    "Cartera / TNA manual"
                } else {
                    "Sin dato automático"
                },
                asOf = market?.shortTnaDate,
                isFallback = !marketTna,
            ),
            CarryRiskDataPoint(
                label = "Crawl mensual esperado",
                value = formatPercent(devaluation, 1),
                source = "Ajustes",
            ),
        )

        val notes = buildList {
            if (scoreBeforeCap > TOTAL_CAP) {
                add("El total teórico ($scoreBeforeCap) se topa en 100.")
            }
            if (countryCeiling) {
                add(
                    "Techo AMARILLO: riesgo país > 800 o variación de 30 días activa " +
                        "(${formatSignedPoints(countryChange)} pts).",
                )
            }
            if (hysteresisApplied) {
                add(
                    "Histéresis: para mejorar de estado el índice debe caer 10 puntos " +
                        "por debajo del umbral (ROJO sale en ≤55; VERDE se entra en ≤20).",
                )
            }
            if (electoralCapApplied) {
                add(
                    "Calendario electoral: techo VERDE de " +
                        "${formatPercent(electoralCap, 0)} en pesos.",
                )
            }
            if (market == null || !market.hasAnyData) {
                add("Sin datos automáticos: se usan los valores manuales de Ajustes.")
            } else if (market.sources.isNotEmpty()) {
                add("Fuentes: ${market.sources.joinToString(" · ")}.")
            }
        }

        return CarryRiskAssessment(
            score = score,
            band = band,
            rawBand = plainBand,
            suggestion = suggestion,
            realMonthlyRatePercent = realMonthly,
            realAnnualRatePercent = realAnnual,
            carryCushionPercent = carryCushion,
            shortTemPercent = shortTem,
            fxGapPercent = fxGap,
            fxGapPreviousPercent = previousGap,
            fxGapSpeedPp = gapSpeed,
            blueGapPercent = blueGap,
            officialRate = official,
            mepRate = mep,
            wholesaleRate = wholesale,
            blueRate = blue,
            referenceTnaPercent = shortTna ?: 0.0,
            monthlyDevaluationPercent = devaluation,
            pesoSharePercent = pesoShare,
            deviationPp = deviation,
            riskAdjustedTargetPesoPercent = riskAdjustedTarget,
            strategicTargetPesoPercent = target,
            redTargetPesoPercent = redTarget,
            countryRiskPoints = countryLevel,
            countryRisk30dChange = countryChange,
            countryRiskDate = market?.countryRiskDate,
            countryRiskTrendActive = trendActive,
            countryRiskCeilingActive = countryCeiling,
            hysteresisApplied = hysteresisApplied,
            previousBand = previousBand,
            electoralCapPesoPercent = electoralCap,
            electoralCapApplied = electoralCapApplied,
            liquidityGuardrail = guardrail,
            factors = factors,
            marketFetchedAtMillis = market?.fetchedAtMillis?.takeIf { it > 0L },
            breakdown = CarryRiskBreakdown(
                components = components,
                dataPoints = dataPoints,
                scoreBeforeCap = scoreBeforeCap,
                scoreCapNote = if (scoreBeforeCap > TOTAL_CAP) {
                    "El máximo teórico es 115; el índice se topa en 100."
                } else {
                    null
                },
                notes = notes,
            ),
        )
    }

    /**
     * The overweight above [target] must sit in instruments maturing within
     * [AppSettings.liquidityGuardrailMaxMonths] months or in immediate redemption
     * (FCI T+0 / T+1). Anything longer is flagged as illiquid overweight.
     */
    fun liquidityGuardrail(
        valuation: PortfolioValuation,
        target: Double,
        settings: AppSettings,
        today: LocalDate = DateUtils.today(),
    ): LiquidityGuardrail {
        val maxMonths = settings.liquidityGuardrailMaxMonths.coerceAtLeast(1)
        if (!settings.liquidityGuardrailEnabled) return LiquidityGuardrail.disabled(maxMonths)

        val total = valuation.totalArsCents.coerceAtLeast(0L)
        val pesos = valuation.arsExposureCents.coerceIn(0L, total)
        val overweight = (pesos - total * target.coerceIn(0.0, 100.0) / 100.0)
            .roundToLong()
            .coerceAtLeast(0L)
        if (overweight <= 0L) {
            return LiquidityGuardrail(
                overweightCents = 0L,
                liquidPesoCents = 0L,
                illiquidOverweightCents = 0L,
                maxMonths = maxMonths,
                isSatisfied = true,
                detail = "Sin sobrepeso en pesos: no hay tramo por encima de la meta.",
            )
        }

        val horizon = today.plusMonths(maxMonths.toLong())
        val holdingLiquid = valuation.holdings
            .filter { hv ->
                !hv.isDollarExposure &&
                    isLiquidForOverweight(hv.holding.assetType, hv.holding.maturityDate, horizon)
            }
            .sumOf { it.valueArsCents }
        val liquid = holdingLiquid.coerceIn(0L, pesos)
        val illiquidOverweight = (overweight - liquid).coerceAtLeast(0L)
        val satisfied = illiquidOverweight == 0L

        val detail = if (satisfied) {
            "El sobrepeso de ${MoneyFormatter.ars(overweight)} está cubierto por " +
                "${MoneyFormatter.ars(liquid)} en instrumentos ≤$maxMonths meses o T+0/24 h."
        } else {
            "${MoneyFormatter.ars(illiquidOverweight)} del sobrepeso está en instrumentos " +
                "de más de $maxMonths meses. Pasalo a letras cortas o FCI T+0 antes de mantenerlo."
        }

        return LiquidityGuardrail(
            overweightCents = overweight,
            liquidPesoCents = liquid,
            illiquidOverweightCents = illiquidOverweight,
            maxMonths = maxMonths,
            isSatisfied = satisfied,
            detail = detail,
        )
    }

    private fun isLiquidForOverweight(
        assetType: AssetType,
        maturity: LocalDate?,
        horizon: LocalDate,
    ): Boolean {
        if (maturity != null) return !maturity.isAfter(horizon)
        return assetType == AssetType.FCI
    }

    private fun buildSuggestion(
        band: CarryRiskBand,
        target: Double,
        redTarget: Double,
        greenTarget: Double,
        electoralCapApplied: Boolean,
        countryCeiling: Boolean,
        countryLevel: Int,
        trendActive: Boolean,
        countryChange: Int,
        gapSpeedAlert: Boolean,
        guardrailMonths: Int,
        hasOverweight: Boolean,
    ): String {
        val base = when (band) {
            CarryRiskBand.LOW -> if (electoralCapApplied) {
                "Entorno favorable, pero el calendario electoral limita el estado verde a " +
                    "${formatPercent(greenTarget, 0)} en pesos."
            } else {
                "Entorno favorable para carry: se tolera hasta " +
                    "${formatPercent(greenTarget, 0)} en pesos en instrumentos ≤$guardrailMonths " +
                    "meses o T+0."
            }
            CarryRiskBand.MODERATE ->
                "Mantener la base estructural ${formatPercent(target, 0)} pesos / " +
                    "${formatPercent(100.0 - target, 0)} dólares."
            CarryRiskBand.HIGH ->
                "Nuevos ingresos y vencimientos a cobertura en dólares hasta alcanzar el " +
                    "objetivo defensivo ${formatPercent(redTarget, 0)} / " +
                    "${formatPercent(100.0 - redTarget, 0)}."
        }
        val notes = buildList {
            if (countryCeiling && band != CarryRiskBand.HIGH) {
                val trend = if (trendActive) {
                    " · variación 30 días ${formatSignedPoints(countryChange)} pts activa"
                } else {
                    ""
                }
                add("Techo AMARILLO por riesgo país ($countryLevel pts$trend).")
            }
            if (gapSpeedAlert) {
                add("La brecha sumó +15 por velocidad (se duplicó o subió ≥5 pp en 2 semanas).")
            }
            if (hasOverweight && band != CarryRiskBand.LOW) {
                add("El sobrepeso en pesos debe estar en instrumentos ≤$guardrailMonths meses o T+0.")
            }
        }
        return if (notes.isEmpty()) base else "$base ${notes.joinToString(" ")}"
    }

    private fun atLeast(band: CarryRiskBand, floor: CarryRiskBand): CarryRiskBand =
        if (band.ordinal >= floor.ordinal) band else floor

    internal fun formatPercent(value: Double, decimals: Int): String =
        String.format(localeAr, "%.${decimals}f%%", value)

    internal fun formatSignedPercent(value: Double, decimals: Int): String {
        val sign = if (value >= 0.0) "+" else "−"
        return sign + formatPercent(abs(value), decimals)
    }

    internal fun formatPp(value: Double): String {
        val sign = if (value >= 0.0) "+" else "−"
        return sign + String.format(localeAr, "%.1f pp", abs(value))
    }

    internal fun formatSignedPp(value: Double): String = formatPp(value)

    internal fun formatSignedPoints(value: Int): String =
        (if (value >= 0) "+" else "−") + abs(value)

    internal fun formatFx(rate: Double): String =
        MoneyFormatter.arsWhole((rate * 100.0).roundToLong())
}
