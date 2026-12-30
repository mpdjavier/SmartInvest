package com.smartinvest.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartinvest.domain.model.ExpenseCategory
import com.smartinvest.domain.model.ThemeMode
import com.smartinvest.domain.model.ThemeStyle
import com.smartinvest.ui.components.AmountInput
import com.smartinvest.ui.components.ChipRow
import com.smartinvest.ui.components.ConfirmDialog
import com.smartinvest.ui.components.InfoBanner
import com.smartinvest.ui.components.NumberStepper
import com.smartinvest.ui.components.SectionHeader
import com.smartinvest.ui.components.SmartCard
import com.smartinvest.ui.theme.Rose
import com.smartinvest.ui.theme.Sky
import java.util.Locale
import kotlin.math.roundToLong

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = state.settings
    var mepText by remember { mutableStateOf(settings.fallbackMepRate.toInt().toString()) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showClearBankDialog by remember { mutableStateOf(false) }

    LaunchedEffect(settings.fallbackMepRate) {
        mepText = settings.fallbackMepRate.toInt().toString()
    }

    if (showClearDialog) {
        ConfirmDialog(
            title = "Borrar movimientos",
            message = "Se eliminarán todos los movimientos importados. Los instrumentos cargados manualmente se conservan.",
            confirmLabel = "Borrar movimientos",
            onConfirm = {
                showClearDialog = false
                viewModel.clearAllMovements()
            },
            onDismiss = { showClearDialog = false },
        )
    }

    if (showClearBankDialog) {
        ConfirmDialog(
            title = "Borrar resúmenes bancarios",
            message = "Se eliminarán todos los movimientos y resúmenes bancarios importados. " +
                "Las tenencias, los instrumentos manuales y los movimientos de brokers se conservan.",
            confirmLabel = "Borrar resúmenes",
            onConfirm = {
                showClearBankDialog = false
                viewModel.clearBankData()
            },
            onDismiss = { showClearBankDialog = false },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(
                "Ajustes",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        state.message?.let { msg ->
            item { InfoBanner(text = msg, color = Sky) }
        }

        item {
            SmartCard {
                SectionHeader(title = "Apariencia")
                Spacer(Modifier.height(10.dp))
                Text("Tema", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                ChipRow(
                    options = ThemeMode.entries,
                    selected = settings.themeMode,
                    label = { it.label },
                    onSelect = viewModel::setThemeMode,
                )
                Spacer(Modifier.height(12.dp))
                Text("Estilo visual", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                ChipRow(
                    options = ThemeStyle.entries,
                    selected = settings.themeStyle,
                    label = { it.label },
                    onSelect = viewModel::setThemeStyle,
                )
            }
        }

        item {
            SmartCard {
                SectionHeader(title = "Privacidad y cotización")
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Ocultar montos", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Enmascara importes con **** en toda la app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.hideAmounts,
                        onCheckedChange = viewModel::setHideAmounts,
                    )
                }
                Spacer(Modifier.height(12.dp))
                AmountInput(
                    value = mepText,
                    onValueChange = { mepText = it },
                    label = "Dólar MEP de respaldo",
                    prefix = "$",
                    supportingText = "Se usa solo si no hay conexión con DolarAPI ni resumen importado.",
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        mepText.replace(',', '.').toDoubleOrNull()?.let(viewModel::setFallbackMep)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Guardar MEP de respaldo")
                }
            }
        }

        item {
            SmartCard {
                SectionHeader(
                    title = "Sueldo y asignación",
                    subtitle = "Porcentajes relativos dentro de cada manga",
                )
                Spacer(Modifier.height(10.dp))
                NumericSettingField(
                    label = "Carry FCI (% de la manga pesos)",
                    value = settings.salaryFciPercent.toDouble(),
                    decimals = 0,
                    suffix = "%",
                    supportingText = "Por ejemplo, ADCAP-BAL3 con rescate 24 h.",
                    onCommit = { viewModel.setSalaryFciPercent(it.toInt()) },
                )
                Spacer(Modifier.height(6.dp))
                NumericSettingField(
                    label = "Tasa fija (% de la manga pesos)",
                    value = settings.salaryLecapPercent.toDouble(),
                    decimals = 0,
                    suffix = "%",
                    supportingText = "LECAP / BONCAP, por ejemplo T15E7.",
                    onCommit = { viewModel.setSalaryLecapPercent(it.toInt()) },
                )
                Spacer(Modifier.height(6.dp))
                NumericSettingField(
                    label = "Cobertura MEP (% de la manga dólares)",
                    value = settings.salaryMepPercent.toDouble(),
                    decimals = 0,
                    suffix = "%",
                    supportingText = "Dólar MEP directo o DOLARUSA.",
                    onCommit = { viewModel.setSalaryMepPercent(it.toInt()) },
                )
                Spacer(Modifier.height(6.dp))
                NumericSettingField(
                    label = "Bono soberano (% de la manga dólares)",
                    value = settings.salaryBondPercent.toDouble(),
                    decimals = 0,
                    suffix = "%",
                    supportingText = "Resguardo / piso, por ejemplo AO27D.",
                    onCommit = { viewModel.setSalaryBondPercent(it.toInt()) },
                )
                Spacer(Modifier.height(6.dp))
                NumericSettingField(
                    label = "Reserva mensual 24/7",
                    value = settings.salaryLiquidityCents / 100.0,
                    decimals = 0,
                    suffix = "$",
                    supportingText = "0 = invertir todo el sueldo. Se descuenta antes de repartir.",
                    onCommit = { viewModel.setSalaryLiquidity((it * 100.0).roundToLong()) },
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Usar colchón de gastos fijos", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "La reserva mensual será al menos el promedio de gastos fijos importados × los meses elegidos.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.useExpenseCushion,
                        onCheckedChange = viewModel::setUseExpenseCushion,
                    )
                }
                Spacer(Modifier.height(8.dp))
                NumberStepper(
                    label = "Meses de colchón",
                    value = settings.expenseCushionMonths,
                    onChange = viewModel::setExpenseCushionMonths,
                    min = 1,
                    max = 6,
                )
                Spacer(Modifier.height(10.dp))
                FixedExpenseCategoriesPicker(
                    selected = settings.fixedExpenseCategories,
                    onToggle = viewModel::toggleFixedExpenseCategory,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Los pesos se dividen entre carry FCI y tasa fija; los dólares entre MEP y bono soberano. " +
                        "Los pesos relativos se normalizan solos dentro de cada manga.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SmartCard {
                SectionHeader(
                    title = "Semáforo de carry",
                    subtitle = "Supuestos y respaldo manual",
                )
                Spacer(Modifier.height(10.dp))
                NumericSettingField(
                    label = "Meta estratégica pesos",
                    value = settings.rebalanceTargetPesoPercent.toDouble(),
                    decimals = 0,
                    suffix = "%",
                    supportingText = "Base estructural para el estado amarillo.",
                    onCommit = { viewModel.setTargetPesoPercent(it.toInt()) },
                )
                Spacer(Modifier.height(6.dp))
                NumericSettingField(
                    label = "Meta defensiva pesos (rojo)",
                    value = settings.redTargetPesoPercent.toDouble(),
                    decimals = 0,
                    suffix = "%",
                    supportingText = "Objetivo cuando el semáforo está en rojo.",
                    onCommit = { viewModel.setRedTargetPesoPercent(it.toInt()) },
                )
                Spacer(Modifier.height(6.dp))
                NumericSettingField(
                    label = "Tolerancia de desvío",
                    value = settings.rebalanceTolerancePp,
                    decimals = 1,
                    suffix = "pp",
                    onCommit = { viewModel.setRebalanceTolerance(it) },
                )
                Spacer(Modifier.height(6.dp))
                NumericSettingField(
                    label = "Devaluación mensual esperada",
                    value = settings.monthlyDevaluationPercent,
                    decimals = 2,
                    suffix = "%",
                    supportingText = "Crawling peg mensual usado para el colchón de carry.",
                    onCommit = { viewModel.setMonthlyDevaluation(it) },
                )
                Spacer(Modifier.height(6.dp))
                NumericSettingField(
                    label = "TNA de referencia pesos",
                    value = settings.pesoReferenceTnaPercent,
                    decimals = 2,
                    suffix = "%",
                    supportingText = "0 = promedio ponderado de la TNA de tus tenencias en pesos (últimos 7 días).",
                    onCommit = { viewModel.setPesoReferenceTna(it) },
                )
                Spacer(Modifier.height(6.dp))
                NumericSettingField(
                    label = "Riesgo país (respaldo manual)",
                    value = settings.countryRiskPoints.toDouble(),
                    decimals = 0,
                    suffix = "pts",
                    supportingText = "Se usa si ArgentinaDatos no responde. Arriba de 800 limita el semáforo a amarillo.",
                    onCommit = { viewModel.setCountryRiskPoints(it.toInt()) },
                )
                Spacer(Modifier.height(6.dp))
                NumericSettingField(
                    label = "Variación 30 días del riesgo país",
                    value = settings.countryRisk30dChange.toDouble(),
                    decimals = 0,
                    allowNegative = true,
                    suffix = "pts",
                    supportingText = "Suba mayor a +150 activa +10; se apaga por debajo de +75.",
                    onCommit = { viewModel.setCountryRisk30dChange(it.toInt()) },
                )
                Spacer(Modifier.height(6.dp))
                NumericSettingField(
                    label = "Brecha MEP de hace 14 días",
                    value = settings.previousFxGapPercent,
                    decimals = 2,
                    allowNegative = true,
                    suffix = "%",
                    supportingText = "Usá -1 si no tenés el dato. Se usa solo si ArgentinaDatos no trae historial.",
                    onCommit = { viewModel.setPreviousFxGap(it) },
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Calendario electoral", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Techo verde en pesos: 70% → 65% → 60% según el calendario 2027.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.electoralCalendarEnabled,
                        onCheckedChange = viewModel::setElectoralCalendarEnabled,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Guardarraíl de liquidez", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Solo el sobrepeso en pesos debe estar en instrumentos cortos o T+0/T+1.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.liquidityGuardrailEnabled,
                        onCheckedChange = viewModel::setLiquidityGuardrailEnabled,
                    )
                }
                Spacer(Modifier.height(6.dp))
                NumericSettingField(
                    label = "Meses máximos del guardarraíl",
                    value = settings.liquidityGuardrailMaxMonths.toDouble(),
                    decimals = 0,
                    suffix = "meses",
                    onCommit = { viewModel.setLiquidityGuardrailMonths(it.toInt()) },
                )
            }
        }

        item {
            SmartCard {
                SectionHeader(title = "Datos y cotizaciones")
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = viewModel::syncNow,
                    enabled = !state.isSyncing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (state.isSyncing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Sincronizando…")
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Sincronizar Rava / CAFCI / MEP")
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showClearDialog = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Rose),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Borrar todos los movimientos")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showClearBankDialog = true },
                    enabled = state.bankMovementCount > 0 || state.bankStatementCount > 0,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Rose),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (state.bankStatementCount > 0) {
                            "Borrar resúmenes bancarios (${state.bankMovementCount} mov.)"
                        } else {
                            "Borrar resúmenes bancarios"
                        },
                    )
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FixedExpenseCategoriesPicker(
    selected: Set<ExpenseCategory>,
    onToggle: (ExpenseCategory) -> Unit,
) {
    Column {
        Text(
            "Categorías de gastos fijos",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ExpenseCategory.fixedCandidates.forEach { category ->
                FilterChip(
                    selected = category in selected,
                    onClick = { onToggle(category) },
                    label = { Text(category.label) },
                )
            }
        }
        Text(
            "Se usan para el promedio mensual, el calendario y el colchón del sueldo. " +
                "Inversiones, transferencias propias, reintegros e ingresos quedan excluidos.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NumericSettingField(
    label: String,
    value: Double,
    decimals: Int,
    onCommit: (Double) -> Unit,
    modifier: Modifier = Modifier,
    suffix: String? = null,
    supportingText: String? = null,
    allowNegative: Boolean = false,
) {
    val formatted = remember(value, decimals) {
        String.format(Locale.US, "%.${decimals}f", value)
    }
    var text by remember(value, decimals) { mutableStateOf(formatted) }
    val pattern = remember(allowNegative) {
        if (allowNegative) Regex("""^-?\d*[.,]?\d*$""") else Regex("""^\d*[.,]?\d*$""")
    }
    OutlinedTextField(
        value = text,
        onValueChange = { input ->
            if (input.isEmpty() || pattern.matches(input)) {
                text = input
            }
        },
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        suffix = suffix?.let { unit -> { Text(unit) } },
        supportingText = supportingText?.let { hint -> { Text(hint) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimals == 0) KeyboardType.Number else KeyboardType.Decimal,
        ),
        trailingIcon = {
            TextButton(
                enabled = text != formatted,
                onClick = {
                    text.replace(',', '.').toDoubleOrNull()?.let(onCommit)
                },
            ) {
                Text("OK")
            }
        },
    )
}
