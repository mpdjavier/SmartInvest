package com.smartinvest.domain.importer

import com.smartinvest.domain.model.BrokerOperation
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.HoldingCatalog
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Parses the IEB+ "Resumen de Cuenta" PDF.
 *
 * Extracts:
 * 1. Opening positions from the first `POSICION AL <fecha>` block (when the statement
 *    contains both an opening and closing `POSICION AL` block) as [BrokerOperation.INICIO]
 *    movements so holdings bought before the 3-month window keep their full quantity and
 *    start-of-period cost basis.
 * 2. Trading, amortization (`RTA`), and USD dividend (`DIV`) rows from `MOVIMIENTOS POR ESPECIE`,
 *    joining ARS cash amounts by comprobante number from `DETALLE DE MOVIMIENTOS`.
 * 3. USD cash coupons (`RTA` rows in `DETALLE DE MOVIMIENTOS` that pay USD cash without
 *    reducing nominal quantity, e.g. AO27 coupons).
 * 4. Closing positions, fallback quotes and implicit FX rate from the last `POSICION AL <fecha>`.
 */
object IebStatementParser {

    private val detailRow = Regex(
        """^(\d{2}/\d{2}/\d{2})(?:\s+(\d{2}/\d{2}/\d{2}))?\s+([A-Z]{2,5})\s+(\d+)\s+(.+)$""",
    )
    private val speciesRow = Regex(
        """^(\d{2}/\d{2}/\d{2})\s+(\d{2}/\d{2}/\d{2})\s+([A-Z]{2,5})\s+(\d+)\s+(.+)$""",
    )
    private val speciesHeader = Regex("""^([A-Z0-9]{2,12})\s+(.+)$""")
    private val positionHeader = Regex(
        """(?m)^\s*POSICION AL\s+(\d{2}/\d{2}/\d{2})""",
        RegexOption.IGNORE_CASE,
    )

    private val buyOperations = setOf("CPRA", "LSFW", "SSMF")
    private val sellOperations = setOf("VTAS", "LRFW", "LRSM")

    private data class DetailEntry(
        val date: LocalDate,
        val operation: String,
        val comprobante: String,
        val remainder: String,
        val arsAmountCents: Long?,
        val usdCouponCents: Long?,
    )

    private data class PositionBlock(
        val date: LocalDate,
        val positions: List<StatementPosition>,
        val fxRate: Double?,
    )

