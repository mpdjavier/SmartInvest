package com.smartinvest.ui.investments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartinvest.core.time.DateUtils
import com.smartinvest.domain.engine.BondCashFlow
import com.smartinvest.domain.engine.SovereignBondAnalysis
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.Holding
import com.smartinvest.ui.components.EmptyState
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
import com.smartinvest.ui.theme.TextMuted
import com.smartinvest.ui.theme.Violet
import com.smartinvest.ui.util.Fmt
import java.time.temporal.ChronoUnit

@Composable
fun BondDetailScreen(
    onEditHolding: (Long) -> Unit,
    onOpenMovements: (Long) -> Unit,
    viewModel: BondDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    if (state.isLoading) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(40.dp))
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        return
    }

    val holding = state.holding
    if (holding == null) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        ) {
            item { InfoBanner(state.error ?: "No se encontró el bono", color = Rose) }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { BondHeaderCard(holding, state.analysis) }

        val analysis = state.analysis
        if (analysis == null) {
            item {
                SmartCard {
                    SectionHeader(
                        title = "Falta la estructura",
                        subtitle = "Cargá cupón, frecuencia, amortización y vencimiento para calcular TIR y paridad",
                    )
                    Spacer(Modifier.height(10.dp))
                    InfoBanner(
                        "Este bono todavía no tiene flujos configurados. La biblioteca incluye " +
                            "AO27D, AL30D, GD30D y GD35D; para el resto podés cargar la estructura manual.",
                        color = Amber,
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { onEditHolding(holding.id) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Configurar estructura") }
                }
            }
            return@LazyColumn
        }

        item {
            HoldToMaturityCard(
                holding = holding,
                analysis = analysis,
                onToggle = viewModel::setHoldToMaturity,
            )
        }
        item { BondTotalReturnCard(holding, analysis) }
        item { BondMetricsCard(analysis) }
        item { NextPaymentCard(analysis) }

        item {
            InfoBanner(
                buildString {
                    append("Estructura: ")
                    append(analysis.sourceLabel.ifBlank { "manual" })
                    append(" · TIR anual efectiva con actual/365 · Paridad = precio sucio / valor técnico.")
                    append(" Es una estimación orientativa; verificá el prospecto y las condiciones de emisión.")
                },
                color = Sky,
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { onEditHolding(holding.id) },
                    modifier = Modifier.weight(1f),
                ) { Text("Editar estructura", maxLines = 1, softWrap = false) }
                OutlinedButton(
                    onClick = { onOpenMovements(holding.id) },
                    modifier = Modifier.weight(1f),
                ) { Text("Movimientos", maxLines = 1, softWrap = false) }
            }
        }

        item {
            SectionHeader(
                title = "Calendario de cobros (en USD)",
                subtitle = "${analysis.upcomingFlows.size} pagos pendientes · montos por 100 nominales y por tu posición",
            )
        }

        items(analysis.upcomingFlows) { flow ->
            BondFlowRow(flow, analysis.mepRateUsed)
        }

        item {
            Text(
                "Los pagos ya cobrados no se muestran. El saldo residual se recalcula con las " +
                    "amortizaciones futuras; si el emisor cambia las condiciones, actualizá la estructura.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BondHeaderCard(holding: Holding, analysis: SovereignBondAnalysis?) {
    val isFinish = analysis?.holdToMaturity == true
    val displayNativeCents = if (isFinish) {
        analysis!!.finishValueNativeCents
    } else {
        holding.currentValueCents
    }
    SmartCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                holding.symbol,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = PlexMono,
                    fontWeight = FontWeight.SemiBold,
                ),
                modifier = Modifier.weight(1f),
            )
            if (isFinish) {
                TagPill("A finish · TIR", Emerald)
                Spacer(Modifier.width(6.dp))
            }
            TagPill(
                text = if (holding.currency == CurrencyCode.USD) "USD" else "ARS · Flujos USD",
                color = Sky,
            )
            Spacer(Modifier.width(6.dp))
            if (analysis != null) {
                TagPill(analysis.law.label, Violet)
            }
        }
        Text(
            holding.name.ifBlank { "Bono soberano" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            if (holding.currency == CurrencyCode.USD) {
                Fmt.usd(displayNativeCents)
            } else {
                Fmt.ars(displayNativeCents)
            },
            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = PlexMono),
        )
        Text(
            if (isFinish) {
                "Valuación estimada según TIR (tenencia a finish)"
            } else {
                "Valuación a precio de mercado actual"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (isFinish) Emerald else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val mepUsed = analysis?.mepRateUsed
        if (holding.currency == CurrencyCode.ARS && mepUsed != null && mepUsed > 0.0) {
            val approxUsdCents = analysis.finishValueUsdCents.takeIf { isFinish }
                ?: kotlin.math.round(holding.currentValueCents / mepUsed).toLong()
            Text(
                "≈ ${Fmt.usd(approxUsdCents)} (MEP $ ${Fmt.number(mepUsed, 2)})",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = PlexMono),
                color = Sky,
            )
        }
        Spacer(Modifier.height(8.dp))
        KeyValueRow("Nominal (VN)", Fmt.number(holding.quantity, 0))
        if (analysis != null) {
            if (isFinish) {
                KeyValueRow(
                    "Valor estimado por TIR (c/100)",
                    "US$ ${Fmt.number(analysis.finishPricePer100, 3)}",
                )
                val marketRefText = if (holding.currency == CurrencyCode.USD) {
                    "${Fmt.usd(holding.currentValueCents)} (US$ ${Fmt.number(analysis.cleanPricePer100, 3)} c/100)"
                } else {
                    "${Fmt.ars(holding.currentValueCents)} ($ ${Fmt.number(analysis.cleanPriceNativePer100, 2)} c/100)"
                }
                KeyValueRow("Valor de mercado (ref.)", marketRefText)
            } else {
                val cleanActualText = if (holding.currency == CurrencyCode.ARS) {
                    "US$ ${Fmt.number(analysis.cleanPricePer100, 3)} ($ ${Fmt.number(analysis.cleanPriceNativePer100, 2)})"
                } else {
                    "US$ ${Fmt.number(analysis.cleanPricePer100, 3)}"
                }
                KeyValueRow("Precio limpio actual (c/100)", cleanActualText)
            }
            val purchaseClean = analysis.purchaseCleanPricePer100
            val purchaseNative = analysis.purchaseCleanPriceNativePer100
            if (purchaseClean != null && purchaseNative != null) {
                val cleanPurchaseText = if (holding.currency == CurrencyCode.ARS) {
                    "US$ ${Fmt.number(purchaseClean, 3)} ($ ${Fmt.number(purchaseNative, 2)})"
                } else {
                    "US$ ${Fmt.number(purchaseClean, 3)}"
                }
                KeyValueRow("Precio limpio compra (c/100)", cleanPurchaseText)
            }
        }
        if (holding.costCents > 0L) {
            val costText = if (holding.currency == CurrencyCode.USD) {
                Fmt.usd(holding.costCents)
            } else {
                Fmt.ars(holding.costCents)
            }
            KeyValueRow("Valor de compra", costText)
            if (isFinish) {
                val accruedNative = analysis!!.finishAccruedSincePurchaseNativeCents
                val accruedPct = accruedNative.toDouble() / holding.costCents.toDouble() * 100.0
                val accruedText = if (holding.currency == CurrencyCode.USD) {
                    "${Fmt.signedUsd(accruedNative)} (${Fmt.signedPercent(accruedPct, 2)})"
                } else {
                    "${Fmt.signedArs(accruedNative)} (${Fmt.signedPercent(accruedPct, 2)})"
                }
                KeyValueRow("Devengado por TIR s/ compra", accruedText)
            } else {
                val deltaCents = holding.currentValueCents - holding.costCents
                if (deltaCents != 0L) {
                    val deltaPct = deltaCents.toDouble() / holding.costCents.toDouble() * 100.0
                    val deltaText = if (holding.currency == CurrencyCode.USD) {
                        "${Fmt.signedUsd(deltaCents)} (${Fmt.signedPercent(deltaPct, 2)})"
                    } else {
                        "${Fmt.signedArs(deltaCents)} (${Fmt.signedPercent(deltaPct, 2)})"
                    }
                    KeyValueRow("Resultado s/ compra", deltaText)
                }
            }
        }
        KeyValueRow(
            "Vencimiento",
            analysis?.maturityDate?.let(Fmt::longDate) ?: holding.maturityDate?.let(Fmt::longDate) ?: "—",
        )
        if (analysis != null) {
            KeyValueRow("Residual", Fmt.percent(analysis.residualPercent, 2))
            KeyValueRow("Frecuencia", analysis.frequency.label)
        }
    }
}

