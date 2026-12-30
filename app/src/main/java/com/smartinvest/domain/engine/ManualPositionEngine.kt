package com.smartinvest.domain.engine

import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.Holding
import com.smartinvest.domain.model.ManualPosition
import kotlin.math.roundToLong

/**
 * Converts a manually entered position into the same [Holding] shape used for
 * broker-derived holdings, so valuation, quotes and statistics treat both alike.
 */
object ManualPositionEngine {

    /** Cost expressed in the instrument's own currency. */
    fun investedInInstrumentCents(position: ManualPosition, mepRate: Double): Long {
        if (position.investedCurrency == position.currency) return position.investedAmountCents
        val mep = mepRate.takeIf { it > 0.0 } ?: 1.0
        return when {
            position.currency == CurrencyCode.USD && position.investedCurrency == CurrencyCode.ARS ->
                (position.investedAmountCents / mep).roundToLong()
            position.currency == CurrencyCode.ARS && position.investedCurrency == CurrencyCode.USD ->
                (position.investedAmountCents * mep).roundToLong()
            else -> position.investedAmountCents
        }
    }

    /** Nominal/units acquired at [ManualPosition.entryPrice], given the invested amount. */
    fun quantity(position: ManualPosition, mepRate: Double): Double {
        val price = position.entryPrice.takeIf { it > 0.0 } ?: return 0.0
        val costCents = investedInInstrumentCents(position, mepRate)
        return (costCents / 100.0) * position.quoteUnit.factor / price
    }

    fun toHolding(position: ManualPosition, mepRate: Double): Holding = Holding(
        symbol = position.symbol,
        name = position.name,
        assetType = position.assetType,
        currency = position.currency,
        quantity = quantity(position, mepRate),
        quantityEstimated = true,
        costCents = investedInInstrumentCents(position, mepRate),
        marketKey = position.marketKey,
        source = position.source,
        quoteUnit = position.quoteUnit,
        brokerLabel = "Manual",
        lastMovementDate = position.entryDate,
        movementCount = 0,
        fallbackPrice = position.entryPrice.takeIf { it > 0.0 },
        fallbackPriceDate = position.entryDate,
        maturityDate = com.smartinvest.domain.model.HoldingCatalog.resolveManualDescriptor(
            rawTicker = position.symbol,
            fallbackType = position.assetType,
            fallbackCurrency = position.currency,
        ).maturityDate,
        manualPositionId = position.id,
    )
}
