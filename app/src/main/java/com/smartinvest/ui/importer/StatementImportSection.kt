package com.smartinvest.ui.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartinvest.domain.importer.StatementFile
import com.smartinvest.domain.importer.StatementImportPreview
import com.smartinvest.domain.importer.StatementImportReport
import com.smartinvest.ui.components.InfoBanner
import com.smartinvest.ui.components.KeyValueRow
import com.smartinvest.ui.components.SectionHeader
import com.smartinvest.ui.components.SmartCard
import com.smartinvest.ui.components.TagPill
import com.smartinvest.ui.theme.Amber
import com.smartinvest.ui.theme.Emerald
import com.smartinvest.ui.theme.Rose
import com.smartinvest.ui.theme.Sky
import com.smartinvest.ui.util.Fmt

@Composable
fun StatementImportSection(
    viewModel: StatementImportViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val files = uris.mapNotNull { uri -> readStatementFile(context, uri) }
        if (files.isEmpty()) {
            viewModel.fileError("No pude abrir los archivos seleccionados.")
        } else {
            viewModel.onFilesPicked(files)
        }
    }

    SmartCard {
        SectionHeader(
            title = "Reportes de banco, billetera, bróker o tarjeta",
            subtitle = "Mercado Pago, Galicia, IEB+, Eco Valores, Visa y Mastercard",
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Podés elegir varios archivos a la vez. Se importan los gastos que " +
                "todavía no existen, los movimientos de activos y los saldos o " +
                "tenencias más nuevos, sin duplicar ni pisar datos recientes.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Las transferencias entre cuentas propias, los pagos de tarjeta, los " +
                "rendimientos y los movimientos internos se omiten. Si un reporte es " +
                "más viejo que un ajuste manual, el saldo se omite y se avisa.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                picker.launch(
                    arrayOf(
                        "application/pdf",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "text/plain",
                        "text/csv",
                        "*/*",
                    ),
                )
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.isLoading,
        ) {
            Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (state.files.isEmpty()) "Elegir reportes" else "Elegir otros reportes")
        }

        if (state.files.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            state.files.forEach { file ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TagPill(text = file.fileName, color = Sky)
                }
            }
        }

        if (state.isLoading) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    if (state.isImporting) "Importando…" else "Leyendo los reportes…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        state.error?.let { message ->
            Spacer(Modifier.height(10.dp))
            Column {
                InfoBanner(message, color = Rose)
                TextButton(onClick = viewModel::reset) { Text("Empezar de nuevo") }
            }
        }
    }

    state.preview?.let { preview ->
        StatementPreviewCard(
            preview = preview,
            canImport = state.canImport,
            isLoading = state.isLoading,
            onImport = viewModel::importNow,
        )
    }

    state.report?.let { report ->
        StatementReportCard(report = report, onReset = viewModel::reset)
    }
}

