package com.smartinvest.ui.household

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartinvest.domain.engine.ExpenseReportEngine
import com.smartinvest.domain.model.ExpenseBucket
import com.smartinvest.domain.model.ExpenseMonthBucket
import com.smartinvest.domain.model.ExpensePeriod
import com.smartinvest.domain.model.ExpenseRecord
import com.smartinvest.domain.model.ExpenseReport
import com.smartinvest.domain.model.ExpenseScope
import com.smartinvest.domain.model.ExpenseTrend
import com.smartinvest.domain.model.RecurringExpense
import com.smartinvest.domain.model.WeeklyLiquidity
import com.smartinvest.ui.components.ChipRow
import com.smartinvest.ui.components.EmptyState
import com.smartinvest.ui.components.InfoBanner
import com.smartinvest.ui.components.KeyValueRow
import com.smartinvest.ui.components.LinearBar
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
import com.smartinvest.ui.util.Fmt
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs

/**
 * Expense report for a period: totals, per-category / per-method / per-member splits,
 * monthly evolution and the biggest purchases. Exports a CSV and a shareable summary.
 */
@Composable
fun ExpenseReportScreen(
    onEditExpense: (YearMonth, Long) -> Unit,
    viewModel: ExpenseReportViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val csvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val csv = viewModel.csv()
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(csv.toByteArray(Charsets.UTF_8))
            } ?: error("No se pudo abrir el archivo elegido")
        }.onFailure { error ->
            viewModel.reportExportError(error.message)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            ChipRow(
                options = ExpensePeriod.entries.toList(),
                selected = state.period,
                label = { it.label },
                onSelect = viewModel::setPeriod,
            )
        }

        state.message?.let { message ->
            item {
                Column {
                    InfoBanner(message, color = Rose)
                    TextButton(onClick = viewModel::clearMessage) { Text("Cerrar") }
                }
            }
        }

        when {
            state.isLoading -> item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 30.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }

            state.report.isEmpty -> item {
                EmptyState(
                    icon = Icons.Rounded.Description,
                    title = "Sin gastos para reportar",
                    message = "No hay movimientos en ${state.period.label.lowercase()}. " +
                        "Probá con otro período o cargá gastos en Hogar.",
                )
            }

            else -> {
                item { SummaryCard(state) }
                item {
                    WeeklyLiquidityCard(
                        report = state.report,
                        bufferPercent = state.bufferPercent,
                        liquidAvailableCents = state.liquidAvailableCents,
                        liquidSourceCount = state.liquidSourceCount,
                        onBufferChange = viewModel::setBufferPercent,
                    )
                }
                if (state.report.trend.hasComparison) {
                    item { TrendCard(state.report.trend) }
                }
                if (state.report.recurring.isNotEmpty()) {
                    item { RecurringCard(state.report, onEditExpense) }
                }
                if (state.report.monthly.size > 1) {
                    item { MonthlyCard(state.report.monthly) }
                }
                item {
                    BucketCard(
                        title = "Por categoría",
                        subtitle = "Dónde se concentra el gasto",
                        buckets = state.report.byCategory,
                        totalCents = state.report.totalCents,
                        color = Emerald,
                    )
                }
                item {
                    BucketCard(
                        title = "Por medio de pago",
                        subtitle = "Efectivo, transferencia, tarjeta o FCI",
                        buckets = state.report.byPaymentMethod,
                        totalCents = state.report.totalCents,
                        color = Sky,
                    )
                }
                if (state.report.byMember.size > 1) {
                    item {
                        BucketCard(
                            title = "Por integrante",
                            subtitle = "Quién pagó cada gasto",
                            buckets = state.report.byMember,
                            totalCents = state.report.totalCents,
                            color = Amber,
                        )
                    }
                }
                item {
                    TopExpensesCard(
                        records = state.report.topExpenses,
                        onEditExpense = onEditExpense,
                    )
                }
                item {
                    ExportCard(
                        onExportCsv = { csvLauncher.launch(state.fileName) },
                        onShareSummary = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Reporte de gastos · SmartInvest")
                                putExtra(Intent.EXTRA_TEXT, viewModel.summary())
                            }
                            context.startActivity(
                                Intent.createChooser(intent, "Compartir reporte"),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(state: ExpenseReportUiState) {
    val report = state.report
    SmartCard {
        SectionHeader(
            title = "Resumen del período",
            subtitle = "${state.periodLabel} · ${report.count} movimientos",
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Gasto total",
                value = Fmt.compact(report.totalCents),
                caption = if (report.monthsConsidered > 1) {
                    "${report.monthsConsidered} meses"
                } else {
                    "del período"
                },
                accent = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = "Promedio / mes",
                value = Fmt.compact(report.averagePerMonthCents),
                caption = "por mes con datos",
                accent = Emerald,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Ticket promedio",
                value = Fmt.compact(report.averageTicketCents),
                caption = "${report.count} movimientos",
                accent = Sky,
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = "Mayor gasto",
                value = report.largest?.let { Fmt.compact(it.impactCents) } ?: "—",
                caption = report.largest?.description,
                accent = Amber,
                modifier = Modifier.weight(1f),
            )
        }
        ThinDivider()
        KeyValueRow("Mediana mensual", Fmt.ars(report.medianMonthCents))
        KeyValueRow("Gastos directos", Fmt.ars(report.directCents))
        KeyValueRow("Cuotas del período", "${Fmt.ars(report.installmentCents)} · ${report.installmentCount}")
        KeyValueRow("Compartidos", Fmt.ars(report.sharedCents))
        if (report.ownCents > 0L) {
            KeyValueRow("Propios (sin dividir)", Fmt.ars(report.ownCents), valueColor = Sky)
        }
        if (report.otherCents > 0L) {
            KeyValueRow("Otra parte (efectivo)", Fmt.ars(report.otherCents), valueColor = Amber)
        }
    }
}

private val WEEKLY_BUFFER_OPTIONS = listOf(0.0, 10.0, 20.0)

@Composable
private fun WeeklyLiquidityCard(
    report: ExpenseReport,
    bufferPercent: Double,
    liquidAvailableCents: Long,
    liquidSourceCount: Int,
    onBufferChange: (Double) -> Unit,
) {
    val weekly = report.weekly
    if (!weekly.hasData) return
    val coverage = ExpenseReportEngine.weeklyCoverage(
        availableCents = liquidAvailableCents,
        weeklyCents = weekly.recommendedCents,
    )
    val weeksLabel = String.format(Locale.US, "%.1f", coverage.weeksCovered).replace('.', ',')
    val coverageColor = when {
        coverage.coversMonth -> Emerald
        coverage.isCovered -> Sky
        else -> Rose
    }
    SmartCard {
        SectionHeader(
            title = "Liquidez semanal",
            subtitle = "Cuánto conviene tener disponible para los gastos de una semana",
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Promedio semanal",
                value = Fmt.compact(weekly.averageCents),
                caption = "promedio mensual ÷ 4,33",
                accent = Emerald,
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = "Recomendado",
                value = Fmt.compact(weekly.recommendedCents),
                caption = if (bufferPercent == 0.0) "sin colchón" else "+${bufferPercent.toInt()}% de colchón",
                accent = Amber,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Semana típica",
                value = Fmt.compact(weekly.medianCents),
                caption = "según la mediana",
                accent = Sky,
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = "Semana más alta",
                value = Fmt.compact(weekly.peakCents),
                caption = "mes pico ÷ 4,33",
                accent = Rose,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Colchón para imprevistos",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        ChipRow(
            options = WEEKLY_BUFFER_OPTIONS,
            selected = bufferPercent,
            label = { if (it == 0.0) "Sin colchón" else "${it.toInt()}%" },
            onSelect = onBufferChange,
        )
        ThinDivider()
        KeyValueRow("Fijos por semana", Fmt.ars(weekly.fixedCents), valueColor = Amber)
        KeyValueRow("Variables por semana", Fmt.ars(weekly.variableCents), valueColor = Emerald)
        KeyValueRow("Colchón recomendado", Fmt.ars(weekly.bufferCents), valueColor = Sky)
        ThinDivider()
        Text(
            "Cobertura con tus billeteras",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        if (liquidSourceCount == 0) {
            InfoBanner(
                "Cargá el saldo de tus billeteras o del FCI billetera en Cartera " +
                    "para comparar la liquidez semanal con lo que tenés disponible.",
                color = Sky,
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(
                    label = "Disponible",
                    value = Fmt.compact(coverage.availableCents),
                    caption = if (liquidSourceCount == 1) {
                        "1 cuenta líquida"
                    } else {
                        "$liquidSourceCount cuentas líquidas"
                    },
                    accent = Sky,
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    label = "Semanas cubiertas",
                    value = weeksLabel,
                    caption = "de liquidez recomendada",
                    accent = coverageColor,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearBar(
                fraction = (coverage.weeksCovered / WeeklyLiquidity.WEEKS_PER_MONTH)
                    .toFloat()
                    .coerceIn(0f, 1f),
                color = coverageColor,
            )
            Spacer(Modifier.height(10.dp))
            InfoBanner(
                when {
                    coverage.coversMonth ->
                        "Tenés cubierto más de un mes de gastos con la liquidez disponible."
                    coverage.isCovered ->
                        "La semana actual está cubierta. Te alcanza para $weeksLabel semanas."
                    else ->
                        "Te faltan ${Fmt.ars(coverage.shortfallCents)} para cubrir la semana recomendada."
                },
                color = coverageColor,
            )
        }
        Spacer(Modifier.height(8.dp))
        InfoBanner(
            "Un mes promedio tiene 4,33 semanas (52 ÷ 12). Los fijos son el compromiso " +
                "recurrente prorrateado, los variables son el resto del promedio y el " +
                "recomendado suma el colchón elegido.",
            color = Sky,
        )
    }
}

@Composable
private fun TrendCard(trend: ExpenseTrend) {
    val lastPoint = trend.points.lastOrNull()
    val changeColor = when {
        trend.changeCents > 0L -> Rose
        trend.changeCents < 0L -> Emerald
        else -> Sky
    }
    val percentLabel = trend.changePercent?.let { value ->
        val sign = if (value >= 0.0) "+" else "−"
        sign + String.format(Locale.US, "%.1f%%", abs(value))
    }

    SmartCard {
        SectionHeader(
            title = "Tendencia mensual",
            subtitle = "Último mes contra el anterior",
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Último mes",
                value = Fmt.compact(trend.lastCents),
                caption = lastPoint?.let { Fmt.month(it.month) } ?: "—",
                accent = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = "Variación",
                value = percentLabel ?: Fmt.signedArs(trend.changeCents),
                caption = "vs ${Fmt.compact(trend.previousCents)}",
                accent = changeColor,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Promedio",
                value = Fmt.compact(trend.averageCents),
                caption = "${trend.points.size} meses",
                accent = Emerald,
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = "Pico",
                value = trend.peak?.let { Fmt.compact(it.totalCents) } ?: "—",
                caption = trend.peak?.let { Fmt.month(it.month) } ?: "—",
                accent = Amber,
                modifier = Modifier.weight(1f),
            )
        }
        if (trend.previousCents == 0L) {
            Spacer(Modifier.height(8.dp))
            InfoBanner(
                "El mes anterior no tenía gastos registrados: la variación porcentual " +
                    "se muestra como importe.",
                color = Sky,
            )
        }
        ThinDivider()
        KeyValueRow("Mes más alto", trend.peak?.let { "${Fmt.month(it.month)} · ${Fmt.ars(it.totalCents)}" } ?: "—")
        KeyValueRow(
            "Mes más bajo",
            trend.lowest?.let { "${Fmt.month(it.month)} · ${Fmt.ars(it.totalCents)}" } ?: "—",
        )
    }
}

@Composable
private fun RecurringCard(
    report: ExpenseReport,
    onEditExpense: (YearMonth, Long) -> Unit,
) {
    val share = if (report.averagePerMonthCents > 0L) {
        report.recurringMonthlyCents * 100.0 / report.averagePerMonthCents
    } else {
        null
    }
    SmartCard {
        SectionHeader(
            title = "Gastos recurrentes",
            subtitle = "Detectados por descripción en todo el historial",
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Compromiso mensual",
                value = Fmt.compact(report.recurringMonthlyCents),
                caption = "${report.recurring.size} recurrentes",
                accent = Amber,
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = "Del gasto mensual",
                value = Fmt.percent(share),
                caption = if (report.monthsConsidered > 1) "del promedio" else "del mes",
                accent = Emerald,
                modifier = Modifier.weight(1f),
            )
        }
        ThinDivider()
        report.recurring.forEachIndexed { index, item ->
            RecurringRow(
                item = item,
                onEdit = { onEditExpense(item.lastMonth, item.lastExpenseId) },
            )
            if (index < report.recurring.lastIndex) Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(10.dp))
        InfoBanner(
            "El compromiso mensual suma el promedio de cada gasto recurrente: los " +
                "bimestrales o trimestrales se prorratean. Tocá uno para editarlo.",
            color = Sky,
        )
    }
}

@Composable
private fun RecurringRow(
    item: RecurringExpense,
    onEdit: () -> Unit,
) {
    val accent = if (item.isVariable) Amber else Emerald
    val multiplePerMonth = item.occurrencesPerMonth >= 1.75
    val nextLabel = if (multiplePerMonth) {
        "Último ${Fmt.shortDate(item.lastDate)}"
    } else if (!item.nextExpectedDate.isBefore(LocalDate.now())) {
        "Próximo ${Fmt.shortDate(item.nextExpectedDate)}"
    } else {
        "Último ${Fmt.shortDate(item.lastDate)}"
    }
    Card(
        onClick = onEdit,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    ) {
        Column(Modifier.padding(horizontal = 11.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        item.description,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "${item.categoryLabel} · ${item.frequencyLabel} · ${item.coverageLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        Fmt.ars(item.averageCents),
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = PlexMono),
                        maxLines = 1,
                    )
                    Text(
                        if (item.isVariable) "variable" else "fijo",
                        style = MaterialTheme.typography.bodySmall,
                        color = accent,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.isMarkedRecurring) {
                    TagPill("Marcado", Emerald)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    buildString {
                        append(
                            if (multiplePerMonth) {
                                "Varios pagos por mes"
                            } else {
                                "Día habitual ${item.expectedDay}"
                            },
                        )
                        if (item.isVariable) {
                            append(" · ${Fmt.ars(item.minMonthCents)} a ${Fmt.ars(item.maxMonthCents)}")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    nextLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = Sky,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun MonthlyCard(months: List<ExpenseMonthBucket>) {
    val ordered = months.sortedBy { it.month }
    val max = ordered.maxOfOrNull { it.totalCents }?.coerceAtLeast(1L) ?: 1L
    SmartCard {
        SectionHeader(
            title = "Evolución mensual",
            subtitle = "Gasto imputado mes a mes",
        )
        Spacer(Modifier.height(10.dp))
        ordered.forEach { bucket ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Fmt.month(bucket.month),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    Fmt.ars(bucket.totalCents),
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = PlexMono),
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(4.dp))
            LinearBar(
                fraction = bucket.totalCents.toFloat() / max.toFloat(),
                color = Emerald,
                height = 6,
            )
            Text(
                "${bucket.count} movimientos",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(9.dp))
        }
    }
}

@Composable
private fun BucketCard(
    title: String,
    subtitle: String,
    buckets: List<ExpenseBucket>,
    totalCents: Long,
    color: androidx.compose.ui.graphics.Color,
) {
    SmartCard {
        SectionHeader(title = title, subtitle = subtitle)
        Spacer(Modifier.height(10.dp))
        if (buckets.isEmpty()) {
            Text(
                "Sin datos en el período.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            buckets.forEachIndexed { index, bucket ->
                BucketRow(bucket = bucket, totalCents = totalCents, color = color)
                if (index < buckets.lastIndex) Spacer(Modifier.height(9.dp))
            }
        }
    }
}

@Composable
private fun BucketRow(bucket: ExpenseBucket, totalCents: Long, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            bucket.label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            Fmt.ars(bucket.totalCents),
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = PlexMono),
            maxLines = 1,
        )
    }
    Spacer(Modifier.height(4.dp))
    LinearBar(
        fraction = (ExpenseReportEngine.sharePercent(bucket.totalCents, totalCents) / 100.0).toFloat(),
        color = color,
        height = 6,
    )
    Text(
        "${bucket.count} mov · ${Fmt.percent(bucket.shareOf(totalCents))} del total",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun TopExpensesCard(
    records: List<ExpenseRecord>,
    onEditExpense: (YearMonth, Long) -> Unit,
) {
    SmartCard {
        SectionHeader(
            title = "Mayores gastos",
            subtitle = "Tocá uno para editarlo",
        )
        Spacer(Modifier.height(8.dp))
        if (records.isEmpty()) {
            Text(
                "Sin movimientos.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            records.forEach { record ->
                Card(
                    onClick = { onEditExpense(record.month, record.expenseId) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    shape = MaterialTheme.shapes.small,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                record.description,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                buildString {
                                    append(Fmt.shortDate(record.date))
                                    append(" · ")
                                    append(record.paymentMethod.shortLabel)
                                    if (record.scope != ExpenseScope.SHARED) {
                                        append(" · ")
                                        append(record.scope.shortLabel)
                                    }
                                    record.installmentLabel?.let { append(" · ").append(it) }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            Fmt.ars(record.impactCents),
                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = PlexMono),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportCard(
    onExportCsv: () -> Unit,
    onShareSummary: () -> Unit,
) {
    SmartCard {
        SectionHeader(
            title = "Emitir reporte",
            subtitle = "CSV para Excel o resumen para compartir",
        )
        Spacer(Modifier.height(10.dp))
        Button(onClick = onExportCsv, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Exportar CSV")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onShareSummary, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Compartir resumen")
        }
        Spacer(Modifier.height(10.dp))
        InfoBanner(
            "El CSV incluye fecha, categoría, integrante, medio de pago, tarjeta, cuota, " +
                "monto del mes y notas. Usa punto y coma como separador y coma decimal: " +
                "abre directo en Excel o Google Sheets.",
            color = Sky,
        )
    }
}
