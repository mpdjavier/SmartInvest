package com.smartinvest.ui.household

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartinvest.domain.engine.HouseholdDebtExporter
import com.smartinvest.domain.model.CreditCard
import com.smartinvest.domain.model.ExpenseScope
import com.smartinvest.domain.model.HouseholdMember
import com.smartinvest.domain.model.HouseholdSummary
import com.smartinvest.domain.model.MemberSettlement
import com.smartinvest.domain.model.MonthlyExpenseItem
import com.smartinvest.domain.model.RegisteredSettlement
import com.smartinvest.domain.model.SettlementTransfer
import com.smartinvest.ui.components.AmountInput
import com.smartinvest.ui.components.ConfirmDialog
import com.smartinvest.ui.components.EmptyState
import com.smartinvest.ui.components.InfoBanner
import com.smartinvest.ui.components.LinearBar
import com.smartinvest.ui.components.MonthSelector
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
import com.smartinvest.ui.util.colorFromHex
import java.time.YearMonth

@Composable
fun HouseholdScreen(
    onNewExpense: (YearMonth) -> Unit,
    onEditExpense: (YearMonth, Long) -> Unit = { _, _ -> },
    onOpenSettings: () -> Unit,
    onOpenPaymentAgenda: () -> Unit = {},
    onOpenPaymentCalendar: () -> Unit = {},
    onOpenExpenseSearch: () -> Unit = {},
    onOpenExpenseReport: () -> Unit = {},
    onOpenImport: () -> Unit = {},
    viewModel: HouseholdViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var pendingExpense by remember { mutableStateOf<MonthlyExpenseItem?>(null) }
    var settlementDialogTransfer by remember { mutableStateOf<SettlementTransfer?>(null) }
    var settlementDialogPartial by remember { mutableStateOf(false) }
    var showSettlementDialog by remember { mutableStateOf(false) }

    val members = state.members.associateBy { it.id }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            MonthSelector(
                label = Fmt.month(state.month),
                onPrevious = viewModel::previousMonth,
                onNext = viewModel::nextMonth,
            )
        }

        if (state.month != YearMonth.now()) {
            item {
                TextButton(onClick = viewModel::goToCurrentMonth) {
                    Text("Volver al mes actual")
                }
            }
        }

        state.message?.let { message ->
            item {
                Column {
                    InfoBanner(message, color = Sky)
                    TextButton(onClick = viewModel::clearMessage) { Text("Cerrar") }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = { onNewExpense(state.month) },
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Nuevo gasto", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = onOpenImport,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Importar reportes", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = onOpenPaymentAgenda,
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    ) {
                        Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Vencimientos", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onOpenExpenseSearch,
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Historial / CSV", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        state.summary?.let { summary ->
            item {
                SettlementCard(
                    summary = summary,
                    month = state.month,
                    onOpenSettleDialog = { transfer, partial ->
                        settlementDialogTransfer = transfer
                        settlementDialogPartial = partial
                        showSettlementDialog = true
                    },
                    onReopenSettlement = viewModel::reopenSettlement,
                )
            }
            item {
                DebtBreakdownCard(
                    summary = summary,
                    month = state.month,
                    expenses = state.expenses,
                    members = state.members,
                )
            }
        }

        item {
            val pendingCount = state.expenses.count { it.pendingClose }
            SectionHeader(
                title = "Gastos del mes",
                subtitle = if (pendingCount > 0) {
                    "${state.expenses.size} movimientos · $pendingCount por cerrar"
                } else {
                    "${state.expenses.size} movimientos imputados"
                },
            )
        }

        if (state.expenses.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                    title = "Sin gastos compartidos",
                    message = "Registrá supermercado, servicios, auto o cualquier gasto del hogar. " +
                        "Las compras con tarjeta se imputan por cuota.",
                )
            }
        } else {
            item {
                ExpenseTable(
                    expenses = state.expenses,
                    onTogglePaid = { expense, paid ->
                        expense.installmentId?.let { viewModel.setInstallmentPaid(it, paid) }
                    },
                    onEdit = { expense -> onEditExpense(state.month, expense.expenseId) },
                    onDelete = { expense -> pendingExpense = expense },
                )
            }
        }

        item {
            ThinDivider()
        }

        item {
            CardsCard(cards = state.cards, onOpenSettings = onOpenSettings)
        }
    }

    pendingExpense?.let { expense ->
        ConfirmDialog(
            title = "Eliminar gasto",
            message = if (expense.isInstallment) {
                "Se eliminará la compra completa y todas sus cuotas. Esta acción no se puede deshacer."
            } else {
                "Se eliminará \"${expense.description}\". Esta acción no se puede deshacer."
            },
            onConfirm = {
                viewModel.deleteExpense(expense.expenseId)
                pendingExpense = null
            },
            onDismiss = { pendingExpense = null },
        )
    }

    if (showSettlementDialog) {
        val dialogTransfer = settlementDialogTransfer
        if (dialogTransfer != null) {
            SettlementDialog(
                transfer = dialogTransfer,
                startAsPartial = settlementDialogPartial,
                onConfirm = { amountText, note ->
                    viewModel.registerSettlement(
                        transfer = dialogTransfer,
                        amountText = amountText,
                        note = note,
                    )
                    showSettlementDialog = false
                },
                onDismiss = { showSettlementDialog = false },
            )
        }
    }
}