@Composable
private fun StatementPreviewCard(
    preview: StatementImportPreview,
    canImport: Boolean,
    isLoading: Boolean,
    onImport: () -> Unit,
) {
    val warnings = preview.statements.flatMap { it.warnings }.distinct()
    SmartCard {
        SectionHeader(
            title = "Vista previa de reportes",
            subtitle = "Nada se guarda hasta que confirmes",
        )
        Spacer(Modifier.height(8.dp))
        KeyValueRow("Archivos leídos", "${preview.statements.size}")
        KeyValueRow(
            "Gastos nuevos",
            "${preview.newExpenseCount} · ${Fmt.ars(preview.totalNewExpenseCents)}",
            strong = true,
        )
        KeyValueRow("Gastos ya existentes", "${preview.duplicateExpenses.size}")
        KeyValueRow(
            "Movimientos nuevos",
            "${preview.newMovementCount} · ${Fmt.ars(preview.totalNewMovementCents)}",
            strong = true,
        )
        KeyValueRow("Movimientos ya existentes", "${preview.duplicateMovements.size}")
        if (preview.unmatchedCount > 0) {
            KeyValueRow("Sin tenencia asociada", "${preview.unmatchedCount}", valueColor = Amber)
        }
        if (preview.cards.isNotEmpty()) {
            KeyValueRow(
                "Tarjetas detectadas",
                preview.cards.map { it.cardName }.distinct().joinToString(", "),
            )
        }
        if (preview.newBalanceCount > 0 || preview.skippedBalances.isNotEmpty()) {
            KeyValueRow(
                "Saldos a actualizar",
                "${preview.newBalanceCount}",
                strong = preview.newBalanceCount > 0,
            )
        }
        if (preview.newPositionCount > 0 || preview.skippedPositions.isNotEmpty()) {
            KeyValueRow(
                "Tenencias a actualizar",
                "${preview.newPositionCount}",
                strong = preview.newPositionCount > 0,
            )
        }
        if (preview.skippedBalances.isNotEmpty() || preview.skippedPositions.isNotEmpty()) {
            KeyValueRow(
                "Datos más viejos omitidos",
                "${preview.skippedBalances.size + preview.skippedPositions.size}",
                valueColor = Amber,
            )
        }
        KeyValueRow(
            "Categorías nuevas",
            preview.newCategories.ifEmpty { listOf("ninguna") }.joinToString(", "),
        )

        if (preview.unmatchedCount > 0) {
            Spacer(Modifier.height(8.dp))
            InfoBanner(
                "Se omiten ${preview.unmatchedCount} movimientos porque no encontré una " +
                    "tenencia con ese símbolo. Cargala primero en Inversiones y volvé a importar.",
                color = Amber,
            )
        }
        if (warnings.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            InfoBanner(warnings.take(4).joinToString("\n"), color = Amber)
        }
        preview.errors.forEach { error ->
            Spacer(Modifier.height(8.dp))
            InfoBanner(error, color = Rose)
        }

        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onImport,
            modifier = Modifier.fillMaxWidth(),
            enabled = canImport && !isLoading,
        ) {
            Text(
                "Importar ${preview.newExpenseCount} gastos, " +
                    "${preview.newMovementCount} movimientos y " +
                    "${preview.newBalanceCount + preview.newPositionCount} saldos/tenencias",
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Los gastos se cargan como propios para no alterar la división del hogar. " +
                "Los movimientos se agregan al historial de cada tenencia y los saldos " +
                "más nuevos se fijan con su fecha.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatementReportCard(report: StatementImportReport, onReset: () -> Unit) {
    SmartCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Emerald)
            Spacer(Modifier.width(8.dp))
            SectionHeader(
                title = "Reportes importados",
                subtitle = "Los datos nuevos ya están en SmartInvest",
            )
        }
        Spacer(Modifier.height(8.dp))
        KeyValueRow(
            "Gastos importados",
            "${report.expensesImported} · ${Fmt.ars(report.expenseTotalCents)}",
            strong = true,
        )
        KeyValueRow(
            "Movimientos importados",
            "${report.movementsImported} · ${Fmt.ars(report.movementTotalCents)}",
            strong = true,
        )
        if (report.duplicateExpensesSkipped > 0) {
            KeyValueRow("Gastos duplicados omitidos", "${report.duplicateExpensesSkipped}")
        }
        if (report.duplicateMovementsSkipped > 0) {
            KeyValueRow("Movimientos duplicados omitidos", "${report.duplicateMovementsSkipped}")
        }
        if (report.unmatchedMovementsSkipped > 0) {
            KeyValueRow("Movimientos sin tenencia", "${report.unmatchedMovementsSkipped}")
        }
        if (report.installmentsCreated > 0) {
            KeyValueRow("Cuotas generadas", "${report.installmentsCreated}")
        }
        if (report.cardsDetected.isNotEmpty()) {
            KeyValueRow("Tarjetas detectadas", report.cardsDetected.joinToString(", "))
        }
        if (report.balancesUpdated > 0 || report.balancesSkipped > 0) {
            KeyValueRow(
                "Saldos actualizados",
                "${report.balancesUpdated}" +
                    if (report.balancesSkipped > 0) " · ${report.balancesSkipped} omitidos" else "",
            )
        }
        if (report.positionsUpdated > 0 || report.positionsSkipped > 0) {
            KeyValueRow(
                "Tenencias actualizadas",
                "${report.positionsUpdated}" +
                    if (report.positionsSkipped > 0) " · ${report.positionsSkipped} omitidas" else "",
            )
        }
        KeyValueRow(
            "Categorías creadas",
            report.categoriesCreated.ifEmpty { listOf("ninguna") }.joinToString(", "),
        )
        KeyValueRow(
            "Tenencias con cambios",
            report.holdingsUpdated.ifEmpty { listOf("ninguna") }.joinToString(", "),
        )
        report.warnings.take(4).forEach { warning ->
            Spacer(Modifier.height(6.dp))
            InfoBanner(warning, color = Amber)
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = onReset, modifier = Modifier.fillMaxWidth()) {
            Text("Importar otros reportes")
        }
    }
}

private fun readStatementFile(context: Context, uri: Uri): StatementFile? {
    val name = queryDisplayName(context, uri)
    val bytes = runCatching {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    }.getOrNull() ?: return null
    return StatementFile(fileName = name, bytes = bytes)
}

private fun queryDisplayName(context: Context, uri: Uri): String =
    runCatching {
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull() ?: uri.lastPathSegment ?: "reporte"