@Composable
private fun HoldToMaturityCard(
    holding: Holding,
    analysis: SovereignBondAnalysis,
    onToggle: (Boolean) -> Unit,
) {
    SmartCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Tenencia a finish (valuar por TIR)",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    if (analysis.holdToMaturity) {
                        "Activa: tu portafolio computa el estimado según la TIR y no depende de subas y bajas del mercado."
                    } else {
                        "Desactivada: tu portafolio computa la cotización diaria de mercado."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (analysis.holdToMaturity) Emerald else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(10.dp))
            Switch(
                checked = analysis.holdToMaturity,
                onCheckedChange = onToggle,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Estimado por TIR hoy",
                value = if (holding.currency == CurrencyCode.USD) {
                    Fmt.usd(analysis.finishValueUsdCents)
                } else {
                    Fmt.ars(analysis.finishValueNativeCents)
                },
                accent = Emerald,
                modifier = Modifier.weight(1f),
                caption = if (holding.currency == CurrencyCode.ARS) {
                    "≈ ${Fmt.usd(analysis.finishValueUsdCents)} · US$ ${Fmt.number(analysis.finishPricePer100, 2)} c/100"
                } else {
                    "US$ ${Fmt.number(analysis.finishPricePer100, 3)} c/100 VN"
                },
                help = "Valor presente de los flujos futuros descontados a tu TIR de compra fija. Crece día a día por devengamiento sin ruido de mercado.",
            )
            StatTile(
                label = "Devengado diario TIR",
                value = if (holding.currency == CurrencyCode.USD) {
                    Fmt.signedUsd(analysis.finishDailyInterestUsdCents)
                } else {
                    Fmt.signedArs(analysis.finishDailyInterestNativeCents)
                },
                accent = Amber,
                modifier = Modifier.weight(1f),
                caption = "TIR a finish ${analysis.finishTirPercent?.let { Fmt.percent(it, 2) } ?: "—"}",
                help = "Rendimiento diario que devenga el bono según su TIR de compra hacia el vencimiento.",
            )
        }
        ThinDivider()
        analysis.anchorDate?.let { anchor ->
            KeyValueRow("Fecha base / compra para TIR", Fmt.longDate(anchor))
        }
        KeyValueRow(
            "Devengado acumulado desde base",
            if (holding.currency == CurrencyCode.USD) {
                Fmt.signedUsd(analysis.finishAccruedSincePurchaseUsdCents)
            } else {
                "${Fmt.signedArs(analysis.finishAccruedSincePurchaseNativeCents)} (${Fmt.signedUsd(analysis.finishAccruedSincePurchaseUsdCents)})"
            },
        )
    }
}