@Composable
private fun SettlementCard(
    summary: HouseholdSummary,
    month: YearMonth,
    onOpenSettleDialog: (SettlementTransfer?, Boolean) -> Unit,
    onReopenSettlement: (Long) -> Unit,
) {
    SmartCard {
        val (pillText, pillColor) = when {
            summary.mainTransfer != null -> "Deuda pendiente" to Amber
            summary.hasActivity -> "Sin deuda" to Emerald
            else -> "Sin movimientos" to Sky
        }
        SectionHeader(
            title = "Deuda acumulada",
            subtitle = "Aportes netos históricos ${Fmt.ars(summary.totalNetContributionsCents)}",
            action = { TagPill(pillText, pillColor) },
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Gasto histórico",
                value = Fmt.compact(summary.totalSpendCents),
                caption = "Directo ${Fmt.ars(summary.directSpendCents)}",
                accent = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = "Objetivo iguales",
                value = Fmt.compact(summary.fairShareCents),
                caption = "por integrante",
                accent = Emerald,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        if (summary.ownSpendCents > 0L || summary.otherSpendCents > 0L) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(
                    label = "Gastos propios",
                    value = Fmt.compact(summary.ownSpendCents),
                    caption = "no se reparten",
                    accent = Sky,
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    label = "Otra parte",
                    value = Fmt.compact(summary.otherSpendCents),
                    caption = "personal, en efectivo",
                    accent = Amber,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Los gastos propios y de la otra parte quedan fuera del total compartido, " +
                    "del objetivo igualitario y de las transferencias.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (summary.pendingCloseCents > 0L) {
            Spacer(Modifier.height(10.dp))
            InfoBanner(
                "Hay ${Fmt.ars(summary.pendingCloseCents)} en compras con tarjeta que todavía no cerraron. " +
                    "Se suman a la deuda acumulada recién después de la fecha de cierre.",
                color = Amber,
            )
        }
        Spacer(Modifier.height(14.dp))
        val transfer = summary.mainTransfer
        val alreadyPaid = summary.settlements
            .filter { !it.isClosingMarker && it.amountCents > 0L }
            .sumOf { it.amountCents }
        if (transfer != null) {
            val prefix = if (alreadyPaid > 0L) {
                "Pagos registrados ${Fmt.ars(alreadyPaid)}. Queda pendiente: "
            } else {
                ""
            }
            InfoBanner(
                "${prefix}${transfer.fromName} debe transferir ${Fmt.ars(transfer.amountCents)} a " +
                    "${transfer.toName} para igualar los aportes históricos.",
                color = Amber,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { onOpenSettleDialog(transfer, true) },
                    modifier = Modifier.weight(1f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                ) {
                    Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pago parcial", maxLines = 1, softWrap = false)
                }
                Button(
                    onClick = { onOpenSettleDialog(transfer, false) },
                    modifier = Modifier.weight(1f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Saldar total", maxLines = 1, softWrap = false)
                }
            }
        } else if (summary.hasActivity) {
            val paidDetail = if (alreadyPaid > 0L) {
                " Pagos registrados: ${Fmt.ars(alreadyPaid)}."
            } else {
                ""
            }
            InfoBanner(
                "Sin deuda acumulada. Los aportes históricos están equilibrados.$paidDetail",
                color = Emerald,
            )
        } else {
            InfoBanner("Sin movimientos compartidos todavía.", color = Sky)
        }

        val monthSettlements = summary.settlements.filter { it.month == month }
        if (monthSettlements.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Pagos registrados en ${Fmt.month(month)}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            monthSettlements.forEach { record ->
                RegisteredSettlementRow(
                    record = record,
                    isPartial = summary.mainTransfer != null,
                    onReopen = { onReopenSettlement(record.id) },
                )
            }
        }
        if (summary.members.isNotEmpty()) {
            ThinDivider()
            Text(
                "Aportes netos acumulados por integrante",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val maxNet = summary.members.maxOfOrNull { it.netContributionCents }?.coerceAtLeast(1) ?: 1
            summary.members.forEach { member ->
                SettlementMemberRow(member, maxNet)
            }
        }
    }
}

@Composable
private fun DebtBreakdownCard(
    summary: HouseholdSummary,
    month: YearMonth,
    expenses: List<MonthlyExpenseItem>,
    members: List<HouseholdMember>,
) {
    val context = LocalContext.current
    var showDetail by remember { mutableStateOf(false) }
    val shareText = remember(summary, month, expenses, members) {
        HouseholdDebtExporter.shareText(
            summary = summary,
            expenses = expenses,
            members = members,
            detailMonth = month,
        )
    }

    SmartCard {
        SectionHeader(
            title = "Desglose de deuda",
            subtitle = "Deuda acumulada lista para compartir con la otra parte",
            action = {
                TagPill(
                    text = if (summary.transfers.isNotEmpty()) "Pendiente" else "Sin deuda",
                    color = if (summary.transfers.isNotEmpty()) Amber else Emerald,
                )
            },
        )
        Spacer(Modifier.height(12.dp))
        val mainTransfer = summary.mainTransfer
        if (mainTransfer != null) {
            InfoBanner(
                "${mainTransfer.fromName} → ${mainTransfer.toName} · " +
                    Fmt.ars(mainTransfer.amountCents),
                color = Amber,
            )
        } else {
            InfoBanner("No hay deuda acumulada pendiente.", color = Emerald)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Objetivo igualitario histórico ${Fmt.ars(summary.fairShareCents)} por integrante · " +
                "aportes netos ${Fmt.ars(summary.totalNetContributionsCents)}.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { showDetail = true },
                modifier = Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ReceiptLong,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text("Ver detalle", maxLines = 1, softWrap = false)
            }
            Button(
                onClick = {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Deuda acumulada · SmartInvest")
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    context.startActivity(Intent.createChooser(intent, "Compartir desglose"))
                },
                modifier = Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Compartir", maxLines = 1, softWrap = false)
            }
        }
    }

    if (showDetail) {
        AlertDialog(
            onDismissRequest = { showDetail = false },
            title = { Text("Deuda acumulada") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        shareText,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = PlexMono),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showDetail = false }) {
                    Text("Cerrar")
                }
            },
        )
    }
}

