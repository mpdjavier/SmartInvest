package com.smartinvest.ui.holdings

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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartinvest.domain.model.BrokerOperation
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.StoredBrokerMovement
import com.smartinvest.ui.components.ConfirmDialog
import com.smartinvest.ui.components.HeroAmountText
import com.smartinvest.ui.components.InfoBanner
import com.smartinvest.ui.components.KeyValueRow
import com.smartinvest.ui.components.PortfolioChart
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
import kotlin.math.abs
import kotlin.math.roundToLong

@Composable
fun HoldingDetailScreen(
    onBack: () -> Unit,
    viewModel: HoldingDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val hv = state.valuation
    var showDeleteDialog by remember { mutableStateOf(false) }

    val manualPositionId = hv?.holding?.manualPositionId
    if (showDeleteDialog && manualPositionId != null) {
        ConfirmDialog(
            title = "Eliminar instrumento manual",
            message = "Se eliminará ${hv.holding.symbol} de tus tenencias. Esta acción no se puede deshacer.",
            confirmLabel = "Eliminar",
            onConfirm = {
                showDeleteDialog = false
                viewModel.deleteManualPosition(manualPositionId, onBack)
            },
            onDismiss = { showDeleteDialog = false },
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
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver")
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        hv?.holding?.symbol ?: state.symbol,
                        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = PlexMono),
                        fontWeight = FontWeight.SemiBold,
                    )
                    hv?.holding?.name?.let { name ->
                        Text(
                            name,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (hv != null) {
            val h = hv.holding
            val gainColor = if (hv.unrealizedGainArsCents >= 0L) Emerald else Rose
            item {
                SmartCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TagPill(text = h.assetType.label, color = if (hv.isDollarExposure) Sky else Emerald)
                        if (h.brokerLabel.isNotBlank()) TagPill(text = h.brokerLabel, color = Amber)
                        TagPill(text = "Peso ${Fmt.percent(hv.weightPercent)}", color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(10.dp))
                    HeroAmountText(text = Fmt.ars(hv.valueArsCents))
                    Text(
                        "${Fmt.usd(hv.valueUsdCents)} al MEP",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = PlexMono),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ThinDivider()

                    val qtyText = Fmt.number(h.quantity, if (h.quantity % 1.0 == 0.0) 0 else 2) +
                        if (h.quantityEstimated) " (estimada)" else ""
                    KeyValueRow(label = "Cantidad", value = qtyText, strong = true)
                    KeyValueRow(label = "Costo neto", value = Fmt.ars(hv.costArsCents))
                    KeyValueRow(
                        label = "Ganancia no realizada",
                        value = "${Fmt.signedArs(hv.unrealizedGainArsCents)} (${Fmt.signedPercent(hv.unrealizedGainPercent)})",
                        valueColor = gainColor,
                        strong = true,
                    )
                    if (h.realizedGainCents != 0L) {
                        KeyValueRow(
                            label = "Ganancia realizada (rescates/ventas)",
                            value = Fmt.signedArs(h.realizedGainCents),
                            valueColor = if (h.realizedGainCents >= 0L) Emerald else Rose,
                        )
                    }
                    if (h.quantity > 0.0 && h.costCents > 0L) {
                        val avgEntryPrice = (h.costCents / 100.0) * h.quoteUnit.factor / h.quantity
                        KeyValueRow(
                            label = "Precio promedio (${h.quoteUnit.label})",
                            value = Fmt.number(avgEntryPrice, if (avgEntryPrice < 20.0) 4 else 2),
                        )
                    }
                    hv.effectivePrice?.let { price ->
                        val dateLabel = (hv.latestQuote?.date ?: h.fallbackPriceDate)?.let {
                            " · ${Fmt.shortDate(it)}"
                        }.orEmpty()
                        KeyValueRow(
                            label = "Cotización (${h.source.label})$dateLabel",
                            value = Fmt.number(price, if (price < 20.0) 4 else 2),
                        )
                    }
                    hv.tna7dPercent?.let { tna7d ->
                        val daysLabel = hv.tna7dDays?.let { " (${it}d)" }.orEmpty()
                        KeyValueRow(
                            label = "TNA promedio últimos 7 días$daysLabel",
                            value = Fmt.signedPercent(tna7d, 2),
                            valueColor = if (tna7d >= 0.0) Emerald else Rose,
                            strong = true,
                        )
                    }
                    if (h.isManual) {
                        ThinDivider()
                        KeyValueRow(
                            label = "Carga",
                            value = "Manual · ${h.lastMovementDate?.let { Fmt.longDate(it) } ?: "sin fecha"}",
                        )
                        KeyValueRow(
                            label = "Precio de compra",
                            value = h.fallbackPrice?.let { Fmt.number(it, if (it < 20.0) 4 else 2) } ?: "—",
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { showDeleteDialog = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Rose),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Eliminar instrumento manual")
                        }
                    }
                }
            }
        }

        if (state.quoteSeries.size >= 2) {
            item {
                val first = state.quoteSeries.first()
                val last = state.quoteSeries.last()
                val pct = if (first.price > 0.0) (last.price / first.price - 1.0) * 100.0 else 0.0
                SmartCard {
                    SectionHeader(
                        title = "Evolución de cotización",
                        subtitle = "${Fmt.shortDate(first.date)} → ${Fmt.shortDate(last.date)} (${Fmt.signedPercent(pct)})",
                    )
                    Spacer(Modifier.height(10.dp))
                    PortfolioChart(
                        values = state.quoteSeries.map { (it.price * 10_000.0).roundToLong() },
                        modifier = Modifier.height(130.dp),
                        lineColor = if (pct >= 0.0) Emerald else Rose,
                    )
                }
            }
        }

        if (hv?.holding?.isManual == true) {
            item {
                InfoBanner(
                    text = "Instrumento cargado manualmente. Se valoriza con la última cotización de mercado disponible y, al tocarlo o actualizar valores a hoy, se refresca contra el precio de compra.",
                    color = Sky,
                )
            }
        } else {
            item {
                SectionHeader(
                    title = "Movimientos (${state.movements.size})",
                    subtitle = "Historial importado para ${state.symbol}",
                )
            }

            items(state.movements, key = { it.id }) { mov ->
                MovementRowCard(mov)
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun MovementRowCard(mov: StoredBrokerMovement) {
    val opColor = when {
        BrokerOperation.isOpening(mov.operationCode) -> Amber
        BrokerOperation.isDividendOrCoupon(mov.operationCode) -> Sky
        mov.signedAmountCents >= 0L -> Emerald
        else -> Rose
    }
    SmartCard(contentPadding = PaddingValues(12.dp)) {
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
                        Fmt.shortDate(mov.date),
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = PlexMono),
                    )
                    TagPill(text = BrokerOperation.displayLabel(mov.operationCode), color = opColor)
                }
                Spacer(Modifier.height(4.dp))
                val details = buildList {
                    mov.quantity?.let { q ->
                        add("Cant: ${Fmt.number(abs(q), if (q % 1.0 == 0.0) 0 else 2)}")
                    }
                    mov.price?.let { p ->
                        add("Precio: ${Fmt.number(p, if (p < 20.0) 4 else 2)}")
                    }
                    add(mov.source)
                }.joinToString(" · ")
                Text(
                    details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val amountStr = if (mov.currency == CurrencyCode.USD) {
                Fmt.signedUsd(mov.signedAmountCents)
            } else {
                Fmt.signedArs(mov.signedAmountCents)
            }
            Text(
                amountStr,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = PlexMono),
                fontWeight = FontWeight.SemiBold,
                color = opColor,
            )
        }
    }
}