    fun parse(rawText: String, fileName: String): ParsedStatement {
        val text = rawText.replace("\r\n", "\n").replace('\r', '\n')
        val start = text.indexOf("MOVIMIENTOS POR ESPECIE", ignoreCase = true)
        val positionBlocks = parseAllPositionBlocks(text)

        if (start < 0 && positionBlocks.isEmpty()) {
            return ParsedStatement(
                source = StatementSource.IEB,
                fileName = fileName,
                errors = listOf("No encontré secciones de movimientos ni posiciones en el resumen de IEB+."),
            )
        }

        val warnings = mutableListOf<String>()
        val movements = mutableListOf<StatementAssetMovement>()

        // If the report has both an opening and a closing POSICION AL block, seed opening balances.
        val hasOpeningBlock = positionBlocks.size >= 2
        if (hasOpeningBlock) {
            val opening = positionBlocks.first()
            opening.positions.forEach { pos ->
                val qty = pos.quantity ?: return@forEach
                if (qty <= 1e-6) return@forEach
                val signedCents = if (pos.currency == CurrencyCode.USD) {
                    (qty * 100.0).roundToLong()
                } else {
                    abs(pos.valueCents)
                }
                movements += StatementAssetMovement(
                    symbol = HoldingCatalog.resolveSymbol(pos.symbol, pos.label),
                    speciesName = pos.label,
                    date = opening.date,
                    signedAmountCents = signedCents,
                    operationCode = BrokerOperation.INICIO,
                    quantity = qty,
                    price = pos.price?.takeIf { it > 0.0 },
                    currency = pos.currency,
                    source = StatementSource.IEB,
                )
            }
        }

        val detailEntries = parseDetailEntries(text)
        val detailByComprobante = detailEntries.associateBy { it.comprobante }
        val consumedComprobantes = mutableSetOf<String>()

        if (start >= 0) {
            val end = text.indexOf("DETALLE DE COMISIONES", start, ignoreCase = true)
            val section = if (end > start) text.substring(start, end) else text.substring(start)

            var currentSymbol = ""
            var currentSpecies = ""

            section.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty() || isNoise(line)) return@forEach

                val row = speciesRow.find(line)
                if (row != null) {
                    val operation = row.groupValues[3]
                    if (currentSymbol.isBlank()) return@forEach
                    val date = StatementParsing.parseDate(row.groupValues[1]) ?: return@forEach
                    val comprobante = row.groupValues[4]
                    val remainder = row.groupValues[5]
                    val tokens = StatementParsing.amountTokens(remainder)

                    when {
                        operation == "DIV" && currentSymbol == "DOLARUSA" -> {
                            // e.g. `02/11/26 02/11/26 DIV 478980 EFECT 8549 TENENCIA CAJA VALORES 11.70 13.43`
                            // Tokens include the numeric IDs from detail ("8549") followed by qty ("11.70") and saldo ("13.43").
                            val decimalTokens = tokens.filter { it.contains('.') || it.contains(',') }
                            val qty = decimalTokens.firstOrNull()?.let(StatementParsing::parseDecimal)
                            if (qty != null && qty > 0.0) {
                                consumedComprobantes += comprobante
                                movements += StatementAssetMovement(
                                    symbol = "DOLARUSA",
                                    speciesName = currentSpecies,
                                    date = date,
                                    signedAmountCents = (qty * 100.0).roundToLong(),
                                    operationCode = BrokerOperation.DIV,
                                    quantity = qty,
                                    price = 1.0,
                                    currency = CurrencyCode.USD,
                                    source = StatementSource.IEB,
                                )
                            }
                            return@forEach
                        }

                        operation == "RTA" -> {
                            // Amortization row in MOVIMIENTOS POR ESPECIE, e.g.:
                            // `30/11/26 30/11/26 RTA 520795 AMORT 9368 TENENCIA CAJA VALORES 2,964,509.00- 129.888`
                            val decimalTokens = tokens.filter { it.contains('.') || it.contains(',') }
                            val quantity = decimalTokens.firstOrNull()?.let(StatementParsing::parseDecimal)
                            val price = decimalTokens.getOrNull(1)?.let(StatementParsing::parseDecimal)
                            if (quantity == null || abs(quantity) <= 1e-6) return@forEach
                            consumedComprobantes += comprobante
                            val signedQty = -abs(quantity)
                            val absoluteAmount = detailByComprobante[comprobante]?.arsAmountCents
                                ?: deriveAmountCents(currentSymbol, currentSpecies, quantity, price)
                            if (absoluteAmount <= 0L) return@forEach
                            movements += StatementAssetMovement(
                                symbol = currentSymbol,
                                speciesName = currentSpecies,
                                date = date,
                                signedAmountCents = -absoluteAmount,
                                operationCode = BrokerOperation.AMORT,
                                quantity = signedQty,
                                price = price?.let { abs(it) },
                                currency = CurrencyCode.ARS,
                                source = StatementSource.IEB,
                            )
                            return@forEach
                        }

                        operation in buyOperations || operation in sellOperations -> {
                            val quantity = tokens.firstOrNull()?.let(StatementParsing::parseDecimal)
                            val price = tokens.getOrNull(1)?.let(StatementParsing::parseDecimal)
                            if (quantity == null) {
                                warnings += "No pude leer la cantidad de $currentSymbol el $date."
                                return@forEach
                            }
                            consumedComprobantes += comprobante
                            val isBuy = operation in buyOperations
                            val signedQuantity = when {
                                quantity < 0.0 -> quantity
                                isBuy -> quantity
                                else -> -quantity
                            }
                            val absoluteAmount = detailByComprobante[comprobante]?.arsAmountCents
                                ?: deriveAmountCents(currentSymbol, currentSpecies, quantity, price)
                            if (absoluteAmount <= 0L) {
                                warnings += "No pude leer el importe de $currentSymbol (comprobante $comprobante)."
                                return@forEach
                            }
                            movements += StatementAssetMovement(
                                symbol = currentSymbol,
                                speciesName = currentSpecies,
                                date = date,
                                signedAmountCents = if (isBuy) absoluteAmount else -absoluteAmount,
                                operationCode = if (isBuy) BrokerOperation.COMPRA else BrokerOperation.VENTA,
                                quantity = signedQuantity,
                                price = price?.let { abs(it) },
                                currency = CurrencyCode.ARS,
                                source = StatementSource.IEB,
                            )
                            return@forEach
                        }
                    }
                }

                if (isSpeciesHeader(line)) {
                    val match = speciesHeader.find(line)
                    if (match != null) {
                        val rawSymbol = match.groupValues[1]
                        val cleanLine = StatementParsing.cleanDescription(line)
                        currentSymbol = HoldingCatalog.resolveSymbol(rawSymbol, cleanLine)
                        currentSpecies = cleanLine
                    }
                }
            }
        }

        // Unconsumed RTA cash coupons in USD (e.g. AO27 coupon paying +2.40 USD into caja USD).
        detailEntries.forEach { entry ->
            if (entry.operation == "RTA" && entry.comprobante !in consumedComprobantes) {
                val usdCents = entry.usdCouponCents
                if (usdCents != null && usdCents > 0L) {
                    val issuerTicker = entry.remainder.trim().split(Regex("""\s+""")).firstOrNull().orEmpty()
                    movements += StatementAssetMovement(
                        symbol = "DOLARUSA",
                        speciesName = if (issuerTicker.isNotBlank()) "Renta USD ($issuerTicker)" else "Renta USD",
                        date = entry.date,
                        signedAmountCents = usdCents,
                        operationCode = BrokerOperation.RENTA,
                        quantity = usdCents / 100.0,
                        price = 1.0,
                        currency = CurrencyCode.USD,
                        source = StatementSource.IEB,
                    )
                }
            }
        }

        // If the statement has NO opening position block (e.g. annual export), strip pre-existing
        // orphan sales that brought quantity to <= 0 before the current active lot.
        val finalMovements = if (hasOpeningBlock) {
            movements
        } else {
            stripOrphanPreSales(movements)
        }

        val closingBlock = positionBlocks.lastOrNull()
        val closingPositions = closingBlock?.positions.orEmpty()
        val closingQuotes = closingPositions
            .filter { it.symbol != "DOLARUSA" && it.price != null && it.price > 0.0 }
            .map { pos ->
                StatementQuote(
                    symbol = HoldingCatalog.resolveSymbol(pos.symbol, pos.label),
                    speciesName = pos.label,
                    date = pos.date,
                    price = pos.price!!,
                    currency = pos.currency,
                    source = StatementSource.IEB,
                )
            }
        val fxHint = closingBlock?.fxRate?.takeIf { it > 0.0 }?.let {
            StatementFxHint(rate = it, date = closingBlock.date)
        }

        if (finalMovements.isEmpty() && closingPositions.isEmpty()) {
            warnings += "IEB+ no tiene movimientos ni posiciones para importar."
        }

        return ParsedStatement(
            source = StatementSource.IEB,
            fileName = fileName,
            assetMovements = finalMovements,
            positions = closingPositions,
            quotes = closingQuotes,
            fxHint = fxHint,
            warnings = warnings,
        )
    }

    /**
     * When a statement has no opening position block (for instance a full-year trade dump),
     * drops earlier lots whose running quantity hits <= 0 so old fully-sold positions are
     * not resurrected.
     */
    private fun stripOrphanPreSales(movements: List<StatementAssetMovement>): List<StatementAssetMovement> =
        movements
            .groupBy { it.symbol }
            .flatMap { (_, group) ->
                val sorted = group.sortedBy { it.date }
                val allHaveQty = sorted.isNotEmpty() && sorted.all { it.quantity != null && abs(it.quantity) > 1e-6 }
                if (!allHaveQty) return@flatMap sorted

                val active = mutableListOf<StatementAssetMovement>()
                var runningQty = 0.0
                for (mov in sorted) {
                    runningQty += mov.quantity ?: 0.0
                    if (runningQty <= 1e-4) {
                        runningQty = 0.0
                        active.clear()
                    } else {
                        active += mov
                    }
                }
                active
            }

    private fun parseDetailEntries(text: String): List<DetailEntry> {
        val entries = mutableListOf<DetailEntry>()
        val speciesStart = text.indexOf("MOVIMIENTOS POR ESPECIE", ignoreCase = true)
        val detailText = if (speciesStart > 0) text.substring(0, speciesStart) else text
        val lines = detailText.lines()
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            val match = detailRow.find(line)
            if (match == null) {
                i++
                continue
            }
            val date = StatementParsing.parseDate(match.groupValues[1])
            val operation = match.groupValues[3]
            val comprobante = match.groupValues[4]
            var remainder = match.groupValues[5]

            // Handle wrapped species line (e.g. "USD" + amounts on the continuation line).
            while (i + 1 < lines.size) {
                val next = lines[i + 1].trim()
                if (next.isEmpty() || detailRow.containsMatchIn(next) || isNoise(next) ||
                    StatementParsing.normalize(next).startsWith("saldo al")
                ) {
                    break
                }
                if (StatementParsing.amountTokens(remainder).none { it.contains('.') || it.contains(',') }) {
                    remainder = "$remainder $next"
                    i++
                } else {
                    break
                }
            }

            if (date != null && (operation in buyOperations || operation in sellOperations || operation == "RTA")) {
                val decimalTokens = StatementParsing.amountTokens(remainder)
                    .filter { it.contains('.') || it.contains(',') }
                val arsCents: Long?
                val usdCoupon: Long?
                if (operation == "RTA" && decimalTokens.size >= 2) {
                    val last = StatementParsing.parseCents(decimalTokens.last())
                    val prev = StatementParsing.parseCents(decimalTokens[decimalTokens.size - 2])
                    if (prev != null && prev < 0L && last != null && last > 0L) {
                        // Negative ARS fee + positive USD coupon (e.g. `1.95- 2.40`).
                        arsCents = abs(prev)
                        usdCoupon = last
                    } else {
                        arsCents = last?.let { abs(it) }
                        usdCoupon = null
                    }
                } else {
                    arsCents = StatementParsing.lastAmountCents(remainder)?.let { abs(it) }
                    usdCoupon = null
                }

                entries += DetailEntry(
                    date = date,
                    operation = operation,
                    comprobante = comprobante,
                    remainder = remainder,
                    arsAmountCents = arsCents?.takeIf { it > 0L },
                    usdCouponCents = usdCoupon,
                )
            }
            i++
        }
        return entries
    }

    private fun parseAllPositionBlocks(text: String): List<PositionBlock> {
        val matches = positionHeader.findAll(text).toList()
        if (matches.isEmpty()) return emptyList()
        return matches.mapNotNull { match ->
            val date = StatementParsing.parseDate(match.groupValues[1]) ?: return@mapNotNull null
            val sectionStart = match.range.last + 1
            val totalIndex = text.indexOf("TOTAL POSICION", sectionStart, ignoreCase = true)
            val section = if (totalIndex > sectionStart) {
                text.substring(sectionStart, totalIndex)
            } else {
                text.substring(sectionStart)
            }
            parsePositionSection(date, section)
        }
    }

    /**
     * Reads a `POSICION AL <fecha>` section. Handles both single-line rows and wrapped
     * multi-line rows (such as SPY whose `Cert.Deposito Argentino (Cedear)` / `Acciones`
     * detail wraps onto a second line before `CAJA VALORES <qty> <price> ...`).
     */
    private fun parsePositionSection(date: LocalDate, section: String): PositionBlock {
        val positions = mutableListOf<StatementPosition>()
        var dollarQuantity = 0.0
        var dollarValueCents = 0L
        var hasDollar = false
        var fxRate: Double? = null
        val pendingPrefix = mutableListOf<String>()

        section.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            val normalized = StatementParsing.normalize(line)
            if (isPositionNoise(normalized)) {
                pendingPrefix.clear()
                return@forEach
            }

            val lineTokens = line.split(Regex("""\s+"""))
            val parsedTail = extractSixTrailingNumbers(lineTokens)
            if (parsedTail == null) {
                pendingPrefix += line
                return@forEach
            }

            val (qty, price, pesosCents, usdCents) = parsedTail
            val combinedPrefix = buildList {
                addAll(pendingPrefix)
                val inlineHead = lineTokens.dropLast(6).joinToString(" ").trim()
                if (inlineHead.isNotEmpty()) add(inlineHead)
            }.joinToString(" ").trim()
            pendingPrefix.clear()

            val headTokens = combinedPrefix.split(Regex("""\s+""")).filter { it.isNotBlank() }
            if (headTokens.isEmpty()) return@forEach
            val firstToken = headTokens.first().uppercase(Locale.ROOT)
            val label = StatementParsing.cleanDescription(combinedPrefix)

            when (firstToken) {
                "DOLARES", "U$" -> {
                    dollarQuantity += qty
                    dollarValueCents += usdCents ?: (qty * 100.0).roundToLong()
                    hasDollar = true
                    if (price > 100.0) fxRate = price
                }
                "PESOS" -> Unit // ARS cash balance is not a tracked holding.
                else -> {
                    val symbol = HoldingCatalog.resolveSymbol(firstToken, label)
                    positions += StatementPosition(
                        symbol = symbol,
                        label = label.ifBlank { symbol },
                        date = date,
                        quantity = qty,
                        price = price,
                        valueCents = pesosCents,
                        currency = CurrencyCode.ARS,
                        source = StatementSource.IEB,
                    )
                }
            }
        }

        if (hasDollar && dollarQuantity > 0.0) {
            positions += StatementPosition(
                symbol = "DOLARUSA",
                label = "Dólares USA / Caja USD (IEB+)",
                date = date,
                quantity = dollarQuantity,
                price = 1.0,
                valueCents = dollarValueCents,
                currency = CurrencyCode.USD,
                source = StatementSource.IEB,
            )
        }
        return PositionBlock(date = date, positions = positions, fxRate = fxRate)
    }

    private data class TailNumbers(
        val quantity: Double,
        val price: Double,
        val pesosCents: Long,
        val usdCents: Long?,
    )

    private fun extractSixTrailingNumbers(tokens: List<String>): TailNumbers? {
        if (tokens.size < 6) return null
        val tail = tokens.takeLast(6)
        val qty = StatementParsing.parseDecimal(tail[0]) ?: return null
        val price = StatementParsing.parseDecimal(tail[1]) ?: return null
        val pesos = StatementParsing.parseCents(tail[2]) ?: return null
        // Verify tail[3] and tail[5] are also numeric percentages so text lines don't match.
        StatementParsing.parseDecimal(tail[3]) ?: return null
        val usd = StatementParsing.parseCents(tail[4]) ?: return null
        StatementParsing.parseDecimal(tail[5]) ?: return null
        return TailNumbers(qty, price, pesos, usd)
    }

    private fun isPositionNoise(normalized: String): Boolean =
        normalized.startsWith("especie detalle") ||
            normalized == "titulos privados locales" ||
            normalized == "renta fija en pesos" ||
            normalized == "renta fija en dolares" ||
            normalized == "cash" ||
            normalized.startsWith("total") ||
            normalized.startsWith("resultado") ||
            normalized.startsWith("le informamos") ||
            normalized.startsWith("resumen de cuenta") ||
            normalized.startsWith("comitente:") ||
            normalized.startsWith("desde fecha") ||
            normalized.startsWith("posicion al")

    private fun deriveAmountCents(symbol: String, species: String, quantity: Double, price: Double?): Long {
        val qty = abs(quantity)
        if (price == null || price == 0.0) {
            return if (symbol == "MM-PESOS") (qty * 100.0).roundToLong() else 0L
        }
        val value = if (HoldingCatalog.isPer100Nominal(symbol, species)) {
            qty * abs(price) / 100.0
        } else {
            qty * abs(price)
        }
        return (value * 100.0).roundToLong()
    }

    private fun isSpeciesHeader(line: String): Boolean {
        if (!speciesHeader.matches(line)) return false
        val normalized = StatementParsing.normalize(line)
        val ignored = listOf(
            "movimientos por especie",
            "fecha liq",
            "cantidad precio",
            "le informamos",
            "resumen de cuenta",
            "comitente",
            "desde fecha",
            "detalle de comisiones",
            "saldo al",
            "total",
        )
        return ignored.none { normalized.startsWith(it) }
    }

    private fun isNoise(line: String): Boolean {
        val normalized = StatementParsing.normalize(line)
        return normalized.startsWith("fecha liq") ||
            normalized.startsWith("cantidad precio") ||
            normalized.startsWith("le informamos") ||
            normalized.startsWith("resumen de cuenta") ||
            normalized.startsWith("comitente:") ||
            normalized.startsWith("desde fecha") ||
            normalized.startsWith("movimientos por especie") ||
            normalized.startsWith("saldo al") ||
            normalized.startsWith("detalle de comisiones")
    }
}
