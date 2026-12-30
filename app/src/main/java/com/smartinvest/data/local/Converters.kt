package com.smartinvest.data.local

import androidx.room.TypeConverter
import com.smartinvest.domain.model.AssetType
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.MarketSource
import com.smartinvest.domain.model.QuoteUnit

class Converters {
    @TypeConverter fun fromCurrency(value: CurrencyCode): String = value.name
    @TypeConverter fun toCurrency(value: String): CurrencyCode =
        CurrencyCode.entries.firstOrNull { it.name == value } ?: CurrencyCode.ARS

    @TypeConverter fun fromAssetType(value: AssetType): String = value.name
    @TypeConverter fun toAssetType(value: String): AssetType =
        AssetType.entries.firstOrNull { it.name == value } ?: AssetType.OTHER

    @TypeConverter fun fromMarketSource(value: MarketSource): String = value.name
    @TypeConverter fun toMarketSource(value: String): MarketSource =
        MarketSource.entries.firstOrNull { it.name == value } ?: MarketSource.MANUAL

    @TypeConverter fun fromQuoteUnit(value: QuoteUnit): String = value.name
    @TypeConverter fun toQuoteUnit(value: String): QuoteUnit =
        QuoteUnit.entries.firstOrNull { it.name == value } ?: QuoteUnit.PER_UNIT
}
