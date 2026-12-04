@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.smartinvest.ui.investments

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartinvest.domain.engine.PortfolioReconciliationEngine
import com.smartinvest.domain.engine.PortfolioValuationEngine
import com.smartinvest.domain.engine.SovereignBondEngine
import com.smartinvest.domain.model.AssetType
import com.smartinvest.domain.model.CarryRiskBand
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.Holding
import com.smartinvest.domain.model.HoldingValuation
import com.smartinvest.domain.model.isHoldToMaturityBond
import com.smartinvest.domain.model.isSovereignUsdBond
import com.smartinvest.domain.usecase.PortfolioOverview
import com.smartinvest.ui.components.EmptyState
import com.smartinvest.ui.components.ChipRow
import com.smartinvest.ui.components.HeroAmountText
import com.smartinvest.ui.components.InfoBanner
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
import com.smartinvest.ui.theme.Violet
import com.smartinvest.ui.util.Fmt

private enum class PortfolioSectionTab(val label: String) {
    ASSETS("Mis activos"),
    PERFORMANCE("Rendimiento"),
    TOOLS("Macro y tasas"),
}

@Composable
fun InvestmentsScreen(
    onAddHolding: () -> Unit,
    onEditHolding: (Long) -> Unit,
    onOpenAnalytics: () -> Unit,
    onOpenSalary: () -> Unit,
    onOpenEmergency: () -> Unit,
    onOpenDailyInterest: () -> Unit = {},
    onOpenInstrumentDetail: (Long) -> Unit = {},
    onOpenHoldingDetail: (Long) -> Unit = {},
    onOpenRebalancing: () -> Unit = {},
    onOpenReconciliation: () -> Unit = {},
    onOpenFundEvaluator: () -> Unit = {},
    onOpenComparaTasas: () -> Unit = {},
    onOpenRem: () -> Unit = {},
    onOpenBondDetail: (Long) -> Unit = {},
    onOpenDollarSeasonality: () -> Unit = {},
    viewModel: InvestmentsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val overview = state.overview
    var selectedTab by remember { mutableStateOf(PortfolioSectionTab.ASSETS) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Cartera", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Activos, rendimiento y herramientas macro",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onOpenReconciliation) {
                    Icon(
                        Icons.Rounded.Edit,
                        contentDescription = "Ajustar saldos",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = viewModel::refreshMarket, enabled = !state.isWorking) {
                    if (state.isWorking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Emerald,
                        )
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Actualizar", tint = Emerald)
                    }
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

        item { ValuationCard(overview) }

        item {
            SmartCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    StatTile(
                        label = "En pesos",
                        value = Fmt.compact(overview?.valuation?.arsAssetsCents ?: 0),
                        caption = Fmt.percent(overview?.valuation?.pesoSharePercent),
                        accent = Emerald,
                        modifier = Modifier.weight(1f),
                        help = "Activos en pesos puros (FCI en pesos y LECAP/BONCAP). " +
                            "No incluye CEDEARs (SPY) ni bonos soberanos (AO27/AO27D), que computan como dolarizados.",
                    )
                    StatTile(
                        label = "En dólares",
                        value = Fmt.compact(overview?.valuation?.usdAssetsArsCents ?: 0),
                        caption = Fmt.percent(overview?.valuation?.dollarSharePercent),
                        accent = Sky,
                        modifier = Modifier.weight(1f),
                        help = "Exposición dolarizada expresada en pesos al MEP actual: incluye activos en USD (AO27D), " +
                            "CEDEARs (SPY), bonos en pesos (AO27) y FCI en dólares (MP-USD).",
                    )
                    StatTile(
                        label = "Interés mes",
                        value = Fmt.compact(overview?.valuation?.monthlyInterestCents ?: 0),
                        caption = "Prom. × 30d",
                        accent = Amber,
                        modifier = Modifier.weight(1f),
                        help = "Promedio de los intereses diarios del mes multiplicado por 30 días.",
                    )
                }
            }
        }

        item {
            ChipRow(
                options = PortfolioSectionTab.entries,
                selected = selectedTab,
                label = { it.label },
                onSelect = { selectedTab = it },
            )
        }

        when (selectedTab) {
            PortfolioSectionTab.ASSETS -> {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onAddHolding,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Agregar activo", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = onOpenReconciliation,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) {
                            Icon(Icons.Rounded.Edit, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Ajustar saldos", maxLines = 1, softWrap = false)
                        }
                    }
                }

                val valuations = overview?.valuation?.holdings.orEmpty()
                val mepRate = overview?.valuation?.mepRate ?: 1_000.0
                val walletHoldings = state.holdings.filter { it.isWallet }
                val investableHoldings = state.holdings.filterNot { it.isWallet }
                val bondHoldings = investableHoldings.filter { it.isSovereignUsdBond() }
                val otherHoldings = investableHoldings.filterNot { it.isSovereignUsdBond() }

                if (walletHoldings.isNotEmpty()) {
                    item {
                        SectionHeader(
                            title = "Billetera / FCI T+0",
                            subtitle = "Cuenta transaccional de liquidez diaria (excluida de costo/ganancia y carry)",
                        )
                    }
                    items(walletHoldings.size) { index ->
                        val rawHolding = walletHoldings[index]
                        val valuation = valuations.firstOrNull { it.holding.id == rawHolding.id }
                        val holding = valuation?.holding ?: rawHolding
                        HoldingRow(
                            holding = holding,
                            valueArsCents = valuation?.valueArsCents ?: holding.currentValueCents,
                            mepRate = mepRate,
                            dailyInterestCents = valuation?.dailyInterestCents ?: 0L,
                            onOpenDetail = { onOpenHoldingDetail(holding.id) },
                            onOpenEvolution = { onOpenInstrumentDetail(holding.id) },
                            onEdit = { onEditHolding(holding.id) },
                        )
                    }
                }

                if (bondHoldings.isNotEmpty()) {
                    item {
                        SectionHeader(
                            title = "Bonos soberanos USD",
                            subtitle = "Flujos, TIR y cobros en dólares",
                            actionLabel = "Estacionalidad",
                            onAction = onOpenDollarSeasonality,
                        )
                    }
                    item {
                        SovereignBondsSummaryCard(
                            bondHoldings = bondHoldings,
                            mepRate = mepRate,
                        )
                    }
                    items(bondHoldings.size) { index ->
                        val rawHolding = bondHoldings[index]
                        val valuation = valuations.firstOrNull { it.holding.id == rawHolding.id }
                        val holding = valuation?.holding ?: rawHolding
                        HoldingRow(
                            holding = holding,
                            valueArsCents = valuation?.valueArsCents ?: holding.currentValueCents,
                            mepRate = mepRate,
                            dailyInterestCents = valuation?.dailyInterestCents ?: 0L,
                            onOpenDetail = { onOpenBondDetail(holding.id) },
                            onOpenEvolution = { onOpenInstrumentDetail(holding.id) },
                            onEdit = { onEditHolding(holding.id) },
                        )
                    }
                }

                item {
                    SectionHeader(
                        title = "Letras y activos",
                        subtitle = "LECAP, BONCAP, FCI, CEDEAR y MEP",
                    )
                }

                if (otherHoldings.isEmpty()) {
                    item {
                        EmptyState(
                            icon = Icons.AutoMirrored.Rounded.ShowChart,
                            title = "Sin activos cargados",
                            message = "Cargá LECAP/BONCAP, bonos, CEDEARs o dólares MEP con su valuación y vencimiento.",
                        )
                    }
                } else {
                    items(otherHoldings.size) { index ->
                        val rawHolding = otherHoldings[index]
                        val valuation = valuations.firstOrNull { it.holding.id == rawHolding.id }
                        val holding = valuation?.holding ?: rawHolding
                        HoldingRow(
                            holding = holding,
                            valueArsCents = valuation?.valueArsCents ?: holding.currentValueCents,
                            mepRate = mepRate,
                            dailyInterestCents = valuation?.dailyInterestCents ?: 0L,
                            onOpenDetail = { onOpenHoldingDetail(holding.id) },
                            onOpenEvolution = { onOpenInstrumentDetail(holding.id) },
                            onEdit = { onEditHolding(holding.id) },
                        )
                    }
                }
            }

            PortfolioSectionTab.PERFORMANCE -> {
                item {
                    SmartCard {
                        SectionHeader(
                            title = "Intereses día a día",
                            subtitle = "Devengamiento diario por activo, FCI y bonos a finish",
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatTile(
                                label = "Interés hoy",
                                value = Fmt.signedArs(overview?.analytics?.dailyInterestCents ?: 0L),
                                caption = "día actual",
                                accent = Emerald,
                                modifier = Modifier.weight(1f),
                            )
                            StatTile(
                                label = "Proyección 30d",
                                value = Fmt.signedArs(overview?.analytics?.monthlyInterestCents ?: 0L),
                                caption = "prom. × 30 días",
                                accent = Amber,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = onOpenDailyInterest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.Insights, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Ver detalle de intereses día a día")
                        }
                    }
                }

                item {
                    SmartCard {
                        SectionHeader(
                            title = "Evolución y analítica",
                            subtitle = "Rendimiento de cartera (7d, 30d, YTD) y cotizaciones históricas",
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatTile(
                                label = "Últimos 7 días",
                                value = Fmt.signedPercent(overview?.analytics?.change7d?.percent),
                                caption = Fmt.signedArs(overview?.analytics?.change7d?.gainCents ?: 0L),
                                accent = windowColor(overview?.analytics?.change7d?.percent),
                                modifier = Modifier.weight(1f),
                            )
                            StatTile(
                                label = "Últimos 30 días",
                                value = Fmt.signedPercent(overview?.analytics?.change30d?.percent),
                                caption = Fmt.signedArs(overview?.analytics?.trailing30dGainCents ?: 0L),
                                accent = windowColor(overview?.analytics?.change30d?.percent),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = onOpenAnalytics,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Insights, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Analítica", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { onOpenInstrumentDetail(0L) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ShowChart, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Cotizaciones", maxLines = 1)
                            }
                        }
                    }
                }
            }

            PortfolioSectionTab.TOOLS -> {
                item { RebalanceCard(overview, onOpenRebalancing) }

                item {
                    SmartCard {
                        SectionHeader(
                            title = "Tasas, FCI y dólar",
                            subtitle = "Comparadores para decidir dónde colocar pesos o cuándo dolarizar",
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = viewModel::syncRates,
                                enabled = !state.isWorking,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.TrendingUp, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sincronizar TNA", maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(
                                onClick = onOpenComparaTasas,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                            ) {
                                Icon(Icons.Rounded.Insights, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("ComparaTasas", maxLines = 1, softWrap = false)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = onOpenFundEvaluator,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                            ) {
                                Icon(Icons.Rounded.Insights, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Evaluador FCI", maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(
                                onClick = onOpenRem,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.TrendingUp, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Comparador REM", maxLines = 1, softWrap = false)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onOpenDollarSeasonality,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.TrendingUp, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Estacionalidad del dólar · comprar o vender",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                item {
                    SmartCard {
                        SectionHeader(
                            title = "Planificación y liquidez",
                            subtitle = "Distribución del próximo sueldo y protocolo de rescate",
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = onOpenSalary,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.TrendingUp, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Repartir sueldo", maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(
                                onClick = onOpenEmergency,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                            ) {
                                Text("Rescate emergencia", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ValuationCard(overview: PortfolioOverview?) {
    val valuation = overview?.valuation
    SmartCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "PATRIMONIO TOTAL",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            MetricPill(
                text = if (valuation?.mepIsEstimated != false) "MEP estimado" else "MEP en vivo",
                color = if (valuation?.mepIsEstimated != false) Amber else Sky,
            )
        }
        Spacer(Modifier.height(6.dp))
        HeroAmountText(
            text = Fmt.ars(valuation?.totalArsCents ?: 0),
        )
        Text(
            Fmt.usd(valuation?.totalUsdCents ?: 0),
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = PlexMono),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(Modifier.height(12.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MetricPill(
                text = "7d ${Fmt.signedPercent(overview?.analytics?.change7d?.percent)}",
                color = windowColor(overview?.analytics?.change7d?.percent),
            )
            MetricPill(
                text = "30d ${Fmt.signedPercent(overview?.analytics?.change30d?.percent)}",
                color = windowColor(overview?.analytics?.change30d?.percent),
            )
            MetricPill(
                text = "YTD ${Fmt.signedPercent(overview?.analytics?.ytd?.percent)}",
                color = windowColor(overview?.analytics?.ytd?.percent),
            )
        }
        ThinDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val dailyInterest = valuation?.dailyInterestCents ?: 0L
            StatTile(
                label = "Interés / día",
                value = Fmt.signedArs(dailyInterest),
                accent = if (dailyInterest >= 0) Emerald else Rose,
                modifier = Modifier.weight(1f),
                help = "Interés del día calculado con la metodología de Intereses día a día " +
                    "(capitalización diaria y variación de cuotapartes/mercado).",
            )
            StatTile(
                label = "Ganancia no realizada",
                value = Fmt.signedArs(valuation?.unrealizedGainCents ?: 0),
                accent = when {
                    (valuation?.unrealizedGainCents ?: 0) >= 0 -> Emerald
                    else -> Rose
                },
                modifier = Modifier.weight(1f),
                help = "Diferencia entre el valor actual de tus activos y lo que pagaste " +
                    "por ellos. No es plata realizada hasta que vendas la posición.",
            )
        }
    }
}

@Composable
private fun RebalanceCard(data: PortfolioOverview?, onOpenRebalancing: () -> Unit) {
    val overview = data ?: return
    val advice = overview.rebalance
    val macro = overview.macro
    val riskColor = riskColor(macro.band)
    SmartCard {
        SectionHeader(
            title = "Rebalanceo elástico",
            subtitle = "Cartera invertible · objetivo ${Fmt.percent(advice.targetPesoPercent, 0)} en pesos · banda ±${Fmt.percent(advice.tolerancePp, 0)}",
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "ÍNDICE DE CARRY",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        macro.score.toString(),
                        style = MaterialTheme.typography.titleLarge,
                        color = riskColor,
                    )
                    Text(
                        " / 100",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }
            }
            TagPill("${macro.band.emoji} ${macro.band.label}", riskColor)
        }
        Spacer(Modifier.height(8.dp))
        LinearBar(fraction = macro.score / 100f, color = riskColor, height = 7)
        Spacer(Modifier.height(8.dp))
        Text(
            macro.suggestion,
            style = MaterialTheme.typography.bodySmall,
            color = riskColor,
        )
        val guardrail = macro.liquidityGuardrail
        if (macro.countryRiskCeilingActive || !guardrail.isSatisfied) {
            Spacer(Modifier.height(6.dp))
            Text(
                buildString {
                    if (macro.countryRiskCeilingActive) {
                        append("Techo AMARILLO por riesgo país (${macro.countryRiskPoints} pts")
                        if (macro.countryRiskTrendActive) {
                            append(" · 30 días ${Fmt.pp(macro.countryRisk30dChange.toDouble())}")
                        }
                        append("). ")
                    }
                    if (!guardrail.isSatisfied) {
                        append("Guardarraíl de liquidez: ")
                        append(guardrail.detail)
                    }
                }.trim(),
                style = MaterialTheme.typography.bodySmall,
                color = Amber,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = "Pesos",
                value = Fmt.percent(advice.pesoPercent),
                caption = Fmt.compact(overview.investableValuation.arsAssetsCents),
                accent = Emerald,
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = "Dólares",
                value = Fmt.percent(advice.dollarPercent),
                caption = Fmt.compact(overview.investableValuation.usdAssetsArsCents),
                accent = Sky,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        LinearBar(
            fraction = (advice.pesoPercent / 100.0).toFloat(),
            color = if (advice.isOutOfBand) Amber else Emerald,
        )
        Spacer(Modifier.height(10.dp))
        InfoBanner(
            advice.suggestedAction,
            color = if (advice.isOutOfBand) Amber else Emerald,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onOpenRebalancing, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Insights, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Abrir asistente macro y próximo sueldo")
        }
    }
}

private fun riskColor(band: CarryRiskBand): Color = when (band) {
    CarryRiskBand.LOW -> Emerald
    CarryRiskBand.MODERATE -> Amber
    CarryRiskBand.HIGH -> Rose
}

@Composable
private fun SovereignBondsSummaryCard(
    bondHoldings: List<Holding>,
    mepRate: Double,
) {
    val bondMep = if (mepRate > 1_100.0) mepRate else 1_600.0
    val analyses = bondHoldings.mapNotNull { SovereignBondEngine.analyze(it, mepRate = bondMep) }
    if (analyses.isEmpty()) return

    val totalInvestedUsdCents = analyses.sumOf { it.purchaseCostUsdCents ?: it.currentValueUsdCents }
    val totalCouponsUsdCents = analyses.sumOf { it.totalRemainingCouponsUsdCents }
    val totalCapitalUsdCents = analyses.sumOf { it.totalRemainingAmortizationUsdCents }
    val totalCollectUsdCents = analyses.sumOf { it.totalRemainingUsdCents }
    val totalGainUsdCents = totalCollectUsdCents - totalInvestedUsdCents
    val totalGainPct = if (totalInvestedUsdCents > 0L) {
        totalGainUsdCents.toDouble() / totalInvestedUsdCents.toDouble() * 100.0
    } else {
        null
    }

    SmartCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            StatTile(
                label = "Inversión bonos",
                value = Fmt.usd(totalInvestedUsdCents),
                caption = "Capital invertido",
                accent = Amber,
                modifier = Modifier.weight(1f),
                help = "Capital total invertido (a valor de compra) en tus bonos soberanos USD.",
            )
            StatTile(
                label = "Total a cobrar",
                value = Fmt.usd(totalCollectUsdCents),
                caption = "Cupones + capital",
                accent = Sky,
                modifier = Modifier.weight(1f),
                help = "Suma de todos los cupones pendientes más el cobro final de capital al vencimiento.",
            )
        }
        ThinDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            StatTile(
                label = "Ganancia a vto.",
                value = Fmt.signedUsd(totalGainUsdCents),
                caption = "${Fmt.signedPercent(totalGainPct, 2)} sobre inversión",
                accent = if (totalGainUsdCents >= 0L) Emerald else Rose,
                modifier = Modifier.weight(1f),
                help = "Total a cobrar (cupones + capital) menos tu inversión total.",
            )
            StatTile(
                label = "Desglose cobros",
                value = Fmt.usd(totalCouponsUsdCents),
                caption = "Cupones · Final ${Fmt.usd(totalCapitalUsdCents)}",
                accent = Emerald,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun HoldingRow(
    holding: Holding,
    valueArsCents: Long,
    mepRate: Double,
    dailyInterestCents: Long,
    onOpenDetail: () -> Unit,
    onOpenEvolution: () -> Unit,
    onEdit: () -> Unit,
) {
    val color = assetColor(holding.assetType)
    val safeMep = mepRate.takeIf { it > 0.0 } ?: 1_000.0
    val valueUsdCents = if (holding.currency == CurrencyCode.USD) {
        holding.currentValueCents
    } else {
        kotlin.math.round(valueArsCents / safeMep).toLong()
    }
    val typeLabel = when {
        holding.isWallet -> "Billetera"
        holding.assetType == AssetType.SOVEREIGN_BOND -> "Bono USD"
        else -> holding.assetType.label
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onOpenDetail)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    PortfolioReconciliationEngine.displayLabel(holding),
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = PlexMono),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TagPill(typeLabel, color)
            }
            Spacer(Modifier.height(2.dp))
            Text(
                holding.name.ifBlank { holding.assetType.label },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                if (holding.currency == CurrencyCode.USD) {
                    Fmt.usd(holding.currentValueCents)
                } else {
                    Fmt.ars(valueArsCents)
                },
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = PlexMono),
                maxLines = 1,
                softWrap = false,
            )
            Text(
                if (holding.currency == CurrencyCode.USD) {
                    "≈ ${Fmt.ars(valueArsCents)}"
                } else {
                    "≈ ${Fmt.usd(valueUsdCents)}"
                },
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = PlexMono),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private fun windowColor(percent: Double?): Color = when {
    percent == null -> Sky
    percent >= 0 -> Emerald
    else -> Rose
}

private fun assetColor(type: AssetType): Color = when (type) {
    AssetType.LECAP, AssetType.BONCAP -> Emerald
    AssetType.BOND, AssetType.DOLAR_MEP -> Sky
    AssetType.SOVEREIGN_BOND -> Emerald
    AssetType.FCI -> Violet
    AssetType.CEDEAR, AssetType.CRYPTO -> Amber
    AssetType.OTHER -> Sky
}