@Composable
private fun BondTotalReturnCard(holding: Holding, analysis: SovereignBondAnalysis) {
    val mep = analysis.mepRateUsed
    val baseCostUsd = analysis.purchaseCostUsdCents ?: analysis.currentValueUsdCents
    val netGainUsd = analysis.gainToMaturityFromCostUsdCents ?: analysis.gainToMaturityFromMarketUsdCents
    val netGainPct = analysis.gainToMaturityFromCostPercent ?: analysis.gainToMaturityFromMarketPercent
    val basisLabel = if (analysis.purchaseCostUsdCents != null) "s/ valor de compra" else "s/ valor actual"

    SmartCard {
        SectionHeader(
            title = "Total a cobrar y ganancia a vencimiento",
            subtitle = "Suma de todos los cupones pendientes + cobro final de capital por tus ${Fmt.number(holding.quantity, 0)} VN",
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Total a cobrar",
                value = Fmt.usd(analysis.totalRemainingUsdCents),
                accent = Sky,
                modifier = Modifier.weight(1f),
                caption = if (mep != null && mep > 0.0) {
                    val arsCents = kotlin.math.round(analysis.totalRemainingUsdCents * mep).toLong()
                    "≈ ${Fmt.ars(arsCents)}"
                } else {
                    "${analysis.upcomingFlows.size} cobros · US$ ${Fmt.number(analysis.totalRemainingPer100, 2)} c/100"
                },
                help = "Suma total de dólares que vas a cobrar de acá al vencimiento: todos los cupones pendientes más la devolución del capital.",
            )
            StatTile(
                label = "Ganancia total",
                value = Fmt.signedUsd(netGainUsd),
                accent = if (netGainUsd >= 0L) Emerald else Rose,
                modifier = Modifier.weight(1f),
                caption = "${Fmt.signedPercent(netGainPct, 2)} $basisLabel",
                help = "Total a cobrar al vencimiento (cupones + capital) menos tu inversión.",
            )
        }
        ThinDivider()
        KeyValueRow(
            "Suma de cupones (${analysis.upcomingFlows.size})",
            "${Fmt.usd(analysis.totalRemainingCouponsUsdCents)} (US$ ${Fmt.number(analysis.totalRemainingCouponsPer100, 2)} c/100)",
        )
        KeyValueRow(
            "Cobro final / capital",
            "${Fmt.usd(analysis.totalRemainingAmortizationUsdCents)} (US$ ${Fmt.number(analysis.totalRemainingAmortizationPer100, 2)} c/100)",
        )
        KeyValueRow(
            "Total a cobrar (cupones + final)",
            Fmt.usd(analysis.totalRemainingUsdCents),
        )
        if (mep != null && mep > 0.0) {
            val totalArsCents = kotlin.math.round(analysis.totalRemainingUsdCents * mep).toLong()
            KeyValueRow("Total a cobrar en ARS (al MEP)", "≈ ${Fmt.ars(totalArsCents)}")
        }
        ThinDivider()
        val investmentText = if (holding.currency == CurrencyCode.ARS && holding.costCents > 0L) {
            "${Fmt.usd(baseCostUsd)} (${Fmt.ars(holding.costCents)})"
        } else {
            Fmt.usd(baseCostUsd)
        }
        KeyValueRow(
            if (analysis.purchaseCostUsdCents != null) "Tu inversión (valor de compra)" else "Tu inversión (valor actual)",
            investmentText,
        )
        KeyValueRow(
            "Ganancia neta a vencimiento ($basisLabel)",
            "${Fmt.signedUsd(netGainUsd)} (${Fmt.signedPercent(netGainPct, 2)})",
        )
        if (mep != null && mep > 0.0) {
            val gainArsCents = kotlin.math.round(netGainUsd * mep).toLong()
            KeyValueRow("Ganancia neta en ARS (al MEP)", "≈ ${Fmt.signedArs(gainArsCents)}")
        }
        if (analysis.hasDistinctPurchaseCost) {
            KeyValueRow(
                "Ganancia restante s/ valor actual",
                "${Fmt.signedUsd(analysis.gainToMaturityFromMarketUsdCents)} (${Fmt.signedPercent(analysis.gainToMaturityFromMarketPercent, 2)})",
            )
        }
    }
}

