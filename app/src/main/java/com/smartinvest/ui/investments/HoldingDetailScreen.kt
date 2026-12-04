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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartinvest.core.money.MoneyParser
import com.smartinvest.core.time.DateUtils
import com.smartinvest.domain.engine.BrokerMovementImporter
import com.smartinvest.domain.engine.DollarOpportunityCostEngine
import com.smartinvest.domain.engine.OfficialDollarComparison
import com.smartinvest.domain.engine.OfficialDollarMovement
import com.smartinvest.domain.engine.PortfolioReconciliationEngine
import com.smartinvest.domain.model.AssetType
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.Holding
import com.smartinvest.domain.model.HoldingMovement
import com.smartinvest.domain.model.HoldingMovementType
import com.smartinvest.domain.model.OfficialDollarPoint
import com.smartinvest.domain.repository.InvestmentRepository
import com.smartinvest.ui.components.AmountInput
import com.smartinvest.ui.components.ConfirmDialog
import com.smartinvest.ui.components.EmptyState
import com.smartinvest.ui.components.HeroAmountText
import com.smartinvest.ui.components.InfoBanner
import com.smartinvest.ui.components.KeyValueRow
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
import com.smartinvest.ui.theme.Violet
import com.smartinvest.ui.util.Fmt
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs

data class HoldingDetailUiState(
    val holding: Holding? = null,
    val movements: List<HoldingMovement> = emptyList(),
    val dollarComparison: OfficialDollarComparison? = null,
    val dollarLoading: Boolean = false,
    val dollarError: String? = null,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val savedTick: Long = 0L,
) {
    val totalIncomeCents: Long
        get() = movements.filter { it.isIncome }.sumOf { it.amountCents }
    val totalExpenseCents: Long
        get() = movements.filterNot { it.isIncome }.sumOf { it.amountCents }
    val netCents: Long get() = totalIncomeCents - totalExpenseCents
}

