package com.smartinvest.ui.holdings

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartinvest.core.money.MoneyParser
import com.smartinvest.domain.model.AssetType
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.HoldingCatalog
import com.smartinvest.domain.model.HoldingValuation
import com.smartinvest.domain.model.ManualInstrumentType
import com.smartinvest.domain.model.PortfolioValuation
import com.smartinvest.ui.components.AmountInput
import com.smartinvest.ui.components.ChipRow
import com.smartinvest.ui.components.EmptyState
import com.smartinvest.ui.components.HeroAmountText
import com.smartinvest.ui.components.InfoBanner
import com.smartinvest.ui.components.KeyValueRow
import com.smartinvest.ui.components.LinearBar
import com.smartinvest.ui.components.MetricPill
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

@Composable
fun HoldingsScreen(
    onOpenHolding: (String, Long?) -> Unit,
    onOpenImport: () -> Unit,
    viewModel: HoldingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val valuation = state.valuation
    var showAddDialog by remember { mutableStateOf(false) }

    if (showAddDialog) {
        AddManualInstrumentDialog(
            isSaving = state.isSavingManual,
            errorMessage = state.manualError,
            onDismiss = {
                showAddDialog = false
                viewModel.clearManualError()
            },
            onSubmit = { ticker, amountCents, investedCurrency, entryPrice, fallbackType, fallbackCurrency ->
                viewModel.addManualPosition(
                    ticker = ticker,
                    amountCents = amountCents,
                    investedCurrency = investedCurrency,
                    entryPrice = entryPrice,
                    fallbackType = fallbackType,
                    fallbackCurrency = fallbackCurrency,
                    onSuccess = { showAddDialog = false },
                )
            },
        )
    }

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
                        "Tenencias",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val periodSubtitle = valuation?.stats?.periodStart?.let { start ->
                        "${Fmt.shortDate(start)} – ${Fmt.shortDate(valuation.stats.periodEnd)} · ${valuation.stats.periodDays} días"
                    } ?: "Subí tus movimientos de broker"
                    Text(
                        periodSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = viewModel::toggleHideAmounts) {
                    Icon(
                        imageVector = if (state.hideAmounts) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (state.hideAmounts) "Mostrar montos" else "Ocultar montos",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { showAddDialog = true }) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Agregar instrumento manual",
                        tint = Emerald,
                    )
                }
                IconButton(
                    onClick = viewModel::refreshMarketData,
                    enabled = !state.isRefreshing && state.hasHoldings,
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
            item {
                InfoBanner(text = message, color = Sky)
            }
        }

        if (!state.hasHoldings || valuation == null || valuation.holdings.isEmpty()) {
            item {
                SmartCard {
                    EmptyState(
                        icon = Icons.Rounded.AccountBalanceWallet,
                        title = "Sin tenencias cargadas",
                        message = "Importá los resúmenes de los últimos 3 meses de IEB+ y Eco Valores (PDF, Excel o CSV) o agregá un instrumento manual con su ticker y monto invertido.",
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = onOpenImport,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Importar movimientos")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Agregar instrumento manual")
                    }
                }
            }
            return@LazyColumn
        }

        item { HeroSummaryCard(valuation) }

        item { PeriodStatsCard(valuation) }

        if (valuation.byBroker.size > 1 || valuation.byAssetType.isNotEmpty()) {
            item { DistributionCard(valuation) }
        }

        item {
            SectionHeader(
                title = "Cartera actual (${valuation.holdings.size})",
                subtitle = "Tocá un instrumento para ver movimientos y detalle",
                actionLabel = "Actualizar a hoy",
                onAction = viewModel::refreshMarketData,
            )
        }

        items(
            items = valuation.holdings,
            key = { hv ->
                hv.holding.manualPositionId?.let { "manual-$it" }
                    ?: "broker-${hv.holding.brokerLabel}-${hv.holding.symbol}"
            },
        ) { hv ->
            HoldingRowCard(
                hv = hv,
                onClick = { onOpenHolding(hv.holding.symbol, hv.holding.manualPositionId) },
            )
        }

        if (valuation.stats.closedPositions.isNotEmpty()) {
            item {
                ClosedPositionsCard(valuation)
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun AddManualInstrumentDialog(
    isSaving: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onSubmit: (String, Long, CurrencyCode, Double?, ManualInstrumentType, CurrencyCode) -> Unit,
) {
    var ticker by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var entryPriceText by remember { mutableStateOf("") }
    var investedCurrency by remember { mutableStateOf(CurrencyCode.ARS) }
    var fallbackType by remember { mutableStateOf(ManualInstrumentType.BOND) }
    var fallbackCurrency by remember { mutableStateOf(CurrencyCode.ARS) }
    var localError by remember { mutableStateOf<String?>(null) }

    val descriptor = if (ticker.isBlank()) {
        null
    } else {
        HoldingCatalog.resolveManualDescriptor(
            rawTicker = ticker,
            fallbackType = fallbackType.toAssetType(),
            fallbackCurrency = fallbackCurrency,
        )
    }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text("Instrumento manual") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = ticker,
                    onValueChange = {
                        ticker = it.filter { ch -> ch.isLetterOrDigit() || ch == '-' || ch == '.' }.uppercase()
                        localError = null
                    },
                    label = { Text("Ticker (ej. AO27D)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                descriptor?.let { info ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "Se reconoce como: ${info.assetType.label} · ${info.currency.name} · ${info.quoteUnit.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Emerald,
                        )
                        Text(
                            if (info.marketKey.isNotBlank()) {
                                "Se valoriza con la cotización de ${info.source.label} (${info.marketKey})."
                            } else {
                                "Sin cotización automática: se valoriza al precio de compra."
                            } + " Precio en ${info.currency.symbol} ${info.quoteUnit.label.lowercase()}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                AmountInput(
                    value = amountText,
                    onValueChange = {
                        amountText = it
                        localError = null
                    },
                    label = "Monto invertido",
                    prefix = if (investedCurrency == CurrencyCode.USD) "US$" else "$",
                )

                Text(
                    "Moneda del monto invertido",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ChipRow(
                    options = listOf(CurrencyCode.ARS, CurrencyCode.USD),
                    selected = investedCurrency,
                    label = { it.name },
                    onSelect = { investedCurrency = it },
                )

                Text(
                    "Tipo (solo si el ticker no se reconoce)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ChipRow(
                    options = ManualInstrumentType.entries,
                    selected = fallbackType,
                    label = { it.label },
                    onSelect = { fallbackType = it },
                )

                Text(
                    "Moneda del instrumento (solo si el ticker no se reconoce)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ChipRow(
                    options = listOf(CurrencyCode.ARS, CurrencyCode.USD),
                    selected = fallbackCurrency,
                    label = { it.name },
                    onSelect = { fallbackCurrency = it },
                )

                OutlinedTextField(
                    value = entryPriceText,
                    onValueChange = { input ->
                        if (input.isEmpty() || input.all { it.isDigit() || it == ',' || it == '.' }) {
                            entryPriceText = input
                            localError = null
                        }
                    },
                    label = { Text("Precio de compra (opcional)") },
                    supportingText = {
                        Text("En ${descriptor?.currency?.name ?: "la moneda del instrumento"}. Si queda vacío, se usa la cotización actual.")
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )

                (localError ?: errorMessage)?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = Rose,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isSaving,
                onClick = {
                    val amountCents = MoneyParser.parseToCents(amountText)
                    if (amountCents == null || amountCents <= 0L) {
                        localError = "Ingresá un monto invertido válido"
                        return@TextButton
                    }
                    val price = if (entryPriceText.isBlank()) {
                        null
                    } else {
                        entryPriceText.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
                            ?: run {
                                localError = "Ingresá un precio de compra válido o dejàlo vacío"
                                return@TextButton
                            }
                    }
                    onSubmit(
                        ticker,
                        amountCents,
                        investedCurrency,
                        price,
                        fallbackType,
                        fallbackCurrency,
                    )
                },
            ) {
                if (isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text("Agregar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) {
                Text("Cancelar")
            }
        },
    )
}

@Composable
private fun HeroSummaryCard(valuation: PortfolioValuation) {
    val stats = valuation.stats
    val gainColor = if (stats.totalGainArsCents >= 0L) Emerald else Rose
    val monthlyColor = if (stats.monthlyAverageGainArsCents >= 0L) Emerald else Rose

    SmartCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "PATRIMONIO TOTAL",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            MetricPill(
                text = "MEP ${Fmt.ars((valuation.mepRate * 100).toLong())}" +
                    if (valuation.isMepEstimated) " (est.)" else "",
                color = Amber,
            )
        }
        Spacer(Modifier.height(6.dp))
        HeroAmountText(text = Fmt.ars(valuation.totalArsCents))
        Text(
            text = "${Fmt.usd(valuation.totalUsdCents)} al dólar MEP",
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = PlexMono),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        ThinDivider()

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatTile(
                label = "Ganancia del período",
                value = Fmt.signedArs(stats.totalGainArsCents),
                caption = "${Fmt.signedPercent(stats.totalReturnPercent)} · ${Fmt.signedUsd(stats.totalGainUsdCents)}",
                accent = gainColor,
                help = "Suma ganancia no realizada de tus tenencias actuales más resultados realizados y rentas/dividendos dentro del período importado.",
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = "Ganancia mensual prom.",
                value = Fmt.signedArs(stats.monthlyAverageGainArsCents),
                caption = "TEM ${Fmt.signedPercent(stats.monthlyAverageReturnPercent)} · TEA ${Fmt.signedPercent(stats.annualizedReturnPercent, 0)}",
                accent = monthlyColor,
                help = "Ganancia total dividida por los meses reales del período (${Fmt.number(stats.periodMonths, 1)} meses). La TEM usa el capital promedio ponderado por tiempo.",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PeriodStatsCard(valuation: PortfolioValuation) {
    val stats = valuation.stats
    SmartCard {
        SectionHeader(
            title = "Estadísticas del período",
            subtitle = "${stats.movementCount} movimientos · ${Fmt.number(stats.periodMonths, 1)} meses",
        )
        Spacer(Modifier.height(10.dp))

        KeyValueRow(
            label = "Ganancia no realizada (tenencias)",
            value = Fmt.signedArs(stats.unrealizedGainArsCents),
            valueColor = if (stats.unrealizedGainArsCents >= 0L) Emerald else Rose,
        )
        KeyValueRow(
            label = "Ganancia realizada (ventas / venc.)",
            value = Fmt.signedArs(stats.realizedGainArsCents),
            valueColor = if (stats.realizedGainArsCents >= 0L) Emerald else Rose,
        )
        if (stats.dividendsUsdCents > 0L) {
            KeyValueRow(
                label = "Dividendos y cupones cobrados",
                value = Fmt.signedUsd(stats.dividendsUsdCents),
                valueColor = Emerald,
            )
        }
        stats.portfolioTna7dPercent?.let { tna7d ->
            KeyValueRow(
                label = "TNA promedio cartera (últimos 7d)",
                value = Fmt.signedPercent(tna7d, 1),
                valueColor = if (tna7d >= 0.0) Emerald else Rose,
                strong = true,
            )
        }
        ThinDivider()
        KeyValueRow(
            label = "Costo de tenencias actuales",
            value = Fmt.ars(valuation.totalCostArsCents),
        )
        KeyValueRow(
            label = "Capital promedio invertido",
            value = Fmt.ars(stats.averageCapitalArsCents),
        )
        KeyValueRow(
            label = "Compras / suscripciones",
            value = Fmt.ars(stats.totalBuysArsCents),
        )
        KeyValueRow(
            label = "Ventas / rescates / amortizaciones",
            value = Fmt.ars(stats.totalSellsArsCents),
        )

        ThinDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Exposición USD / Dolarizado",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${Fmt.percent(valuation.usdExposurePercent)} USD · ${Fmt.percent(100.0 - valuation.usdExposurePercent)} ARS",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = PlexMono),
                color = Sky,
            )
        }
        Spacer(Modifier.height(6.dp))
        LinearBar(
            fraction = (valuation.usdExposurePercent / 100.0).toFloat(),
            color = Sky,
        )
    }
}

@Composable
private fun DistributionCard(valuation: PortfolioValuation) {
    SmartCard {
        SectionHeader(title = "Distribución de cartera")
        Spacer(Modifier.height(10.dp))

        if (valuation.byBroker.isNotEmpty()) {
            Text(
                "POR BROKER",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            valuation.byBroker.forEach { b ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${b.brokerLabel} (${b.holdingCount})",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${Fmt.compact(b.valueArsCents)} · ${Fmt.percent(b.weightPercent)}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = PlexMono),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                LinearBar(
                    fraction = (b.weightPercent / 100.0).toFloat(),
                    color = Emerald,
                    height = 6,
                )
                Spacer(Modifier.height(8.dp))
            }
        }

        if (valuation.byAssetType.isNotEmpty()) {
            ThinDivider()
            Text(
                "POR TIPO DE ACTIVO",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            valuation.byAssetType.forEach { t ->
                val barColor = when (t.assetType) {
                    AssetType.CEDEAR -> Sky
                    AssetType.FCI -> Emerald
                    AssetType.LECAP -> Amber
                    AssetType.SOVEREIGN_BOND -> Sky
                    AssetType.CASH_USD -> Emerald
                    AssetType.OTHER -> MaterialTheme.colorScheme.secondary
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        t.assetType.label,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${Fmt.compact(t.valueArsCents)} · ${Fmt.percent(t.weightPercent)}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = PlexMono),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                LinearBar(
                    fraction = (t.weightPercent / 100.0).toFloat(),
                    color = barColor,
                    height = 6,
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun HoldingRowCard(
    hv: HoldingValuation,
    onClick: () -> Unit,
) {
    val h = hv.holding
    val gainColor = if (hv.unrealizedGainArsCents >= 0L) Emerald else Rose
    SmartCard(
        modifier = Modifier.clickable(onClick = onClick),
        contentPadding = PaddingValues(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        h.symbol,
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = PlexMono),
                        fontWeight = FontWeight.SemiBold,
                    )
                    TagPill(text = h.assetType.label, color = if (hv.isDollarExposure) Sky else Emerald)
                    if (h.brokerLabel.isNotBlank()) {
                        TagPill(text = h.brokerLabel, color = Amber)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    h.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    Fmt.ars(hv.valueArsCents),
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = PlexMono),
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "${Fmt.usd(hv.valueUsdCents)} · ${Fmt.percent(hv.weightPercent)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = PlexMono),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val qtyStr = buildString {
                append(Fmt.number(h.quantity, if (h.quantity % 1.0 == 0.0) 0 else 2))
                if (h.quantityEstimated) append(" est.")
            }
            val priceStr = hv.effectivePrice?.let { p ->
                val dateTag = (hv.latestQuote?.date ?: h.fallbackPriceDate)?.let { " (${Fmt.shortDate(it)})" }.orEmpty()
                " @ ${Fmt.number(p, if (p < 20.0) 4 else 2)}$dateTag"
            }.orEmpty()

            Text(
                text = "Cant: $qtyStr$priceStr",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = PlexMono),
                color = if (hv.isQuoteStale) Amber else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${Fmt.signedArs(hv.unrealizedGainArsCents)} (${Fmt.signedPercent(hv.unrealizedGainPercent)})",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = PlexMono),
                color = gainColor,
            )
        }

        hv.tna7dPercent?.let { tna7d ->
            val tnaColor = if (tna7d >= 0.0) Emerald else Rose
            val daysTag = hv.tna7dDays?.takeIf { it != 7 }?.let { " (${it}d)" }.orEmpty()
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "TNA prom. últimos 7 días$daysTag",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TagPill(
                    text = "TNA ${Fmt.signedPercent(tna7d, 1)}",
                    color = tnaColor,
                )
            }
        }
    }
}

@Composable
private fun ClosedPositionsCard(valuation: PortfolioValuation) {
    SmartCard {
        SectionHeader(
            title = "Posiciones cerradas en el período",
            subtitle = "Incluidas en el resultado realizado",
        )
        Spacer(Modifier.height(8.dp))
        valuation.stats.closedPositions.forEach { closed ->
            KeyValueRow(
                label = "${closed.symbol} · ${Fmt.shortDate(closed.closedDate)} (${closed.brokerLabel})",
                value = Fmt.signedArs(closed.realizedGainArsCents),
                valueColor = if (closed.realizedGainArsCents >= 0L) Emerald else Rose,
                strong = true,
            )
        }
    }
}