@Composable
private fun BondMetricsCard(analysis: SovereignBondAnalysis) {
    SmartCard {
        SectionHeader(
            title = "Rentabilidad y paridad",
            subtitle = "Comparativa a precio actual de mercado vs. a tu valor de compra (${Fmt.longDate(DateUtils.today())})",
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "TIR actual (mercado)",
                value = analysis.tirPercent?.let { Fmt.percent(it, 2) } ?: "—",
                accent = if ((analysis.tirPercent ?: 0.0) >= 0.0) Emerald else Rose,
                modifier = Modifier.weight(1f),
                caption = "Precio US$ ${Fmt.number(analysis.cleanPricePer100, 2)}",
                help = "Tasa interna de retorno anual efectiva calculada sobre la valuación actual de mercado.",
            )
            StatTile(
                label = "Paridad actual",
                value = Fmt.percent(analysis.parityPercent, 1),
                accent = parityColor(analysis.parityPercent),
                modifier = Modifier.weight(1f),
                caption = "Sucio US$ ${Fmt.number(analysis.dirtyPricePer100, 2)}",
                help = "Precio sucio actual dividido el valor técnico. Por debajo de 100 cotiza bajo la par.",
            )
        }
        if (analysis.purchaseCleanPricePer100 != null) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(
                    label = "TIR de compra (costo)",
                    value = analysis.purchaseTirPercent?.let { Fmt.percent(it, 2) } ?: "—",
                    accent = if ((analysis.purchaseTirPercent ?: 0.0) >= 0.0) Emerald else Rose,
                    modifier = Modifier.weight(1f),
                    caption = if (analysis.hasDistinctPurchaseCost) {
                        "Compra US$ ${Fmt.number(analysis.purchaseCleanPricePer100, 2)}"
                    } else {
                        "Igual al valor actual"
                    },
                    help = "Tasa interna de retorno anual efectiva calculada sobre tu valor de compra (Yield on Cost).",
                )
                StatTile(
                    label = "Paridad de compra",
                    value = analysis.purchaseParityPercent?.let { Fmt.percent(it, 1) } ?: "—",
                    accent = parityColor(analysis.purchaseParityPercent ?: analysis.parityPercent),
                    modifier = Modifier.weight(1f),
                    caption = "Sucio US$ ${Fmt.number(analysis.purchaseDirtyPricePer100 ?: analysis.dirtyPricePer100, 2)}",
                    help = "Paridad implícita al precio al que compraste el bono.",
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Valor técnico",
                value = Fmt.number(analysis.technicalValuePer100, 3),
                accent = Sky,
                modifier = Modifier.weight(1f),
                help = "Residual + interés corrido, por cada 100 nominales.",
            )
            StatTile(
                label = "Cupón corrido",
                value = Fmt.number(analysis.accruedInterestPer100, 3),
                accent = Amber,
                modifier = Modifier.weight(1f),
                help = "Interés devengado desde el último cupón hasta hoy.",
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Renta anual",
                value = analysis.currentYieldPercent?.let { Fmt.percent(it, 2) } ?: "—",
                accent = Violet,
                modifier = Modifier.weight(1f),
                caption = analysis.purchaseCurrentYieldPercent?.takeIf { analysis.hasDistinctPurchaseCost }?.let {
                    "Compra ${Fmt.percent(it, 2)}"
                },
                help = "Cupones de los próximos 12 meses divididos el precio limpio.",
            )
            StatTile(
                label = "Duration mod.",
                value = analysis.durationYears?.let { Fmt.number(it, 2) } ?: "—",
                accent = TextMuted,
                modifier = Modifier.weight(1f),
                help = "Sensibilidad del precio a cambios de tasa, en años.",
            )
        }
        ThinDivider()
        KeyValueRow("Precio sucio actual", "US$ ${Fmt.number(analysis.dirtyPricePer100, 3)}")
        if (analysis.purchaseDirtyPricePer100 != null && analysis.hasDistinctPurchaseCost) {
            KeyValueRow("Precio sucio de compra", "US$ ${Fmt.number(analysis.purchaseDirtyPricePer100, 3)}")
        }
        KeyValueRow("Total por cobrar (c/100)", "US$ ${Fmt.number(analysis.totalRemainingPer100, 3)}")
    }
}

