package com.smartinvest.domain.model

import java.time.LocalDate

enum class CurrencyCode(val symbol: String) {
    ARS("$"),
    USD("US$"),
}

enum class AssetType(val label: String) {
    CEDEAR("CEDEAR"),
    FCI("FCI"),
    LECAP("LECAP / Bono $"),
    SOVEREIGN_BOND("Bono USD"),
    CASH_USD("Caja USD"),
    OTHER("Otro"),
}

enum class MarketSource(val label: String) {
    MANUAL("Manual"),
    RAVA("Rava"),
    CAFCI("CAFCI"),
}

enum class QuoteUnit(val factor: Double, val label: String) {
    PER_UNIT(1.0, "Por unidad"),
    PER_100_NOMINAL(100.0, "Cada 100 VN"),
}

data class StoredBrokerMovement(
    val id: Long = 0,
    val fingerprint: String,
    val symbol: String,
    val speciesName: String,
    val date: LocalDate,
    val operationCode: String,
    /** Positive = capital deployed (buy / subscription / opening position); negative = proceeds (sell / redemption / amortization). */
    val signedAmountCents: Long,
    /** Positive = units acquired; negative = units sold/amortized; null when statement omitted quantity (e.g. FCI SSMF). */
    val quantity: Double?,
    /** Normalized unit price (for FCIs per 1 cuotaparte; for bonds/LECAPs per 100 VN; for stocks/CEDEARs per unit). */
    val price: Double?,
    val currency: CurrencyCode,
    val source: String,
    val fileName: String,
    val createdAt: Long = 0L,
)

data class Holding(
    val symbol: String,
    val name: String,
    val assetType: AssetType,
    val currency: CurrencyCode,
    val quantity: Double,
    val quantityEstimated: Boolean = false,
    val costCents: Long,
    val realizedGainCents: Long = 0L,
    val dividendsUsdCents: Long = 0L,
    val marketKey: String = "",
    val source: MarketSource = MarketSource.MANUAL,
    val quoteUnit: QuoteUnit = QuoteUnit.PER_UNIT,
    val brokerLabel: String = "",
    val lastMovementDate: LocalDate? = null,
    val movementCount: Int = 0,
    /** Last known trade/snapshot price in the holding's currency and quoteUnit. */
    val fallbackPrice: Double? = null,
    val fallbackPriceDate: LocalDate? = null,
    /** Optional maturity date for fixed-income instruments (used by the liquidity guardrail). */
    val maturityDate: LocalDate? = null,
    /** Non-null when the position was entered manually instead of derived from broker movements. */
    val manualPositionId: Long? = null,
) {
    val isManual: Boolean get() = manualPositionId != null
}

data class InstrumentQuote(
    val id: Long = 0,
    val marketKey: String,
    val symbol: String,
    val source: MarketSource,
    val price: Double,
    val currency: CurrencyCode,
    val quoteUnit: QuoteUnit,
    val date: LocalDate,
    val fetchedAt: Long,
)

data class FxRate(
    val house: String,
    val name: String,
    val buy: Double,
    val sell: Double,
    val updatedAt: Long,
) {
    val mid: Double get() = if (buy > 0 && sell > 0) (buy + sell) / 2.0 else maxOf(buy, sell)
}

data class HoldingValuation(
    val holding: Holding,
    val valueArsCents: Long,
    val valueUsdCents: Long,
    val costArsCents: Long,
    val unrealizedGainArsCents: Long,
    val unrealizedGainPercent: Double,
    val weightPercent: Double,
    val latestQuote: InstrumentQuote?,
    val effectivePrice: Double?,
    val isQuoteStale: Boolean,
    val isDollarExposure: Boolean,
    /** Annualized average TNA computed over the last ~7 calendar days of quotes, when available. */
    val tna7dPercent: Double? = null,
    val tna7dDays: Int? = null,
)

data class BrokerBreakdown(
    val brokerLabel: String,
    val valueArsCents: Long,
    val valueUsdCents: Long,
    val weightPercent: Double,
    val holdingCount: Int,
)

data class AssetTypeBreakdown(
    val assetType: AssetType,
    val valueArsCents: Long,
    val valueUsdCents: Long,
    val weightPercent: Double,
)

data class ClosedPositionSummary(
    val symbol: String,
    val name: String,
    val brokerLabel: String,
    val realizedGainArsCents: Long,
    val closedDate: LocalDate,
)

data class PortfolioStats(
    val periodStart: LocalDate? = null,
    val periodEnd: LocalDate = LocalDate.now(),
    val periodDays: Int = 0,
    val periodMonths: Double = 0.0,
    val totalGainArsCents: Long = 0L,
    val totalGainUsdCents: Long = 0L,
    val unrealizedGainArsCents: Long = 0L,
    val realizedGainArsCents: Long = 0L,
    val dividendsUsdCents: Long = 0L,
    val netInvestedArsCents: Long = 0L,
    val averageCapitalArsCents: Long = 0L,
    val totalReturnPercent: Double = 0.0,
    val monthlyAverageGainArsCents: Long = 0L,
    val monthlyAverageGainUsdCents: Long = 0L,
    val monthlyAverageReturnPercent: Double = 0.0,
    val annualizedReturnPercent: Double = 0.0,
    val portfolioTna7dPercent: Double? = null,
    val totalBuysArsCents: Long = 0L,
    val totalSellsArsCents: Long = 0L,
    val movementCount: Int = 0,
    val closedPositions: List<ClosedPositionSummary> = emptyList(),
)

data class PortfolioValuation(
    val totalArsCents: Long,
    val totalUsdCents: Long,
    val totalCostArsCents: Long,
    val arsExposureCents: Long,
    val usdExposureArsCents: Long,
    val usdExposurePercent: Double,
    val mepRate: Double,
    val isMepEstimated: Boolean,
    val holdings: List<HoldingValuation>,
    val byBroker: List<BrokerBreakdown> = emptyList(),
    val byAssetType: List<AssetTypeBreakdown> = emptyList(),
    val stats: PortfolioStats = PortfolioStats(),
)
