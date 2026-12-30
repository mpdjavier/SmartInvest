package com.smartinvest.ui.importer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartinvest.ui.components.InfoBanner
import com.smartinvest.ui.components.KeyValueRow
import com.smartinvest.ui.components.SectionHeader
import com.smartinvest.ui.components.SmartCard
import com.smartinvest.ui.components.TagPill
import com.smartinvest.ui.components.ThinDivider
import com.smartinvest.ui.theme.Amber
import com.smartinvest.ui.theme.Emerald
import com.smartinvest.ui.theme.Rose
import com.smartinvest.ui.theme.Sky

@Composable
fun ImportScreen(
    onOpenHoldings: () -> Unit,
    viewModel: ImportViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onFilesSelected(uris)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column {
                Text(
                    "Importar movimientos",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Subí los resúmenes de los últimos 3 meses de IEB+ y Eco Valores para generar tus tenencias, " +
                        "y los resúmenes mensuales de Galicia, Mercado Pago o Ualá para analizar tus gastos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SmartCard {
                SectionHeader(
                    title = "Archivos soportados",
                    subtitle = "Podés seleccionar varios archivos a la vez",
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "• IEB+: Resumen de Cuenta PDF (lee posición inicial, movimientos, amortizaciones, dividendos y cierre) o planilla .xlsx.\n" +
                        "• Eco Valores: Resumen de Cuenta PDF (suscripciones SSMF y rescates LRSM) o planilla .xls / .csv.\n" +
                        "• Bancos y billeteras: resumen mensual PDF de Galicia (Caja de Ahorro en Pesos), Mercado Pago (cuenta en pesos) y Ualá. " +
                        "Cargá varios meses para estadísticas consistentes, calendario de pagos y colchón de gastos fijos.\n" +
                        "• Los duplicados se filtran automáticamente.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Reemplazar cartera anterior", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Reemplaza solo los movimientos de brokers. Los resúmenes bancarios se acumulan sin duplicarse.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.replaceExisting,
                        onCheckedChange = viewModel::setReplaceExisting,
                    )
                }

                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = {
                        pickerLauncher.launch(
                            arrayOf(
                                "application/pdf",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                "application/vnd.ms-excel",
                                "text/csv",
                                "text/comma-separated-values",
                                "text/plain",
                                "*/*",
                            ),
                        )
                    },
                    enabled = !state.isLoading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (state.isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Analizando archivos…")
                    } else {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Seleccionar PDF / Excel / CSV")
                    }
                }
            }
        }

        state.error?.let { err ->
            item { InfoBanner(text = err, color = Rose) }
        }

        state.preview?.let { preview ->
            item {
                SmartCard {
                    SectionHeader(
                        title = "Vista previa",
                        subtitle = "${preview.files.size} archivo(s) analizado(s)",
                    )
                    Spacer(Modifier.height(10.dp))

                    preview.files.forEach { file ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(file.fileName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                val detail = if (file.isBankStatement) {
                                    buildString {
                                        append("${file.newBankMovements} mov. nuevos · ${file.duplicateBankMovements} duplicados")
                                        file.statementPeriod?.let { append(" · $it") }
                                    }
                                } else {
                                    "${file.newMovements} nuevos · ${file.duplicateMovements} duplicados"
                                }
                                Text(
                                    detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TagPill(text = file.sourceLabel, color = Sky)
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    ThinDivider()
                    val hasBrokerFiles = preview.newMovements.isNotEmpty() ||
                        preview.files.any { !it.isBankStatement }
                    if (hasBrokerFiles) {
                        KeyValueRow(label = "Movimientos de cartera a importar", value = "${preview.newMovements.size}", valueColor = Emerald, strong = true)
                        KeyValueRow(label = "Duplicados omitidos", value = "${preview.duplicateCount}")
                    }
                    val hasBankFiles = preview.files.any { it.isBankStatement }
                    if (hasBankFiles) {
                        KeyValueRow(label = "Movimientos bancarios a importar", value = "${preview.newBankMovements.size}", valueColor = Emerald, strong = true)
                        KeyValueRow(label = "Resúmenes bancarios nuevos", value = "${preview.newBankStatements.size}")
                        KeyValueRow(label = "Duplicados bancarios omitidos", value = "${preview.duplicateBankMovements}")
                    }
                    if (preview.affectedSymbols.isNotEmpty()) {
                        KeyValueRow(
                            label = "Especies detectadas",
                            value = preview.affectedSymbols.joinToString(", "),
                        )
                    }

                    preview.errors.forEach { err ->
                        Spacer(Modifier.height(8.dp))
                        InfoBanner(text = err, color = Rose)
                    }
                    preview.warnings.forEach { warn ->
                        Spacer(Modifier.height(8.dp))
                        InfoBanner(text = warn, color = Amber)
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = viewModel::clearPreview,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Cancelar")
                        }
                        Button(
                            onClick = viewModel::confirmImport,
                            enabled = preview.hasImportableData && !state.isLoading,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Importar")
                        }
                    }
                }
            }
        }

        state.report?.let { report ->
            item {
                SmartCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Emerald)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Importación completada",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Emerald,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    if (report.insertedCount > 0 || report.duplicateCount > 0) {
                        KeyValueRow(label = "Movimientos de cartera guardados", value = "${report.insertedCount}", valueColor = Emerald, strong = true)
                        KeyValueRow(label = "Duplicados omitidos", value = "${report.duplicateCount}")
                    }
                    if (report.bankMovementsInserted > 0 || report.bankDuplicates > 0 || report.bankStatementsSaved > 0) {
                        KeyValueRow(label = "Movimientos bancarios guardados", value = "${report.bankMovementsInserted}", valueColor = Emerald, strong = true)
                        KeyValueRow(label = "Resúmenes bancarios guardados", value = "${report.bankStatementsSaved}")
                        if (report.bankDuplicates > 0) {
                            KeyValueRow(label = "Duplicados bancarios omitidos", value = "${report.bankDuplicates}")
                        }
                    }
                    if (report.affectedSymbols.isNotEmpty()) {
                        KeyValueRow(
                            label = "Especies actualizadas",
                            value = report.affectedSymbols.joinToString(", "),
                        )
                    }
                    if (state.isSyncingQuotes) {
                        Spacer(Modifier.height(8.dp))
                        InfoBanner(text = "Actualizando cotizaciones de Rava, CAFCI y Dólar MEP…", color = Sky)
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onOpenHoldings,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Ver tenencias y planificar")
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}
