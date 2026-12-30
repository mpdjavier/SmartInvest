package com.smartinvest.domain.model

import java.time.LocalDate

/** Asset families the user can pick when adding a manual instrument. */
enum class ManualInstrumentType(val label: String) {
    BOND("Bono"),
    CEDEAR("CEDEAR"),
    FCI("FCI");

    fun toAssetType(): AssetType = when (this) {
        BOND -> AssetType.SOVEREIGN_BOND
        CEDEAR -> AssetType.CEDEAR
        FCI -> AssetType.FCI
    }
}

/**
 * Instrument loaded by hand (e.g. AO27D). The ticker auto-configures type,
 * currency, quote unit and market source through [HoldingCatalog]; the position
 * keeps the amount invested at [entryPrice] and is revalued with the latest
 * market quote when available.
 */
data class ManualPosition(
    val id: Long = 0,
    val symbol: String,
    val name: String,
    val assetType: AssetType,
    val currency: CurrencyCode,
    val quoteUnit: QuoteUnit,
    val marketKey: String,
    val source: MarketSource,
    /** Amount invested, expressed in [investedCurrency] cents. */
    val investedAmountCents: Long,
    val investedCurrency: CurrencyCode,
    /** Purchase price in the instrument currency and quote unit. */
    val entryPrice: Double,
    val entryDate: LocalDate,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)