@Composable
private fun RegisteredSettlementRow(
    record: RegisteredSettlement,
    isPartial: Boolean = false,
    onReopen: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Emerald, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (record.isClosingMarker) {
                    record.label
                } else {
                    "${record.label} · ${Fmt.ars(record.amountCents)}"
                },
                style = MaterialTheme.typography.titleSmall,
            )
            val detail = buildString {
                append(Fmt.longDate(record.date))
                if (record.note.isNotBlank()) {
                    append(" · ")
                    append(record.note)
                }
            }
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onReopen) {
            Text(if (isPartial) "Anular" else "Reabrir", color = Rose)
        }
    }
}

@Composable
private fun SettlementDialog(
    transfer: SettlementTransfer,
    startAsPartial: Boolean = false,
    onConfirm: (amountText: String, note: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val formatCents = { cents: Long ->
        String.format(java.util.Locale.forLanguageTag("es-AR"), "%.2f", cents / 100.0)
    }
    val defaultAmount = remember(transfer, startAsPartial) {
        if (startAsPartial) "" else formatCents(transfer.amountCents)
    }
    var amountText by remember(transfer, startAsPartial) { mutableStateOf(defaultAmount) }
    var note by remember(transfer, startAsPartial) {
        mutableStateOf(if (startAsPartial) "Pago parcial" else "")
    }

    val typedCents = remember(amountText) {
        com.smartinvest.core.money.MoneyParser.parseToCents(amountText) ?: 0L
    }
    val remainingAfterPayment = (transfer.amountCents - typedCents).coerceAtLeast(0L)
    val isPartialPayment = typedCents > 0L && typedCents < transfer.amountCents

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (startAsPartial || isPartialPayment) {
                    "Transferencia parcial"
                } else {
                    "Saldar deuda acumulada"
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "${transfer.fromName} le transfiere a ${transfer.toName}. " +
                        "Deuda acumulada pendiente: ${Fmt.ars(transfer.amountCents)}.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                com.smartinvest.ui.components.ChipRow(
                    options = listOf(25, 50, 75, 100),
                    selected = when (typedCents) {
                        (transfer.amountCents * 25) / 100 -> 25
                        (transfer.amountCents * 50) / 100 -> 50
                        (transfer.amountCents * 75) / 100 -> 75
                        transfer.amountCents -> 100
                        else -> 0
                    },
                    label = { pct -> if (pct == 100) "Total (100%)" else "$pct%" },
                    onSelect = { pct ->
                        val targetCents = if (pct == 100) {
                            transfer.amountCents
                        } else {
                            (transfer.amountCents * pct) / 100
                        }
                        amountText = formatCents(targetCents)
                    },
                )
                AmountInput(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = "Monto a transferir",
                )
                if (typedCents > 0L) {
                    InfoBanner(
                        if (isPartialPayment) {
                            "Se descuentan ${Fmt.ars(typedCents)} de la deuda acumulada. " +
                                "Quedará un saldo pendiente de ${Fmt.ars(remainingAfterPayment)}."
                        } else {
                            "Cubre el total pendiente (${Fmt.ars(transfer.amountCents)}). " +
                                "La deuda acumulada quedará en cero."
                        },
                        color = if (isPartialPayment) Amber else Emerald,
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Nota (opcional)") },
                    placeholder = { Text("Transferencia Mercado Pago / efectivo") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(amountText, note) },
                enabled = typedCents > 0L,
            ) {
                Text(if (isPartialPayment) "Registrar pago" else "Saldar total")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        },
    )
}

@Composable
private fun SettlementMemberRow(member: MemberSettlement, maxNet: Long) {
    val color = colorFromHex(member.colorHex, Emerald)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(7.dp))
        Text(member.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                Fmt.ars(member.netContributionCents),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
            )
            Text(
                when {
                    member.differenceCents < 0 -> "Debe transferir ${Fmt.ars(-member.differenceCents)}"
                    member.differenceCents > 0 -> "Debe recibir ${Fmt.ars(member.differenceCents)}"
                    member.settledAdjustmentCents != 0L -> "Saldo saldado"
                    else -> "En equilibrio"
                },
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    member.differenceCents < 0 -> Rose
                    member.differenceCents > 0 -> Emerald
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
    Spacer(Modifier.height(5.dp))
    LinearBar(
        fraction = (member.netContributionCents.toFloat() / maxNet.toFloat()).coerceIn(0f, 1f),
        color = color,
        height = 5,
    )
}

@Composable
private fun ExpenseTable(
    expenses: List<MonthlyExpenseItem>,
    onTogglePaid: (MonthlyExpenseItem, Boolean) -> Unit,
    onEdit: (MonthlyExpenseItem) -> Unit,
    onDelete: (MonthlyExpenseItem) -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
        ),
    ) {
        Column(Modifier.fillMaxWidth()) {
            ExpenseTableHeader()
            expenses.forEachIndexed { index, expense ->
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    )
                }
                ExpenseRow(
                    expense = expense,
                    onTogglePaid = { paid -> onTogglePaid(expense, paid) },
                    onEdit = { onEdit(expense) },
                    onDelete = { onDelete(expense) },
                )
            }
        }
    }
}

