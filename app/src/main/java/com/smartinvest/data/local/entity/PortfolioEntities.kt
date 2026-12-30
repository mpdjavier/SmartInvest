package com.smartinvest.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.smartinvest.domain.model.AssetType
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.MarketSource
import com.smartinvest.domain.model.QuoteUnit

@Entity(
    tableName = "broker_movements",
    indices = [
        Index(value = ["fingerprint"], unique = true),
        Index(value = ["symbol"]),
        Index(value = ["dateEpochDay"]),
    ],
)
data class BrokerMovementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fingerprint: String,
    val symbol: String,
    val speciesName: String,
    val dateEpochDay: Long,
    val operationCode: String,
    val signedAmountCents: Long,
    val quantity: Double?,
    val price: Double?,
    val currency: CurrencyCode,
    val source: String,
    val fileName: String,
    val createdAt: Long,
)

@Entity(
    tableName = "instrument_quotes",
    indices = [
        Index(value = ["marketKey", "dateEpochDay"], unique = true),
        Index("marketKey"),
    ],
)
data class InstrumentQuoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val marketKey: String,
    val symbol: String,
    val source: MarketSource,
    val price: Double,
    val currency: CurrencyCode,
    val quoteUnit: QuoteUnit,
    val dateEpochDay: Long,
    val fetchedAt: Long,
)

@Entity(tableName = "fx_rates")
data class FxRateEntity(
    @PrimaryKey val house: String,
    val name: String,
    val buy: Double,
    val sell: Double,
    val updatedAt: Long,
)

@Entity(
    tableName = "manual_positions",
    indices = [
        Index(value = ["symbol"]),
        Index(value = ["marketKey"]),
    ],
)
data class ManualPositionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val symbol: String,
    val name: String,
    val assetType: AssetType,
    val currency: CurrencyCode,
    val quoteUnit: QuoteUnit,
    val marketKey: String,
    val source: MarketSource,
    val investedAmountCents: Long,
    val investedCurrency: CurrencyCode,
    val entryPrice: Double,
    val entryDateEpochDay: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "bank_movements",
    indices = [
        Index(value = ["fingerprint"], unique = true),
        Index(value = ["dateEpochDay"]),
        Index(value = ["category"]),
    ],
)
data class BankMovementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fingerprint: String,
    val source: String,
    val accountLabel: String,
    val dateEpochDay: Long,
    val description: String,
    val detail: String,
    val amountCents: Long,
    val currency: CurrencyCode,
    val category: String,
    val fileName: String,
    val createdAt: Long,
)

@Entity(
    tableName = "bank_statements",
    indices = [
        Index(value = ["fingerprint"], unique = true),
        Index(value = ["periodStartEpochDay"]),
    ],
)
data class BankStatementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fingerprint: String,
    val source: String,
    val accountLabel: String,
    val periodStartEpochDay: Long,
    val periodEndEpochDay: Long,
    val fileName: String,
    val movementCount: Int,
    val importedAt: Long,
)