@HiltViewModel
class HoldingDetailViewModel @Inject constructor(
    private val investments: InvestmentRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val holdingId: Long = savedStateHandle.get<String>("holdingId")?.toLongOrNull() ?: 0L

    private val working = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)
    private val error = MutableStateFlow<String?>(null)
    private val savedTick = MutableStateFlow(0L)
    private val dollarSeries = MutableStateFlow(DollarSeriesState())

    private data class DollarSeriesState(
        val points: List<OfficialDollarPoint> = emptyList(),
        val isLoading: Boolean = false,
        val error: String? = null,
    )

    private data class DetailData(
        val holding: Holding?,
        val movements: List<HoldingMovement>,
        val dollarComparison: OfficialDollarComparison?,
        val dollarLoading: Boolean,
        val dollarError: String?,
    )

    init {
        loadOfficialDollarHistory()
    }

    private val data = combine(
        investments.observeHoldings(),
        investments.observeHoldingMovements(holdingId),
        investments.observeFxRates(),
        investments.observeAllQuotes(),
        dollarSeries,
    ) { holdings, movements, fxRates, allQuotes, dollar ->
        val rawHolding = holdings.firstOrNull { it.id == holdingId }
        val holding = rawHolding?.let { h ->
            if (h.autoCompoundDaily && h.marketKey.isBlank()) {
                h.copy(
                    currentValueCents = com.smartinvest.domain.engine.PortfolioValuationEngine.autoCompoundedValueCents(
                        holding = h,
                        asOf = DateUtils.today(),
                    ),
                )
            } else {
                h
            }
        }
        val seriesFx = dollar.points.lastOrNull()?.sell?.takeIf { it > 0.0 }
        val liveFx = fxRates
            .firstOrNull { it.house.equals("oficial", ignoreCase = true) }
            ?.sell
            ?.takeIf { it > 0.0 }
        val seriesIsToday = dollar.points.lastOrNull()?.date == DateUtils.today()
        val currentFx = when {
            seriesIsToday && seriesFx != null -> seriesFx
            liveFx != null -> liveFx
            else -> seriesFx ?: 0.0
        }
        val comparison = holding?.let { asset ->
            val assetQuotes = if (asset.marketKey.isNotBlank()) {
                allQuotes.filter { it.marketKey == asset.marketKey }
            } else {
                emptyList()
            }
            DollarOpportunityCostEngine.compare(
                movements = movements,
                currentValueCents = asset.currentValueCents,
                currency = asset.currency,
                series = dollar.points,
                currentFx = currentFx,
                quotes = assetQuotes,
            )
        }
        DetailData(
            holding = holding,
            movements = movements,
            dollarComparison = comparison,
            dollarLoading = dollar.isLoading,
            dollarError = dollar.error,
        )
    }

    val uiState = combine(data, working, message, error, savedTick) { detail, isWorking, msg, err, tick ->
        HoldingDetailUiState(
            holding = detail.holding,
            movements = detail.movements,
            dollarComparison = detail.dollarComparison,
            dollarLoading = detail.dollarLoading,
            dollarError = detail.dollarError,
            isLoading = false,
            isSaving = isWorking,
            message = msg,
            error = err,
            savedTick = tick,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HoldingDetailUiState())

    fun retryOfficialDollarHistory() {
        if (dollarSeries.value.isLoading) return
        loadOfficialDollarHistory()
    }

    private fun loadOfficialDollarHistory() {
        viewModelScope.launch {
            dollarSeries.update { it.copy(isLoading = true, error = null) }
            investments.officialDollarHistory()
                .onSuccess { points ->
                    dollarSeries.value = DollarSeriesState(points = points)
                }
                .onFailure { err ->
                    dollarSeries.update {
                        it.copy(
                            isLoading = false,
                            error = err.message ?: "No se pudo obtener la serie del dólar oficial",
                        )
                    }
                }
        }
    }

    fun addMovement(type: HoldingMovementType, amountText: String, date: LocalDate, note: String) {
        if (working.value) return
        val amountCents = MoneyParser.parseToCents(amountText)
        if (amountCents == null || amountCents <= 0L) {
            error.value = "Ingresá un monto válido para el ${type.label.lowercase()}"
            return
        }
        viewModelScope.launch {
            working.value = true
            error.value = null
            message.value = null
            runCatching {
                investments.addHoldingMovement(
                    holdingId = holdingId,
                    type = type,
                    amountCents = amountCents,
                    date = date,
                    note = note,
                )
            }.onSuccess {
                savedTick.value = System.currentTimeMillis()
                message.value = "${type.label} registrado · valuación actualizada."
            }.onFailure { err ->
                error.value = err.message ?: "No se pudo registrar el movimiento"
            }
            working.value = false
        }
    }

    fun deleteMovement(id: Long) {
        if (working.value) return
        viewModelScope.launch {
            working.value = true
            error.value = null
            message.value = null
            runCatching { investments.deleteHoldingMovement(id) }
                .onSuccess { message.value = "Movimiento eliminado · valuación revertida." }
                .onFailure { err -> error.value = err.message ?: "No se pudo eliminar el movimiento" }
            working.value = false
        }
    }

    fun clearMessage() {
        message.value = null
    }

    fun clearError() {
        error.value = null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HoldingDetailScreen(
    onEditHolding: (Long) -> Unit,
    viewModel: HoldingDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val holding = state.holding
    var dialogType by remember { mutableStateOf<HoldingMovementType?>(null) }
    var pendingDelete by remember { mutableStateOf<HoldingMovement?>(null) }

    LaunchedEffect(state.savedTick) {
        if (state.savedTick > 0L) dialogType = null
    }

    val currency = holding?.currency ?: CurrencyCode.ARS
    val money = { cents: Long ->
        if (currency == CurrencyCode.USD) Fmt.usd(cents) else Fmt.ars(cents)
    }
    val signedMoney = { cents: Long ->
        if (currency == CurrencyCode.USD) Fmt.signedUsd(cents) else Fmt.signedArs(cents)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (state.isLoading) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(color = Emerald, modifier = Modifier.size(24.dp))
                }
            }
            return@LazyColumn
        }

        if (holding == null) {
            item {
                EmptyState(
                    icon = Icons.AutoMirrored.Rounded.TrendingUp,
                    title = "Activo no encontrado",
                    message = "Puede que se haya eliminado desde otra pantalla.",
                )
            }
            return@LazyColumn
        }

        item {
            SmartCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                PortfolioReconciliationEngine.displayLabel(holding),
                                style = MaterialTheme.typography.titleLarge.copy(fontFamily = PlexMono),
                            )
                            Spacer(Modifier.width(8.dp))
                            TagPill(holding.assetType.label, assetColor(holding.assetType))
                            if (holding.isWallet) {
                                Spacer(Modifier.width(6.dp))
                                TagPill("Billetera T+0", Emerald)
                            }
                        }
                        Text(
                            holding.name.ifBlank { holding.assetType.label },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { onEditHolding(holding.id) }) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Editar activo", tint = Emerald)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (holding.isWallet) "SALDO DISPONIBLE" else "VALUACIÓN ACTUAL",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HeroAmountText(money(holding.currentValueCents))
                Text(
                    holding.currency.label + " · " + if (holding.isTracked) holding.source.label else "Manual",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                if (holding.isWallet) {
                    Text(
                        "Cuenta transaccional de liquidez diaria. Los pagos y egresos descuentan el saldo " +
                            "sin generar costo de inversión ni ganancia/pérdida no realizada.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile(
                            label = "Costo",
                            value = money(holding.costCents),
                            accent = Sky,
                            modifier = Modifier.weight(1f),
                        )
                        val gain = holding.currentValueCents - holding.costCents
                        StatTile(
                            label = "Ganancia no realizada",
                            value = signedMoney(gain),
                            accent = if (gain >= 0) Emerald else Rose,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (holding.quantity > 0.0) {
                    ThinDivider()
                    KeyValueRow(
                        "Cantidad / cuotapartes",
                        String.format(java.util.Locale.forLanguageTag("es-AR"), "%.2f", holding.quantity),
                    )
                }
                holding.tnaPercent?.takeIf { it > 0.0 }?.let { tna ->
                    val capCents = PortfolioReconciliationEngine.remuneratedCapCents(holding)
                    val capSuffix = if (capCents > 0L) " · tope ${money(capCents)}" else ""
                    KeyValueRow("TNA remunerada", "${Fmt.percent(tna, 2)}$capSuffix", valueColor = Emerald)
                }
                holding.maturityDate?.let { maturity ->
                    KeyValueRow("Vencimiento", Fmt.longDate(maturity), valueColor = Amber)
                }
                val cleanHumanNotes = PortfolioReconciliationEngine
                    .withManualValuationLock(holding.notes, locked = false)
                    .let { PortfolioReconciliationEngine.withRemuneratedCap(it, 0L) }
                    .lineSequence()
                    .filter { line -> BrokerMovementImporter.parseMovementNotes(line).isEmpty() }
                    .joinToString("\n")
                    .trim()
                if (cleanHumanNotes.isNotBlank()) {
                    ThinDivider()
                    Text(
                        cleanHumanNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        state.message?.let { msg ->
            item {
                Column {
                    InfoBanner(msg, color = Emerald)
                    TextButton(onClick = viewModel::clearMessage) { Text("Cerrar") }
                }
            }
        }

        state.error?.let { err ->
            item {
                Column {
                    InfoBanner(err, color = Rose)
                    TextButton(onClick = viewModel::clearError) { Text("Cerrar") }
                }
            }
        }

        item {
            SmartCard {
                SectionHeader(
                    title = "Movimientos del activo",
                    subtitle = "Ingresos y egresos manuales · ${state.movements.size} registros",
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { dialogType = HoldingMovementType.INGRESO },
                        enabled = !state.isSaving,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.TrendingUp, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Ingreso")
                    }
                    OutlinedButton(
                        onClick = { dialogType = HoldingMovementType.EGRESO },
                        enabled = !state.isSaving,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.TrendingDown, null, modifier = Modifier.size(18.dp), tint = Rose)
                        Spacer(Modifier.width(6.dp))
                        Text("Egreso", color = Rose)
                    }
                }
                ThinDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(
                        label = "Ingresos",
                        value = money(state.totalIncomeCents),
                        accent = Emerald,
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = "Egresos",
                        value = money(state.totalExpenseCents),
                        accent = Rose,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                KeyValueRow(
                    "Neto invertido",
                    signedMoney(state.netCents),
                    valueColor = if (state.netCents >= 0) Emerald else Rose,
                    strong = true,
                )
            }
        }

        if (state.dollarLoading) {
            item {
                SmartCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Sky,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Calculando la alternativa en dólar oficial…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        state.dollarComparison?.let { comparison ->
            item {
                DollarComparisonCard(
                    comparison = comparison,
                    money = money,
                    signedMoney = signedMoney,
                )
            }
        }

        state.dollarError?.let { err ->
            item {
                Column {
                    InfoBanner(
                        "No se pudo obtener la serie del dólar oficial: $err",
                        color = Rose,
                    )
                    TextButton(onClick = viewModel::retryOfficialDollarHistory) {
                        Text("Reintentar")
                    }
                }
            }
        }

        if (state.movements.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Rounded.Add,
                    title = "Sin movimientos registrados",
                    message = "Agregá un ingreso o egreso para llevar el histórico de este activo. " +
                        "La valuación, el costo y la cantidad se actualizan solos.",
                )
            }
        } else {
            val dollarByMovement = state.dollarComparison?.movements
                ?.associateBy { it.movementId }
                .orEmpty()
            item {
                SectionHeader(
                    title = "Histórico",
                    subtitle = "Más reciente primero · tocá el tacho para revertir un movimiento",
                )
            }
            items(state.movements, key = { it.id }) { movement ->
                MovementRow(
                    movement = movement,
                    signedMoney = signedMoney,
                    dollarDetail = dollarByMovement[movement.id],
                    onDelete = { pendingDelete = movement },
                )
            }
        }
    }

    dialogType?.let { type ->
        MovementEditorDialog(
            type = type,
            currency = currency,
            isSaving = state.isSaving,
            error = state.error,
            onDismiss = {
                dialogType = null
                viewModel.clearError()
            },
            onConfirm = { amount, date, note ->
                viewModel.addMovement(type, amount, date, note)
            },
        )
    }

    pendingDelete?.let { movement ->
        ConfirmDialog(
            title = "Revertir movimiento",
            message = "Se eliminará el ${movement.type.label.lowercase()} de " +
                "${money(movement.amountCents)} del ${Fmt.longDate(movement.date)} y se ajustará la valuación.",
            confirmLabel = "Revertir",
            onConfirm = {
                viewModel.deleteMovement(movement.id)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MovementEditorDialog(
    type: HoldingMovementType,
    currency: CurrencyCode,
    isSaving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (amountText: String, date: LocalDate, note: String) -> Unit,
) {
    var amountText by remember(type) { mutableStateOf("") }
    var note by remember(type) { mutableStateOf("") }
    var date by remember(type) { mutableStateOf(DateUtils.today()) }
    var showDatePicker by remember { mutableStateOf(false) }
    val isIncome = type == HoldingMovementType.INGRESO

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let {
                            date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        }
                        showDatePicker = false
                    },
                ) { Text("Aceptar") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancelar") }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isIncome) "Registrar ingreso" else "Registrar egreso") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (isIncome) {
                        "Sumá dinero al activo. Aumenta la valuación y el costo registrado."
                    } else {
                        "Retirá dinero del activo. Baja la valuación y ajusta el costo en forma proporcional."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AmountInput(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = "Monto en ${currency.label}",
                    prefix = if (currency == CurrencyCode.USD) "US$" else "$",
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Nota (opcional)") },
                    placeholder = { Text("Aporte mensual, rescate, etc.") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Fecha: ${Fmt.longDate(date)}")
                }
                if (error != null) {
                    InfoBanner(error, color = Rose)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(amountText, date, note) },
                enabled = !isSaving,
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Emerald,
                    )
                } else {
                    Text("Guardar", color = if (isIncome) Emerald else Rose)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) { Text("Cancelar") }
        },
    )
}

@Composable
private fun DollarComparisonCard(
    comparison: OfficialDollarComparison,
    money: (Long) -> String,
    signedMoney: (Long) -> String,
) {
    val accent = if (comparison.beatsDollar) Emerald else Rose
    val dollars = comparison.netUsdCents
    val gap = abs(comparison.differenceCents)
    val dollarPctText = Fmt.signedPercent(comparison.dollarReturnPercent, 2)
    val assetPctText = Fmt.signedPercent(comparison.assetReturnPercent, 2)
    SmartCard {
        SectionHeader(
            title = "¿Te convino el activo o el dólar oficial?",
            subtitle = "Rendimiento en pesos vs. haber comprado dólar oficial en cada fecha",
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Con dólares hubieses ganado un $dollarPctText mientras que en pesos ganaste un $assetPctText",
            style = MaterialTheme.typography.titleMedium,
            color = accent,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Con dólares (oficial)",
                value = dollarPctText,
                caption = signedMoney(comparison.dollarGainCents),
                accent = Sky,
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = "En pesos (activo)",
                value = assetPctText,
                caption = signedMoney(comparison.assetGainCents),
                accent = accent,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (comparison.beatsDollar) {
                "Con el activo tenés ${money(comparison.actualValueCents)}. " +
                    "Si hubieras comprado dólar oficial con la misma plata, hoy tendrías " +
                    "${money(comparison.dollarValueTodayCents)}. Ganaste ${money(gap)} " +
                    "(${Fmt.signedPercent(comparison.differencePercent, 2)} vs. dólar)."
            } else {
                "Con el activo tenés ${money(comparison.actualValueCents)}. " +
                    "Si hubieras comprado dólar oficial con la misma plata, hoy tendrías " +
                    "${money(comparison.dollarValueTodayCents)}. Perdiste ${money(gap)} " +
                    "(${Fmt.signedPercent(comparison.differencePercent, 2)} vs. dólar)."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(10.dp))
        HeroAmountText(signedMoney(comparison.differenceCents), color = accent)
        Text(
            if (comparison.beatsDollar) {
                "Diferencia a tu favor vs. haber comprado dólar oficial"
            } else {
                "Diferencia en contra vs. haber comprado dólar oficial"
            },
            style = MaterialTheme.typography.bodySmall,
            color = accent,
        )
        var showTechnicalDetail by remember { mutableStateOf(false) }
        TextButton(onClick = { showTechnicalDetail = !showTechnicalDetail }) {
            Text(if (showTechnicalDetail) "Ocultar desglose técnico" else "Ver desglose técnico y promedios")
        }
        if (showTechnicalDetail) {
            ThinDivider()
            KeyValueRow(
                label = "Capital neto aportado",
                value = money(comparison.netInvestedCents),
            )
            KeyValueRow(
                label = "Monto promedio por movimiento (${comparison.movements.size})",
                value = money(comparison.averageMovementAmountCents),
            )
            KeyValueRow(
                label = "Rendimiento total ponderado (USD vs. ARS)",
                value = "$dollarPctText vs. $assetPctText",
                valueColor = accent,
                strong = true,
            )
            if (comparison.movements.size > 1) {
                KeyValueRow(
                    label = "Promedio simple de % parciales",
                    value = "Dólar ${Fmt.signedPercent(comparison.averagePartialDollarPercent, 2)} · " +
                        "Pesos ${Fmt.signedPercent(comparison.averagePartialAssetPercent, 2)}",
                    valueColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ThinDivider()
            KeyValueRow(
                label = "Valor actual del activo",
                value = "${money(comparison.actualValueCents)} (${signedMoney(comparison.assetGainCents)})",
            )
            KeyValueRow(
                label = "Dólares oficiales netos",
                value = Fmt.usd(dollars),
                valueColor = Sky,
            )
            KeyValueRow(
                label = "Esos dólares valen hoy",
                value = "${money(comparison.dollarValueTodayCents)} (${signedMoney(comparison.dollarGainCents)})",
                valueColor = Sky,
            )
            KeyValueRow(
                label = "Diferencia (activo − dólar oficial)",
                value = "${signedMoney(comparison.differenceCents)} (${Fmt.signedPercent(comparison.differencePercent, 2)})",
                valueColor = accent,
                strong = true,
            )
            ThinDivider()
            KeyValueRow(
                label = "Dólar oficial hoy",
                value = formatFx(comparison.currentFx),
            )
            KeyValueRow(
                label = "Dólar al primer movimiento (${Fmt.shortDate(comparison.movements.first().date)})",
                value = "${formatFx(comparison.firstFx)} (${Fmt.signedPercent(comparison.fxGrowthPercent, 2)})",
                valueColor = if (comparison.fxGrowthPercent >= 0.0) Emerald else Rose,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Cada movimiento muestra cuánto hubieses ganado con dólar oficial desde su fecha " +
                    "y cuánto rindió en pesos dentro del activo. El total promedia montos y pondera " +
                    "los porcentajes parciales sobre el capital neto invertido.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MovementRow(
    movement: HoldingMovement,
    signedMoney: (Long) -> String,
    dollarDetail: OfficialDollarMovement?,
    onDelete: () -> Unit,
) {
    val color = if (movement.isIncome) Emerald else Rose
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TagPill(movement.type.label, color)
                if (movement.expenseId != null) {
                    Spacer(Modifier.width(6.dp))
                    TagPill("Hogar", Sky)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    Fmt.longDate(movement.date),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (movement.note.isNotBlank()) {
                Text(
                    movement.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            dollarDetail?.let { detail ->
                val usdCents = abs(detail.usdCents)
                val todayDollarCents = abs(detail.valueTodayCents)
                val todayAssetCents = abs(detail.assetValueTodayCents)
                val rowAccent = if (detail.beatsDollar) Emerald else Rose
                Text(
                    "Con dólares hubieses ganado un ${Fmt.signedPercent(detail.fxGrowthPercent, 1)} " +
                        "mientras que en pesos ganaste un ${Fmt.signedPercent(detail.assetReturnPercent, 1)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = rowAccent,
                )
                Text(
                    buildString {
                        append("Dólar oficial ")
                        append(formatFx(detail.fxAtDate))
                        append(" · ")
                        append(if (detail.isIncome) "US$ " else "vendidos US$ ")
                        append(formatUsd(usdCents))
                        append(" = hoy ")
                        append(Fmt.ars(todayDollarCents))
                        append(" · en activo hoy ")
                        append(Fmt.ars(todayAssetCents))
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Sky,
                )
            }
        }
        Text(
            signedMoney(if (movement.isIncome) movement.amountCents else -movement.amountCents),
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = PlexMono),
            color = color,
            maxLines = 1,
            softWrap = false,
        )
        if (movement.expenseId == null) {
            IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "Revertir movimiento",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private fun formatFx(value: Double): String =
    String.format(Locale.forLanguageTag("es-AR"), "$ %,.2f", value)

private fun formatUsd(cents: Long): String =
    String.format(Locale.forLanguageTag("es-AR"), "%,.2f", abs(cents) / 100.0)

private fun assetColor(type: AssetType): Color = when (type) {
    AssetType.LECAP, AssetType.BONCAP -> Emerald
    AssetType.BOND, AssetType.DOLAR_MEP -> Sky
    AssetType.SOVEREIGN_BOND -> Emerald
    AssetType.FCI -> Violet
    AssetType.CEDEAR, AssetType.CRYPTO -> Amber
    AssetType.OTHER -> Sky
}
