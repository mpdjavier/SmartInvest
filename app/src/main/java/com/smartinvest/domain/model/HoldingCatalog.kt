package com.smartinvest.domain.model

import java.time.LocalDate
import java.util.Locale

data class MarketPreset(
    val label: String,
    val symbol: String,
    val name: String,
    val assetType: AssetType,
    val currency: CurrencyCode,
    val quoteUnit: QuoteUnit,
    val marketKey: String,
    val maturityDate: LocalDate? = null,
)

data class HoldingDescriptor(
    val symbol: String,
    val name: String,
    val assetType: AssetType,
    val currency: CurrencyCode,
    val quoteUnit: QuoteUnit,
    val marketKey: String,
    val source: MarketSource,
    val maturityDate: LocalDate? = null,
)

object HoldingCatalog {

    private val lecapPattern = Regex("""^[ST]\d{2}[A-Z]\d$""")
    private val sovereignBondPattern = Regex("""^(AL|GD|AE|AO|BP|TX|T2X|TZX)\d{2}D?$""")

    val presets: List<MarketPreset> = listOf(
        MarketPreset(
            label = "SPY (CEDEAR)",
            symbol = "SPY",
            name = "SPDR S&P 500 CEDEAR",
            assetType = AssetType.CEDEAR,
            currency = CurrencyCode.ARS,
            quoteUnit = QuoteUnit.PER_UNIT,
            marketKey = "rava:SPY",
        ),
        MarketPreset(
            label = "Adcap Balanceado III",
            symbol = "ADCAP-BAL3",
            name = "Adcap Balanceado III - Clase A",
            assetType = AssetType.FCI,
            currency = CurrencyCode.ARS,
            quoteUnit = QuoteUnit.PER_UNIT,
            marketKey = "cafci:1402:4070",
        ),
        MarketPreset(
            label = "S30N6 (LECAP)",
            symbol = "S30N6",
            name = "Letra del Tesoro S30N6",
            assetType = AssetType.LECAP,
            currency = CurrencyCode.ARS,
            quoteUnit = QuoteUnit.PER_100_NOMINAL,
            marketKey = "rava:S30N6",
        ),
        MarketPreset(
            label = "T15E7 (BONCAP)",
            symbol = "T15E7",
            name = "Bono del Tesoro T15E7",
            assetType = AssetType.LECAP,
            currency = CurrencyCode.ARS,
            quoteUnit = QuoteUnit.PER_100_NOMINAL,
            marketKey = "rava:T15E7",
            maturityDate = LocalDate.of(2027, 1, 15),
        ),
        MarketPreset(
            label = "AO27 (Bono USD en $)",
            symbol = "AO27",
            name = "Bonar 2027 6% USD",
            assetType = AssetType.SOVEREIGN_BOND,
            currency = CurrencyCode.ARS,
            quoteUnit = QuoteUnit.PER_100_NOMINAL,
            marketKey = "rava:AO27",
            maturityDate = LocalDate.of(2027, 10, 29),
        ),
        MarketPreset(
            label = "AO27D (Bono USD)",
            symbol = "AO27D",
            name = "Bonar 2027 6% U\$S",
            assetType = AssetType.SOVEREIGN_BOND,
            currency = CurrencyCode.USD,
            quoteUnit = QuoteUnit.PER_100_NOMINAL,
            marketKey = "rava:AO27D",
            maturityDate = LocalDate.of(2027, 10, 29),
        ),
        MarketPreset(
            label = "AL30 (Bono USD en $)",
            symbol = "AL30",
            name = "Bono USD 2030 Ley Arg.",
            assetType = AssetType.SOVEREIGN_BOND,
            currency = CurrencyCode.ARS,
            quoteUnit = QuoteUnit.PER_100_NOMINAL,
            marketKey = "rava:AL30",
            maturityDate = LocalDate.of(2030, 7, 9),
        ),
        MarketPreset(
            label = "AL30D (Bono USD)",
            symbol = "AL30D",
            name = "Bono USD 2030 Ley Arg. U\$S",
            assetType = AssetType.SOVEREIGN_BOND,
            currency = CurrencyCode.USD,
            quoteUnit = QuoteUnit.PER_100_NOMINAL,
            marketKey = "rava:AL30D",
            maturityDate = LocalDate.of(2030, 7, 9),
        ),
        MarketPreset(
            label = "GD30D (Global USD)",
            symbol = "GD30D",
            name = "Global 2030 Ley NY U\$S",
            assetType = AssetType.SOVEREIGN_BOND,
            currency = CurrencyCode.USD,
            quoteUnit = QuoteUnit.PER_100_NOMINAL,
            marketKey = "rava:GD30D",
            maturityDate = LocalDate.of(2030, 7, 9),
        ),
        MarketPreset(
            label = "GD35D (Global USD)",
            symbol = "GD35D",
            name = "Global 2035 Ley NY U\$S",
            assetType = AssetType.SOVEREIGN_BOND,
            currency = CurrencyCode.USD,
            quoteUnit = QuoteUnit.PER_100_NOMINAL,
            marketKey = "rava:GD35D",
            maturityDate = LocalDate.of(2035, 7, 10),
        ),
        MarketPreset(
            label = "Dólares USA (Caja USD)",
            symbol = "DOLARUSA",
            name = "Dólares USA (Caja)",
            assetType = AssetType.CASH_USD,
            currency = CurrencyCode.USD,
            quoteUnit = QuoteUnit.PER_UNIT,
            marketKey = "",
        ),
        MarketPreset(
            label = "Money Market Pesos",
            symbol = "MM-PESOS",
            name = "FCI Money Market Pesos",
            assetType = AssetType.FCI,
            currency = CurrencyCode.ARS,
            quoteUnit = QuoteUnit.PER_UNIT,
            marketKey = "cafci:798:1982",
        ),
    )

