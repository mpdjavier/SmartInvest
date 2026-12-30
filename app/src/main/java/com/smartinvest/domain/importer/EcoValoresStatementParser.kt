package com.smartinvest.domain.importer

import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.HoldingCatalog
import java.time.LocalDate
import kotlin.math.abs

/**
 * Parses the Eco Valores "Detalle" PDF.
 *
 * `SSMF` rows are FCI subscriptions (no quantity/price in the PDF) and `LRSM` rows
 * are FCI redemptions (with cuotapartes quantity and VCP price per 1,000 cuotapartes).
 * Prices are normalized to per-1 cuotaparte so they align with CAFCI quotes.
 */
object EcoValoresStatementParser {

    private val movementRow = Regex(
        """^(\d{2}/\d{2}/\d{2})\s+(\d{2}/\d{2}/\d{2})\s+([A-Z]{4})\s+(\d+)\s*(.*)$""",
    )
    private val accountLine = Regex("""^(\d{4})[- ]([A-Z]+)$""")
    private val pageNumber = Regex("""^\d+/\d+$""")

    /**
     * First real money token: it always has a comma and two decimals. The species
     * name may end with a bare number (`BALANCEADO 3`), which must not be parsed
     * as the quantity.
     */
    private val moneyToken = Regex("""-?\d{1,3}(?:\.\d{3})*,\d{2}""")

    private data class PendingHeader(
        val date: LocalDate,
        val operation: String,
        val comprobante: String,
        val speciesLines: MutableList<String>,
        val tokens: MutableList<String>,
    )

    private class MovementBuilder(
        val date: LocalDate,
        val operation: String,
        val accountTag: String,
        val speciesLines: MutableList<String>,
    ) {
        var quantity: Double? = null
        var price: Double? = null
        var amountCents: Long = 0L
    }

    fun parse(rawText: String, fileName: String): ParsedStatement {
        val text = rawText.replace("\r\n", "\n").replace('\r', '\n')
        val builders = mutableListOf<MovementBuilder>()
        val warnings = mutableListOf<String>()
        var accountTag = ""
        var pending: PendingHeader? = null
        var appendable: MovementBuilder? = null

        fun finalizePending() {
            val header = pending ?: return
            pending = null
            if (header.tokens.isEmpty()) {
                warnings += "No pude leer el importe de ${header.operation} del ${header.date}."
                return
            }
            val builder = MovementBuilder(
                date = header.date,
                operation = header.operation,
                accountTag = "",
                speciesLines = header.speciesLines.toMutableList(),
            )
            applyAmounts(builder, header.operation, header.tokens)
            if (builder.amountCents != 0L) builders += builder
        }

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || isNoise(line)) return@forEach

            val header = movementRow.find(line)
            if (header != null) {
                val operation = header.groupValues[3]
                if (operation == "SSMF" || operation == "LRSM") {
                    finalizePending()
                    appendable = null
                    val date = StatementParsing.parseDate(header.groupValues[2]) ?: return@forEach
                    val remainder = header.groupValues[5]
                    val moneyStart = moneyToken.find(remainder)?.range?.first
                    if (moneyStart != null) {
                        val speciesCore = StatementParsing.cleanDescription(
                            remainder.substring(0, moneyStart),
                        )
                        val tokens = StatementParsing.amountTokens(remainder.substring(moneyStart))
                        val builder = MovementBuilder(
                            date = date,
                            operation = operation,
                            accountTag = accountTag,
                            speciesLines = mutableListOf(),
                        )
                        if (speciesCore.isNotBlank()) builder.speciesLines += speciesCore
                        applyAmounts(builder, operation, tokens)
                        if (builder.amountCents != 0L) builders += builder
                        appendable = builder
                    } else {
                        val species = mutableListOf<String>()
                        val inline = StatementParsing.cleanDescription(remainder)
                        if (inline.isNotBlank()) species += inline
                        pending = PendingHeader(
                            date = date,
                            operation = operation,
                            comprobante = header.groupValues[4],
                            speciesLines = species,
                            tokens = mutableListOf(),
                        )
                    }
                    return@forEach
                }
                finalizePending()
                appendable = null
                return@forEach
            }

            val accountMatch = accountLine.find(line)
            if (accountMatch != null) {
                accountTag = line
                pending?.speciesLines?.add(line)
                return@forEach
            }

            val activePending = pending
            if (activePending != null) {
                if (isNumericLine(line)) {
                    activePending.tokens += StatementParsing.amountTokens(line)
                    finalizePending()
                } else {
                    activePending.speciesLines += line
                }
                return@forEach
            }

