package com.smartinvest.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartinvest.domain.model.AllocationBucket
import com.smartinvest.domain.model.CarryRiskAssessment
import com.smartinvest.domain.model.CarryRiskBand
import com.smartinvest.domain.model.SalaryPlan
import com.smartinvest.ui.components.AmountInput
import com.smartinvest.ui.components.InfoBanner
import com.smartinvest.ui.components.KeyValueRow
import com.smartinvest.ui.components.LinearBar
import com.smartinvest.ui.components.MetricPill
import com.smartinvest.ui.components.SectionHeader
import com.smartinvest.ui.components.SmartCard
import com.smartinvest.ui.components.TagPill
import com.smartinvest.ui.components.ThinDivider
import com.smartinvest.ui.theme.Amber
import com.smartinvest.ui.theme.Emerald
import com.smartinvest.ui.theme.PlexMono
import com.smartinvest.ui.theme.Rose
import com.smartinvest.ui.theme.Sky
import com.smartinvest.ui.util.Fmt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
fun PlanningScreen(
    viewModel: PlanningViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Planificar",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Semáforo de carry y asignador del sueldo",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = viewModel::refreshAll,
                    enabled = !state.isRefreshing,
                ) {
                    if (state.isRefreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Actualizar valores a hoy",
                            tint = Emerald,
                        )
                    }
                }
            }
        }

        state.statusMessage?.let { message ->
            item { InfoBanner(text = message, color = Sky) }
        }

        if (!state.hasHoldings) {
            item {
                InfoBanner(
                    text = "Todavía no cargaste tenencias. El semáforo se calcula con datos de mercado y los supuestos de Ajustes; el reparto del sueldo ya se puede usar.",
                    color = Amber,
                )
            }
        }

        item {
            val assessment = state.assessment
            if (assessment == null) {
                SmartCard {
                    Text(
                        "Calculando semáforo de carry…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                CarrySemaphoreCard(assessment)
            }
        }

        item {
            SalaryPlannerCard(
                salaryInput = state.salaryInput,
                plan = state.plan,
                assessment = state.assessment,
                onSalaryChange = viewModel::setSalaryInput,
            )
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun CarrySemaphoreCard(assessment: CarryRiskAssessment) {
    val bandColor = when (assessment.band) {
        CarryRiskBand.LOW -> Emerald
        CarryRiskBand.MODERATE -> Amber
        CarryRiskBand.HIGH -> Rose
    }

    SmartCard {
        SectionHeader(
            title = "Semáforo de carry",
            subtitle = "Solo variables de mercado · score 0 a 100",
            action = { MetricPill(text = "${assessment.score} / 100", color = bandColor) },
        )
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${assessment.band.emoji} ${assessment.band.label}",
                style = MaterialTheme.typography.titleLarge,
                color = bandColor,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            TagPill(text = assessment.band.rangeLabel, color = bandColor)
        }
        Spacer(Modifier.height(8.dp))
        LinearBar(
            fraction = (assessment.score / 100.0).toFloat().coerceIn(0f, 1f),
            color = bandColor,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            assessment.suggestion,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (assessment.rawBand != assessment.band) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Score crudo: ${assessment.rawBand.label} (${assessment.rawBand.rangeLabel}). " +
                    "Se aplica histéresis para evitar cambios bruscos.",
                style = MaterialTheme.typography.bodySmall,
                color = Amber,
            )
        }
        if (assessment.hysteresisApplied) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Histéresis activa: el estado anterior era ${assessment.previousBand?.label ?: "—"}.",
                style = MaterialTheme.typography.bodySmall,
                color = Amber,
            )
        }

        ThinDivider()

        KeyValueRow(
            label = "Meta de pesos (ajustada)",
            value = "${Fmt.percent(assessment.riskAdjustedTargetPesoPercent, 0)} ARS · " +
                "${Fmt.percent(assessment.riskAdjustedTargetDollarPercent, 0)} USD",
            valueColor = bandColor,
            strong = true,
        )
        KeyValueRow(
            label = "Meta estratégica",
            value = Fmt.percent(assessment.strategicTargetPesoPercent, 0),
        )
        KeyValueRow(
            label = "Meta defensiva (rojo)",
            value = Fmt.percent(assessment.redTargetPesoPercent, 0),
        )
        KeyValueRow(
            label = "Cartera actual",
            value = "${Fmt.percent(assessment.pesoSharePercent)} ARS · " +
                "${Fmt.percent(assessment.dollarSharePercent)} USD",
        )
        KeyValueRow(
            label = "Desvío vs. meta estratégica",
            value = signedPp(assessment.deviationPp),
            valueColor = if (abs(assessment.deviationPp) > 0.01) Amber else Emerald,
        )
        KeyValueRow(
            label = "Tasa real mensual / anual",
            value = "${Fmt.signedPercent(assessment.realMonthlyRatePercent, 2)} · " +
                "${Fmt.signedPercent(assessment.realAnnualRatePercent, 1)}",
            valueColor = if (assessment.realMonthlyRatePercent >= 0.0) Emerald else Rose,
        )

        Spacer(Modifier.height(6.dp))
        val guardrail = assessment.liquidityGuardrail
        Text(
            "Guardarraíl de liquidez (${guardrail.maxMonths} meses)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            guardrail.detail,
            style = MaterialTheme.typography.bodySmall,
            color = if (guardrail.isSatisfied) Emerald else Rose,
        )

        ThinDivider()
        Text(
            "COMPONENTES DEL ÍNDICE",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        assessment.factors.forEach { factor ->
            val pointsColor = when {
                factor.isInformational -> MaterialTheme.colorScheme.onSurfaceVariant
                factor.score == 0 -> Emerald
                factor.score >= factor.maxScore -> Rose
                else -> Amber
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        factor.label,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        factor.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    if (factor.isInformational) "info" else "${factor.score}/${factor.maxScore}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = PlexMono),
                    color = pointsColor,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (assessment.breakdown.notes.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            assessment.breakdown.notes.forEach { note ->
                Text(
                    "• $note",
                    style = MaterialTheme.typography.bodySmall,
                    color = Amber,
                )
                Spacer(Modifier.height(2.dp))
            }
        }

        ThinDivider()
        Text(
            "DATOS USADOS",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        assessment.breakdown.dataPoints.forEach { point ->
            Column(Modifier.padding(vertical = 3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        point.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        point.value,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = PlexMono),
                        color = if (point.isFallback) Amber else MaterialTheme.colorScheme.onSurface,
                    )
                }
                val sourceText = buildString {
                    append(point.source)
                    point.asOf?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                    if (point.isFallback) append(" · respaldo")
                }
                Text(
                    sourceText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        assessment.marketFetchedAtMillis?.let { millis ->
            Spacer(Modifier.height(4.dp))
            Text(
                "Datos automáticos actualizados: ${formatTimestamp(millis)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SalaryPlannerCard(
    salaryInput: String,
    plan: SalaryPlan?,
    assessment: CarryRiskAssessment?,
    onSalaryChange: (String) -> Unit,
) {
    SmartCard {
        SectionHeader(
            title = "Asignador de sueldo",
            subtitle = assessment?.let {
                "Meta del semáforo: ${Fmt.percent(it.riskAdjustedTargetPesoPercent, 0)} pesos · " +
                    "${Fmt.percent(it.riskAdjustedTargetDollarPercent, 0)} dólares"
            },
        )
        Spacer(Modifier.height(10.dp))
        AmountInput(
            value = salaryInput,
            onValueChange = onSalaryChange,
            label = "Sueldo neto mensual",
            prefix = "$",
            supportingText = "Se descuenta la reserva de liquidez de Ajustes y el resto se reparte entre pesos y dólares.",
        )
        Spacer(Modifier.height(12.dp))

        if (plan == null) {
            Text(
                "Ingresá tu sueldo neto para ver el reparto entre instrumentos.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SmartCard
        }

        KeyValueRow(label = "Sueldo neto", value = Fmt.ars(plan.netSalaryCents))
        if (plan.liquidityCents > 0L) {
            KeyValueRow(
                label = "Reserva 24/7",
                value = Fmt.ars(plan.liquidityCents),
                valueColor = Amber,
            )
        }
        KeyValueRow(
            label = "Monto a invertir",
            value = Fmt.ars(plan.investableCents),
            strong = true,
        )
        KeyValueRow(
            label = "→ Pesos (${plan.pesoPercentOfIncome}%)",
            value = Fmt.ars(plan.toPesosCents),
            valueColor = Emerald,
        )
        KeyValueRow(
            label = "→ Dólares (${plan.dollarPercentOfIncome}%)",
            value = Fmt.ars(plan.toDollarsCents),
            valueColor = Sky,
        )
        plan.band?.let { band ->
            Spacer(Modifier.height(4.dp))
            val bandColor = when (band) {
                CarryRiskBand.LOW -> Emerald
                CarryRiskBand.MODERATE -> Amber
                CarryRiskBand.HIGH -> Rose
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Semáforo aplicado",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TagPill(text = "${band.emoji} ${band.label} · ${Fmt.percent(plan.targetPesoPercent, 0)} ARS", color = bandColor)
            }
        }

        ThinDivider()
        Text(
            "DESTINO DE CADA TRAMO",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        plan.allocations.forEach { line ->
            if (line.isFixedAmount && line.amountCents <= 0L) return@forEach
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        line.bucket.label,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        line.bucket.destination,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        Fmt.ars(line.amountCents),
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = PlexMono),
                        fontWeight = FontWeight.SemiBold,
                    )
                    val percentLabel = if (line.bucket == AllocationBucket.LIQUIDITY) {
                        "${line.percent}% del sueldo"
                    } else {
                        "${line.percent}% de lo invertible"
                    }
                    Text(
                        percentLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            "Los pesos se reparten entre carry FCI y tasa fija; los dólares entre MEP y bonos soberanos. " +
                "Podés ajustar los porcentajes, la liquidez y las metas en Ajustes.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun signedPp(value: Double): String {
    val sign = if (value >= 0.0) "+" else "−"
    return sign + String.format(Locale.forLanguageTag("es-AR"), "%.1f pp", abs(value))
}

private fun formatTimestamp(millis: Long): String =
    runCatching {
        SimpleDateFormat("dd/MM HH:mm", Locale.forLanguageTag("es-AR")).format(Date(millis))
    }.getOrDefault("—")