    private val bySymbol = presets.associateBy { it.symbol.uppercase(Locale.ROOT) }

    fun resolveSymbol(rawSymbol: String, speciesName: String = ""): String {
        val sym = rawSymbol.trim().uppercase(Locale.ROOT)
        val spec = speciesName.trim().uppercase(Locale.ROOT)

        if (sym == "ADCAP-BAL3" ||
            spec.contains("ADCAP") && (spec.contains("BALANCEADO") || spec.contains("4070")) ||
            sym.contains("4070")
        ) {
            return "ADCAP-BAL3"
        }
        if (sym == "MM" || sym == "MM-PESOS" || spec.startsWith("MM ")) {
            return "MM-PESOS"
        }
        if (sym == "DOLARUSA" || sym == "DOLARES" || sym == "U$" || sym == "USD" ||
            spec.contains("DOLARUSA") || spec.contains("DOLARES USA")
        ) {
            return "DOLARUSA"
        }
        if (sym.isNotBlank()) return sym

        // Fallback: first alphanumeric token from species name.
        val token = spec.split(Regex("""[\s\-/]+""")).firstOrNull { it.length >= 2 } ?: "ACTIVO"
        return token.take(16)
    }

    fun resolveDescriptor(
        rawSymbol: String,
        speciesName: String = "",
        fallbackCurrency: CurrencyCode = CurrencyCode.ARS,
    ): HoldingDescriptor {
        val symbol = resolveSymbol(rawSymbol, speciesName)
        bySymbol[symbol]?.let { preset ->
            val source = when {
                preset.marketKey.startsWith("rava:", ignoreCase = true) -> MarketSource.RAVA
                preset.marketKey.startsWith("cafci:", ignoreCase = true) -> MarketSource.CAFCI
                else -> MarketSource.MANUAL
            }
            return HoldingDescriptor(
                symbol = preset.symbol,
                name = preset.name,
                assetType = preset.assetType,
                currency = preset.currency,
                quoteUnit = preset.quoteUnit,
                marketKey = preset.marketKey,
                source = source,
                maturityDate = preset.maturityDate,
            )
        }

        val upperSpec = speciesName.uppercase(Locale.ROOT)
        val isUsdTicker = symbol.endsWith("D") && symbol.length >= 4 && sovereignBondPattern.matches(symbol)
        val currency = if (isUsdTicker) CurrencyCode.USD else fallbackCurrency
        val assetType = when {
            upperSpec.contains("CEDEAR") -> AssetType.CEDEAR
            upperSpec.contains("FCI") || upperSpec.contains("CLASE ") || upperSpec.contains("FONDO") -> AssetType.FCI
            lecapPattern.matches(symbol) || upperSpec.contains("LETRA") -> AssetType.LECAP
            sovereignBondPattern.matches(symbol) || upperSpec.contains("BONO") -> AssetType.SOVEREIGN_BOND
            else -> AssetType.OTHER
        }
        val quoteUnit = when (assetType) {
            AssetType.LECAP, AssetType.SOVEREIGN_BOND -> QuoteUnit.PER_100_NOMINAL
            else -> QuoteUnit.PER_UNIT
        }
        val marketKey = if (assetType == AssetType.FCI || assetType == AssetType.CASH_USD) {
            ""
        } else {
            "rava:$symbol"
        }
        val source = if (marketKey.startsWith("rava:")) MarketSource.RAVA else MarketSource.MANUAL
        val cleanName = speciesName.trim().ifBlank { symbol }

        return HoldingDescriptor(
            symbol = symbol,
            name = cleanName,
            assetType = assetType,
            currency = currency,
            quoteUnit = quoteUnit,
            marketKey = marketKey,
            source = source,
        )
    }