            val activeAppendable = appendable
            if (activeAppendable != null && StatementParsing.normalize(line).startsWith("clase")) {
                activeAppendable.speciesLines += line
            }
        }
        finalizePending()

        val movements = builders
            .map { builder ->
                val species = buildSpecies(builder.accountTag, builder.speciesLines)
                val symbol = HoldingCatalog.resolveSymbol("", species)
                val normalizedPrice = normalizeFciUnitPrice(
                    quantity = builder.quantity,
                    rawPrice = builder.price,
                    amountCents = builder.amountCents,
                )
                StatementAssetMovement(
                    symbol = symbol,
                    speciesName = species,
                    date = builder.date,
                    signedAmountCents = builder.amountCents,
                    operationCode = builder.operation,
                    quantity = builder.quantity?.takeIf { it != 0.0 },
                    price = normalizedPrice,
                    currency = CurrencyCode.ARS,
                    source = StatementSource.ECO_VALORES,
                )
            }
            .sortedBy { it.date }

        // Extract latest known VCP quotes from LRSM rows as offline/fallback quotes.
        val quotes = movements
            .filter { it.price != null && it.price > 0.0 }
            .groupBy { it.symbol }
            .values
            .mapNotNull { list ->
                val latest = list.maxByOrNull { it.date } ?: return@mapNotNull null
                StatementQuote(
                    symbol = latest.symbol,
                    speciesName = latest.speciesName,
                    date = latest.date,
                    price = latest.price!!,
                    currency = latest.currency,
                    source = StatementSource.ECO_VALORES,
                )
            }

        if (movements.isEmpty()) {
            warnings += "Eco Valores no tiene suscripciones o rescates para importar."
        }

        return ParsedStatement(
            source = StatementSource.ECO_VALORES,
            fileName = fileName,
            assetMovements = movements,
            quotes = quotes,
            warnings = warnings,
        )
    }

    /**
     * Eco Valores reports FCI redemption prices per 1,000 cuotapartes (e.g. `5.579,15`
     * when unit VCP is `5.57915`). Normalize to per-1 cuotaparte when `qty * price / 1000`
     * matches the cash amount.
     */
    internal fun normalizeFciUnitPrice(
        quantity: Double?,
        rawPrice: Double?,
        amountCents: Long,
    ): Double? {
        val price = rawPrice?.takeIf { it > 0.0 } ?: return null
        val qty = quantity?.let { abs(it) }?.takeIf { it > 0.0 } ?: return price
        val amount = abs(amountCents) / 100.0
        if (amount <= 0.0) return price
        val errUnit = abs(qty * price - amount)
        val errPer1000 = abs(qty * (price / 1000.0) - amount)
        return if (errPer1000 < errUnit) price / 1000.0 else price
    }

    private fun applyAmounts(builder: MovementBuilder, operation: String, tokens: List<String>) {
        if (tokens.isEmpty()) return
        if (operation == "SSMF") {
            val amount = StatementParsing.parseCents(tokens.getOrNull(0)) ?: return
            builder.amountCents = abs(amount)
            builder.quantity = null
            builder.price = null
        } else {
            builder.quantity = StatementParsing.parseDecimal(tokens.getOrNull(0))
            builder.price = StatementParsing.parseDecimal(tokens.getOrNull(1))?.let { abs(it) }
            val amount = StatementParsing.parseCents(tokens.getOrNull(2)) ?: return
            builder.amountCents = -abs(amount)
        }
    }

    private fun buildSpecies(accountTag: String, speciesLines: List<String>): String {
        val cleaned = speciesLines
            .map { StatementParsing.cleanDescription(it) }
            .filter { it.isNotBlank() }
            .distinct()
        val parts = mutableListOf<String>()
        if (accountTag.isNotBlank() && cleaned.none { it.equals(accountTag, ignoreCase = true) }) {
            parts += accountTag
        }
        parts += cleaned
        return parts.joinToString(" ")
    }

    private fun isNumericLine(line: String): Boolean =
        line.none { it.isLetter() } && moneyToken.containsMatchIn(line)

    private fun isNoise(line: String): Boolean {
        if (pageNumber.matches(line)) return true
        val normalized = StatementParsing.normalize(line)
        return normalized.contains("de comitente") ||
            normalized.startsWith("nombre:") ||
            normalized.startsWith("pesos fecha") ||
            normalized.startsWith("desde fecha") ||
            normalized == "detalle" ||
            normalized.startsWith("liquida operado") ||
            normalized.startsWith("cpbt especie") ||
            normalized == "resumen" ||
            normalized.startsWith("concepto importe") ||
            normalized.contains("saldo anterior") ||
            normalized.contains("segun error") ||
            normalized.contains("res. cnv") ||
            normalized.contains("reglamentaciones de los mercados")
    }
}
