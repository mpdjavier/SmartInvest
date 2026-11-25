package com.smartinvest.ui.investments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartinvest.domain.engine.DollarSeasonalityReport
import com.smartinvest.domain.engine.SeasonalityBias
import com.smartinvest.domain.engine.SeasonalityBucketStat
import com.smartinvest.domain.engine.SeasonalityPeriod
import com.smartinvest.domain.model.DollarSeriesKind
import com.smartinvest.ui.components.ChipRow
import com.smartinvest.ui.components.InfoBanner
import com.smartinvest.ui.components.LinearBar
import com.smartinvest.ui.components.NumberStepper
import com.smartinvest.ui.components.SectionHeader
import com.smartinvest.ui.components.SmartCard
import com.smartinvest.ui.components.StatTile
import com.smartinvest.ui.components.TagPill
import com.smartinvest.ui.components.ThinDivider
import com.smartinvest.ui.theme.Amber
import com.smartinvest.ui.theme.Emerald
import com.smartinvest.ui.theme.PlexMono
import com.smartinvest.ui.theme.Rose
import com.smartinvest.ui.theme.Sky
import com.smartinvest.ui.theme.TextSecondary
import com.smartinvest.ui.util.Fmt
import kotlin.math.abs

@Composable
fun DollarSeasonalityScreen(
    viewModel: DollarSeasonalityViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            InfoBanner(
                "Promedios históricos de variación del dólar por mes y por semana. " +
                    "Es una guía orientativa, no una predicción: sirve para comparar épocas, " +
                    "no para decidir sola.",
                color = Amber,
            )
        }

        item {
            SmartCard {
                SectionHeader(
                    title = "Serie y ventana",
                    subtitle = "Elegí la cotización, el corte y cuántos años mirar",
                )
                Spacer(Modifier.height(10.dp))
                ChipRow(
                    options = DollarSeriesKind.entries,
                    selected = state.kind,
                    label = { it.label },
                    onSelect = viewModel::setKind,
                )
                Spacer(Modifier.height(8.dp))
                ChipRow(
                    options = SeasonalityPeriod.entries,
                    selected = state.period,
                    label = { it.label },
                    onSelect = viewModel::setPeriod,
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NumberStepper(
                        label = "Años hacia atrás",
                        value = state.years,
                        onChange = viewModel::setYears,
                        min = 1,
                        max = 10,
                    )
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = viewModel::reload, enabled = !state.isLoading) {
                        Text("Actualizar")
                    }
                }
            }
        }

        if (state.isLoading) {
            item {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Cargando serie de ${state.kind.label}…",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
            return@LazyColumn
        }

        state.error?.let { error ->
            item { InfoBanner(error, color = Rose) }
        }

        val report = state.report
        if (report != null) {
            item { SeasonalitySummaryCard(report) }
            item {
                SectionHeader(
                    title = if (report.period == SeasonalityPeriod.MONTH) {
                        "Promedio por mes"
                    } else {
                        "Promedio por semana ISO"
                    },
                    subtitle = "${report.observations} variaciones · ${report.pointsUsed} cierres · " +
                        "${Fmt.shortDate(report.fromDate)} a ${Fmt.shortDate(report.toDate)}",
                )
            }
            val maxAbs = report.stats.maxOfOrNull { abs(it.averageChangePercent) } ?: 1.0
            items(report.stats) { stat ->
                SeasonalityStatRow(
                    stat = stat,
                    isCurrent = stat.index == report.currentIndex,
                    maxAbs = maxAbs,
                )
            }
            item {
                ThinDivider()
                Text(
                    "Cómo leerlo: si un período subió menos que el promedio histórico, comprar " +
                        "dólares ahí suele ser relativamente más barato; si subió más, conviene " +
                        "vender o esperar. Los promedios cambian con el régimen macro y el crawling " +
                        "peg. No es asesoramiento financiero.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SeasonalitySummaryCard(report: DollarSeasonalityReport) {
    SmartCard {
        SectionHeader(
            title = "Lectura rápida",
            subtitle = "Período actual y mejores ventanas históricas",
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Ahora · ${report.currentLabel}",
                value = report.currentChangePercent?.let { Fmt.signedPercent(it, 2) } ?: "—",
                accent = changeColor(report.currentChangePercent),
                modifier = Modifier.weight(1f),
                caption = report.currentStat?.let {
                    "Promedio ${Fmt.signedPercent(it.averageChangePercent, 2)} · n=${it.sampleCount}"
                },
                help = "Variación del período en curso y promedio histórico del mismo período.",
            )
            StatTile(
                label = "Promedio general",
                value = Fmt.signedPercent(report.overallAverageChangePercent, 2),
                accent = changeColor(report.overallAverageChangePercent),
                modifier = Modifier.weight(1f),
                caption = "${report.period.label} · últimos ${report.years} años",
                help = "Variación promedio de todos los meses o semanas de la ventana.",
            )
        }
        ThinDivider()
        report.bestBuy?.let { best ->
            KeyLine(
                label = "Mejor época para comprar",
                value = best.label,
                detail = "promedio ${Fmt.signedPercent(best.averageChangePercent, 2)} · n=${best.sampleCount}",
                color = Emerald,
            )
        }
        report.bestSell?.let { best ->
            KeyLine(
                label = "Mejor época para vender",
                value = best.label,
                detail = "promedio ${Fmt.signedPercent(best.averageChangePercent, 2)} · n=${best.sampleCount}",
                color = Rose,
            )
        }
        report.currentStat?.let { current ->
            ThinDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Sesgo histórico de ${report.currentLabel}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        current.bias.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                TagPill(current.bias.label, biasColor(current.bias))
            }
        }
    }
}

@Composable
private fun KeyLine(label: String, value: String, detail: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            value,
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = PlexMono),
            color = color,
        )
    }
}

@Composable
private fun SeasonalityStatRow(stat: SeasonalityBucketStat, isCurrent: Boolean, maxAbs: Double) {
    val color = when (stat.bias) {
        SeasonalityBias.BUY -> Emerald
        SeasonalityBias.NEUTRAL -> Amber
        SeasonalityBias.SELL -> Rose
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isCurrent) {
                    Sky.copy(alpha = 0.10f)
                } else {
                    MaterialTheme.colorScheme.surface
                },
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(58.dp)) {
            Text(
                stat.label,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = PlexMono,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (isCurrent) Sky else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "n=${stat.sampleCount}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Fmt.signedPercent(stat.averageChangePercent, 2),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = PlexMono),
                    color = changeColor(stat.averageChangePercent),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "mediana ${Fmt.signedPercent(stat.medianChangePercent, 2)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                )
            }
            Spacer(Modifier.height(4.dp))
            LinearBar(
                fraction = (abs(stat.averageChangePercent) / maxAbs.coerceAtLeast(0.01)).toFloat(),
                color = changeColor(stat.averageChangePercent),
                height = 5,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "Positivos ${Fmt.percent(stat.positiveSharePercent, 0)} · " +
                    "rango ${Fmt.signedPercent(stat.worstChangePercent, 2)} a " +
                    "${Fmt.signedPercent(stat.bestChangePercent, 2)}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }
        Spacer(Modifier.width(8.dp))
        TagPill(stat.bias.label, color)
    }
}

private fun changeColor(value: Double?): Color = when {
    value == null -> TextSecondary
    value > 0.0 -> Emerald
    value < 0.0 -> Rose
    else -> Amber
}

private fun biasColor(bias: SeasonalityBias): Color = when (bias) {
    SeasonalityBias.BUY -> Emerald
    SeasonalityBias.NEUTRAL -> Amber
    SeasonalityBias.SELL -> Rose
}