    /**
     * Resolves a ticker typed by the user for a manual instrument. Known presets
     * (e.g. AO27D) auto-configure type, currency, quote unit and market key.
     * Unknown tickers keep pattern inference and fall back to the type/currency
     * explicitly chosen in the form.
     */
    fun resolveManualDescriptor(
        rawTicker: String,
        fallbackType: AssetType = AssetType.OTHER,
        fallbackCurrency: CurrencyCode = CurrencyCode.ARS,
    ): HoldingDescriptor {
        val symbol = rawTicker.trim().uppercase(Locale.ROOT)
        bySymbol[symbol]?.let { preset ->
            return resolveDescriptor(preset.symbol)
        }

        val inferred = resolveDescriptor(symbol, speciesName = "", fallbackCurrency = fallbackCurrency)
        val bondLike = inferred.assetType == AssetType.LECAP || inferred.assetType == AssetType.SOVEREIGN_BOND
        val isUsdSuffix = symbol.endsWith("D") && symbol.length >= 4 && sovereignBondPattern.matches(symbol)
        val finalType = when {
            inferred.assetType != AssetType.OTHER -> inferred.assetType
            fallbackType != AssetType.OTHER -> fallbackType
            else -> AssetType.OTHER
        }
        val finalCurrency = if (isUsdSuffix || (bondLike && symbol.endsWith("D") && symbol.length >= 4)) {
            CurrencyCode.USD
        } else {
            fallbackCurrency
        }
        val finalQuoteUnit = when (finalType) {
            AssetType.LECAP, AssetType.SOVEREIGN_BOND -> QuoteUnit.PER_100_NOMINAL
            else -> QuoteUnit.PER_UNIT
        }
        val marketKey = if (finalType == AssetType.CASH_USD || finalType == AssetType.FCI) {
            ""
        } else {
            "rava:$symbol"
        }
        return HoldingDescriptor(
            symbol = symbol,
            name = if (symbol.isBlank()) "Instrumento manual" else symbol,
            assetType = finalType,
            currency = finalCurrency,
            quoteUnit = finalQuoteUnit,
            marketKey = marketKey,
            source = if (marketKey.isNotBlank()) MarketSource.RAVA else MarketSource.MANUAL,
        )
    }

    fun isPer100Nominal(symbol: String, speciesName: String = ""): Boolean =
        resolveDescriptor(symbol, speciesName).quoteUnit == QuoteUnit.PER_100_NOMINAL
}
