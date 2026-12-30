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
                    "Subí los resúmenes de los últimos 3 meses de IEB+ y Eco Valores para generar tus tenencias automáticamente.",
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
                            "Activalo si estás cargando una nueva ventana de 3 meses completa.",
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
                                Text(
                                    "${file.newMovements} nuevos · ${file.duplicateMovements} duplicados",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TagPill(text = file.sourceLabel, color = Sky)
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    ThinDivider()
                    KeyValueRow(label = "Movimientos a importar", value = "${preview.newMovements.size}", valueColor = Emerald, strong = true)
                    KeyValueRow(label = "Duplicados omitidos", value = "${preview.duplicateCount}")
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
                    KeyValueRow(label = "Movimientos guardados", value = "${report.insertedCount}", valueColor = Emerald, strong = true)
                    KeyValueRow(label = "Duplicados omitidos", value = "${report.duplicateCount}")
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
                        Text("Ver mis tenencias")
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}