@Composable
private fun NextPaymentCard(analysis: SovereignBondAnalysis) {
    val next = analysis.upcomingFlows.firstOrNull() ?: return
    val days = ChronoUnit.DAYS.between(DateUtils.today(), next.date)
    SmartCard {
        SectionHeader(
            title = "Próximo cobro (en USD)",
            subtitle = when {
                days < 0L -> "Pago vencido"
                days == 0L -> "Cobra hoy"
                days == 1L -> "Cobra mañana"
                else -> "Faltan $days días"
            },
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    Fmt.longDate(next.date),
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = PlexMono),
                    color = Amber,
                )
                Text(
                    "US$ ${Fmt.number(next.couponPer100, 4)} cupón · US$ ${Fmt.number(next.amortizationPer100, 4)} amort.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    Fmt.usd(next.totalAmountCents),
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = PlexMono),
                    color = Emerald,
                )
                val mep = analysis.mepRateUsed
                if (mep != null && mep > 0.0) {
                    val approxArsCents = kotlin.math.round(next.totalAmountCents * mep).toLong()
                    Text(
                        "≈ ${Fmt.ars(approxArsCents)} al MEP",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = PlexMono),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "total a cobrar",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        ThinDivider()
        KeyValueRow("Cupón (c/100)", "US$ ${Fmt.number(next.couponPer100, 4)}")
        KeyValueRow("Amortización (c/100)", "US$ ${Fmt.number(next.amortizationPer100, 4)}")
        KeyValueRow("Total por 100 VN", "US$ ${Fmt.number(next.totalPer100, 4)}")
    }
}

@Composable
private fun BondFlowRow(flow: BondCashFlow, mepRateUsed: Double?) {
    val amount = Fmt.usd(flow.totalAmountCents)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            Fmt.longDate(flow.date),
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = PlexMono),
            color = if (flow.isPaid) MaterialTheme.colorScheme.onSurfaceVariant else Amber,
            modifier = Modifier.width(92.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                "Cupón US$ ${Fmt.number(flow.couponPer100, 4)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (flow.amortizationPer100 > 0.0) {
                Text(
                    "Amort. US$ ${Fmt.number(flow.amortizationPer100, 4)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Sky,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                amount,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = PlexMono),
                color = Emerald,
            )
            val subText = if (mepRateUsed != null && mepRateUsed > 0.0) {
                val arsCents = kotlin.math.round(flow.totalAmountCents * mepRateUsed).toLong()
                "≈ ${Fmt.ars(arsCents)} · ${Fmt.number(flow.totalPer100, 2)}/100"
            } else {
                "US$ ${Fmt.number(flow.totalPer100, 4)} / 100"
            }
            Text(
                subText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun parityColor(parity: Double): androidx.compose.ui.graphics.Color = when {
    parity >= 100.0 -> Emerald
    parity >= 85.0 -> Amber
    else -> Rose
}
