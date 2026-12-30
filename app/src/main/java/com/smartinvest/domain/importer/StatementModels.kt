package com.smartinvest.domain.importer

import com.smartinvest.domain.model.CurrencyCode
import java.time.LocalDate

enum class StatementSource(val label: String) {
    IEB("IEB+"),
    ECO_VALORES("Eco Valores"),
    BROKER_FILE("Planilla broker"),
    UNKNOWN("Desconocido"),
}

data class StatementFile(
    val fileName: String,
    val text: String,
)

data class StatementAssetMovement(
    val symbol: String,
    val speciesName: String,
    val date: LocalDate,
    /** Positive for buys / subscriptions / opening positions; negative for sales / redemptions / amortizations. */
    val signedAmountCents: Long,
    val operationCode: String,
    val quantity: Double?,
    val price: Double?,
    val currency: CurrencyCode,
    val source: StatementSource,
)

data class StatementPosition(
    val symbol: String,
    val label: String,
    val date: LocalDate,
    val quantity: Double?,
    val price: Double?,
    val valueCents: Long,
    val currency: CurrencyCode,
    val source: StatementSource,
)

data class StatementQuote(
    val symbol: String,
    val speciesName: String,
    val date: LocalDate,
    val price: Double,
    val currency: CurrencyCode,
    val source: StatementSource,
)

data class StatementFxHint(
    val rate: Double,
    val date: LocalDate,
)

data class ParsedStatement(
    val source: StatementSource,
    val fileName: String,
    val assetMovements: List<StatementAssetMovement> = emptyList(),
    val positions: List<StatementPosition> = emptyList(),
    val quotes: List<StatementQuote> = emptyList(),
    val fxHint: StatementFxHint? = null,
    val warnings: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
)
