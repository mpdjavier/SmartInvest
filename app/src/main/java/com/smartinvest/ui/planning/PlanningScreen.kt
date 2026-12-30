package com.smartinvest.ui.planning

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartinvest.domain.model.AllocationBucket
import com.smartinvest.domain.model.CalendarDayExpense
import com.smartinvest.domain.model.CarryRiskAssessment
import com.smartinvest.domain.model.CarryRiskBand
import com.smartinvest.domain.model.ExpenseAnalytics
import com.smartinvest.domain.model.ExpenseCalendar
import com.smartinvest.domain.model.SalaryPlan
import com.smartinvest.ui.components.AmountInput
import com.smartinvest.ui.components.InfoBanner
import com.smartinvest.ui.components.KeyValueRow
import com.smartinvest.ui.components.LinearBar
import com.smartinvest.ui.components.MetricPill
import com.smartinvest.ui.components.MonthSelector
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
import java.time.YearMonth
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
                        "Semáforo de carry, asignador del sueldo y gastos",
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

        item {
            ExpenseSummaryCard(
                expenses = state.expenses,
                bankMovementCount = state.bankMovementCount,
                bankStatementCount = state.bankStatementCount,
            )
        }

        if (state.bankMovementCount > 0 || state.bankStatementCount > 0) {
            item {
                ExpenseCalendarCard(
                    expenses = state.expenses,
                    calendarMonth = state.calendarMonth,
                    onPrevious = viewModel::previousCalendarMonth,
                    onNext = viewModel::nextCalendarMonth,
                )
            }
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
            supportingText = "Se descuenta la reserva de liquidez (o el colchón de gastos fijos si es mayor) y el resto se reparte entre pesos y dólares.",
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
                label = if (plan.liquidityUsesCushion) {
                    "Reserva de liquidez (colchón de fijos)"
                } else {
                    "Reserva 24/7"
                },
                value = Fmt.ars(plan.liquidityCents),
                valueColor = Amber,
            )
        }
        if (plan.fixedExpenseCushionCents > 0L && plan.liquidityUsesCushion) {
            Text(
                "El colchón de gastos fijos proyectado es ${Fmt.ars(plan.fixedExpenseCushionCents)} " +
                    "y reemplaza a la reserva configurada en Ajustes.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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

@Composable
private fun ExpenseSummaryCard(
    expenses: ExpenseAnalytics?,
    bankMovementCount: Int,
    bankStatementCount: Int,
) {
    SmartCard {
        SectionHeader(
            title = "Gastos y colchón mensual",
            subtitle = if (bankStatementCount > 0) {
                "$bankStatementCount resumen(es) bancarios · $bankMovementCount movimiento(s)"
            } else {
                "Estadísticas a partir de resúmenes bancarios"
            },
        )
        Spacer(Modifier.height(10.dp))

        if (expenses == null || (bankMovementCount == 0 && bankStatementCount == 0)) {
            Text(
                "Importá los resúmenes mensuales de Galicia, Mercado Pago o Ualá en la pestaña Importar " +
                    "para ver el promedio de gastos fijos, el colchón sugerido y el calendario de pagos.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SmartCard
        }

        if (bankMovementCount == 0) {
            InfoBanner(
                text = "Los resúmenes importados no registran movimientos. Cargá otros meses para calcular estadísticas.",
                color = Amber,
            )
            return@SmartCard
        }

        if (!expenses.hasExpenseData) {
            Text(
                "No encontré gastos en los movimientos importados.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SmartCard
        }

        val coverageText = buildString {
            if (expenses.coverageDays > 0) append("${expenses.coverageDays} días cubiertos")
            val start = expenses.coverageStart
            val end = expenses.coverageEnd
            if (start != null && end != null) {
                if (isNotEmpty()) append(" · ")
                append("${Fmt.shortDate(start)} a ${Fmt.shortDate(end)}")
            }
        }
        if (coverageText.isNotBlank()) {
            Text(
                "Promedios calculados sobre $coverageText.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
        }

        KeyValueRow(
            label = "Gasto fijo mensual promedio",
            value = Fmt.ars(expenses.monthlyFixedAverageCents),
            valueColor = Amber,
            strong = true,
        )
        KeyValueRow(
            label = "Colchón recomendado (${expenses.cushionMonths} mes(es))",
            value = Fmt.ars(expenses.recommendedCushionCents),
            valueColor = Emerald,
            strong = true,
        )
        if (expenses.fixedCategories.isNotEmpty()) {
            Text(
                "Categorías fijas: ${expenses.fixedCategories.joinToString(", ") { it.label }}. " +
                    "Se pueden cambiar en Ajustes.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (expenses.categoryStats.isNotEmpty()) {
            ThinDivider()
            Text(
                "GASTO PROMEDIO POR CATEGORÍA",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            expenses.categoryStats.forEach { stat ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stat.category.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            if (stat.isFixed) {
                                Spacer(Modifier.width(6.dp))
                                TagPill(text = "Fijo", color = Amber)
                            }
                        }
                        Text(
                            "${stat.count} mov. · ${Fmt.percent(stat.sharePercent, 0)} del gasto · total ${Fmt.compact(stat.totalCents)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            Fmt.ars(stat.monthlyAverageCents),
                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = PlexMono),
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "promedio mensual",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (expenses.monthlyStats.isNotEmpty()) {
            ThinDivider()
            Text(
                "RESUMEN POR MES",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            expenses.monthlyStats.take(6).forEach { monthStat ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            Fmt.month(monthStat.month),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            "${monthStat.movementCount} mov. · fijos ${Fmt.ars(monthStat.fixedTotalCents)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        Fmt.ars(monthStat.totalOutflowCents),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = PlexMono),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpenseCalendarCard(
    expenses: ExpenseAnalytics?,
    calendarMonth: YearMonth,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    val calendar = expenses?.calendar
    SmartCard {
        SectionHeader(
            title = "Calendario de pagos",
            subtitle = if (calendar != null && calendar.hasProjection && calendar.basisMonth != null) {
                "Proyección de ${Fmt.month(calendar.basisMonth)} sobre ${Fmt.month(calendar.month)}"
            } else {
                "Dinero necesario por día según el mes anterior"
            },
        )
        Spacer(Modifier.height(10.dp))
        MonthSelector(
            label = Fmt.month(calendarMonth),
            onPrevious = onPrevious,
            onNext = onNext,
        )
        Spacer(Modifier.height(10.dp))

        if (calendar == null || !calendar.hasProjection) {
            InfoBanner(
                text = "No hay gastos fijos del mes anterior a ${Fmt.month(calendarMonth)} para proyectar. " +
                    "Cargá resúmenes de meses anteriores o revisá las categorías fijas en Ajustes.",
                color = Amber,
            )
            return@SmartCard
        }

        KeyValueRow(
            label = "Total estimado del mes",
            value = Fmt.ars(calendar.totalCents),
            valueColor = Amber,
            strong = true,
        )
        Spacer(Modifier.height(8.dp))
        ExpenseCalendarGrid(calendar)
        ThinDivider()
        Text(
            "DETALLE POR DÍA",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        calendar.days
            .filter { it.amountCents > 0L }
            .forEach { day ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        day.date.dayOfMonth.toString().padStart(2, '0'),
                        modifier = Modifier.width(28.dp),
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = PlexMono),
                        color = Amber,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Column(Modifier.weight(1f)) {
                        day.items.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 3.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        item.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    val detail = buildString {
                                        append(item.category.label)
                                        append(" · ")
                                        append(item.source.label)
                                        if (item.detail.isNotBlank()) {
                                            append(" · ")
                                            append(item.detail)
                                        }
                                    }
                                    Text(
                                        detail,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    Fmt.ars(item.amountCents),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = PlexMono),
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
    }
}

@Composable
private fun ExpenseCalendarGrid(calendar: ExpenseCalendar) {
    val leading = calendar.month.atDay(1).dayOfWeek.value - 1 // Monday = 0
    val cells = buildList<CalendarDayExpense?> {
        repeat(leading) { add(null) }
        addAll(calendar.days)
        val remainder = size % 7
        if (remainder != 0) repeat(7 - remainder) { add(null) }
    }
    val weekdays = listOf("L", "M", "M", "J", "V", "S", "D")
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            weekdays.forEach { day ->
                Text(
                    day,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        cells.chunked(7).forEach { week ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                week.forEach { day ->
                    if (day == null) {
                        Spacer(
                            Modifier
                                .weight(1f)
                                .height(50.dp),
                        )
                    } else {
                        val hasAmount = day.amountCents > 0L
                        val shape = MaterialTheme.shapes.small
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .clip(shape)
                                .background(if (hasAmount) Amber.copy(alpha = 0.14f) else Color.Transparent)
                                .border(
                                    width = 1.dp,
                                    color = if (hasAmount) Amber.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
                                    shape = shape,
                                )
                                .padding(horizontal = 2.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                day.date.dayOfMonth.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (hasAmount) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (hasAmount) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            if (hasAmount) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    Fmt.calendarAmount(day.amountCents),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Amber,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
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