@Composable
private fun ExpenseTableHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .padding(start = 12.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "FECHA",
            modifier = Modifier.width(56.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Spacer(Modifier.width(24.dp))
        Text(
            "CONCEPTO",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            "MONTO",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 1,
        )
        Spacer(Modifier.width(32.dp))
    }
}

@Composable
private fun ExpenseRow(
    expense: MonthlyExpenseItem,
    onTogglePaid: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val shared = expense.scope == ExpenseScope.SHARED
    val note = buildList {
        when (expense.scope) {
            ExpenseScope.OWN -> add("Propio")
            ExpenseScope.OTHER -> add("Otra parte")
            ExpenseScope.SHARED -> Unit
        }
        if (expense.isInstallment) add(expense.installmentLabel ?: "Cuota")
        if (expense.pendingClose) add("Pendiente de cierre")
        if (expense.isStatementPayment) add("Pago de resumen")
    }.joinToString(" · ")
    val noteColor = when {
        expense.pendingClose || expense.isInstallment -> Amber
        expense.isStatementPayment || expense.scope == ExpenseScope.OWN -> Sky
        expense.scope == ExpenseScope.OTHER -> Amber
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(start = 12.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            Fmt.shortDate(expense.date),
            modifier = Modifier.width(56.dp),
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = PlexMono),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Box(
            modifier = Modifier.width(24.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Icon(
                imageVector = if (shared) {
                    Icons.Rounded.CheckCircle
                } else {
                    Icons.Rounded.RadioButtonUnchecked
                },
                contentDescription = if (shared) "Compartido" else "No compartido",
                tint = if (shared) {
                    Emerald
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                },
                modifier = Modifier.size(18.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                expense.description,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (note.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        note,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.labelSmall,
                        color = noteColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (expense.isInstallment) {
                        Spacer(Modifier.width(6.dp))
                        InstallmentPaidAction(
                            paid = expense.installmentPaid == true,
                            onToggle = onTogglePaid,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            Fmt.ars(expense.monthlyCents),
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = PlexMono),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
        )
        IconButton(
            onClick = onDelete,
            modifier = Modifier.size(32.dp),
        ) {
            Icon(
                Icons.Rounded.DeleteOutline,
                contentDescription = "Eliminar",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun InstallmentPaidAction(paid: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .clickable { onToggle(!paid) }
            .padding(horizontal = 5.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (paid) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
            contentDescription = null,
            tint = if (paid) Emerald else Amber,
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.width(3.dp))
        Text(
            if (paid) "Pagada" else "Pagar",
            style = MaterialTheme.typography.labelSmall,
            color = if (paid) Emerald else Amber,
            maxLines = 1,
        )
    }
}

@Composable
private fun CardsCard(cards: List<CreditCard>, onOpenSettings: () -> Unit) {
    SmartCard {
        SectionHeader(
            title = "Tarjetas y cierres",
            subtitle = "Configuración manual de cierre y vencimiento",
            actionLabel = "Gestionar",
            onAction = onOpenSettings,
        )
        Spacer(Modifier.height(8.dp))
        if (cards.isEmpty()) {
            Text(
                "Todavía no cargaste tarjetas. Cargalas en Ajustes para calcular la primera cuota según el cierre.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            cards.forEach { card ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(colorFromHex(card.colorHex, Amber).copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.CreditCard,
                            contentDescription = null,
                            tint = colorFromHex(card.colorHex, Amber),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text(card.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${card.issuer.ifBlank { card.brand }} · ${card.cycleLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TagPill(if (card.isActive) "Activa" else "Inactiva", if (card.isActive) Emerald else Rose)
                }
            }
        }
    }
}
