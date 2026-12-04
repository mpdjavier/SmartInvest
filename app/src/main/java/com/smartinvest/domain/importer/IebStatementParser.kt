package com.smartinvest.domain.importer

import com.smartinvest.domain.engine.BrokerMovementImporter
import com.smartinvest.domain.engine.HoldingMovement
import com.smartinvest.domain.model.CurrencyCode
import java.util.Locale
import kotlin.math.abs

/**
 * Parses the IEB+ "Resumen de Cuenta" PDF.
 *
 * Trading rows live in `MOVIMIENTOS POR ESPECIE`, grouped under a species
 * header. Those rows carry quantity and price but not the cash amount, so the
 * amount is joined by comprobante number from `DETALLE DE MOVIMIENTOS`.
 *
 * The last `POSICION AL <fecha>` block provides the open positions and the USD
 * cash balance.
 *
 * Fully sold lots are removed with the same active-lot filter used by the rest
 * of the app, so re-importing an annual statement does not resurrect old
 * positions that no longer exist.
 */
object IebStatementParser {

    private val detailRow = Regex(
        """^(\d{2}/\d{2}/\d{2})(?:\s+(\d{2}/\d{2}/\d{2}))?\s+([A-Z]{2,5})\s+(\d+)\s+(.+)$""",
    )
    private val speciesRow = Regex(
        """^(\d{2}/\d{2}/\d{2})\s+(\d{2}/\d{2}/\d{2})\s+([A-Z]{2,5})\s+(\d+)\s+(.+)$""",
    )
    private val speciesHeader = Regex("""^([A-Z0-9]{2,12})\s+(.+)$""")
    // Anchored to the start of a line so `TOTAL POSICION AL ...` is not matched
    // as the beginning of a position block.
    private val positionHeader = Regex(
        """(?m)^\s*POSICION AL\s+(\d{2}/\d{2}/\d{2})""",
        RegexOption.IGNORE_CASE,
    )

    private val buyOperations = setOf("CPRA", "LSFW", "SSMF")
    private val sellOperations = setOf("VTAS", "LRFW", "LRSM")
    private val bondSymbols = setOf("T15E7", "S30N6", "AO27")

    fun parse(rawText: String, fileName: String): ParsedStatement {
        val text = rawText.replace("\r\n", "\n").replace('\r', '\n')
        val start = text.indexOf("MOVIMIENTOS POR ESPECIE", ignoreCase = true)
        if (start < 0) {
            return ParsedStatement(
                source = StatementSource.IEB,
                fileName = fileName,
                errors = listOf("No encontré la sección MOVIMIENTOS POR ESPECIE en el reporte de IEB."),
            )
        }
        val end = text.indexOf("DETALLE DE COMISIONES", start, ignoreCase = true)
        val section = if (end > start) text.substring(start, end) else text.substring(start)

        val detailAmounts = parseDetailAmounts(text)
        val movements = mutableListOf<StatementAssetMovement>()
        val warnings = mutableListOf<String>()

        var currentSymbol = ""
        var currentSpecies = ""

        section.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || isNoise(line)) return@forEach

            val row = speciesRow.find(line)
            if (row != null) {
                val operation = row.groupValues[3]
                if (operation !in buyOperations && operation !in sellOperations) return@forEach
                if (currentSymbol.isBlank()) return@forEach

                val date = StatementParsing.parseDate(row.groupValues[1]) ?: return@forEach
                val comprobante = row.groupValues[4]
                val remainder = row.groupValues[5]
                val tokens = StatementParsing.amountTokens(remainder)
                val quantity = tokens.firstOrNull()?.let(StatementParsing::parseDecimal)
                val price = tokens.getOrNull(1)?.let(StatementParsing::parseDecimal)
                if (quantity == null) {
                    warnings += "No pude leer la cantidad de $currentSymbol el $date."
                    return@forEach
                }

                val isBuy = operation in buyOperations
                val signedQuantity = when {
                    quantity < 0.0 -> quantity
                    isBuy -> quantity
                    else -> -quantity
                }
                val absoluteAmount = detailAmounts[comprobante]
                    ?: deriveAmountCents(currentSymbol, quantity, price)
                if (absoluteAmount <= 0L) {
                    warnings += "No pude leer el importe de $currentSymbol (comprobante $comprobante)."
                    return@forEach
                }

                movements += StatementAssetMovement(
                    symbol = currentSymbol,
                    speciesName = currentSpecies,
                    date = date,
                    signedAmountCents = if (isBuy) absoluteAmount else -absoluteAmount,
                    operationCode = if (isBuy) "COMPRA" else "VENTA",
                    quantity = signedQuantity,
                    price = price?.let { abs(it) },
                    currency = CurrencyCode.ARS,
                    source = StatementSource.IEB,
                )
                return@forEach
            }

            if (isSpeciesHeader(line)) {
                val match = speciesHeader.find(line)
                if (match != null) {
                    val rawSymbol = match.groupValues[1]
                    currentSymbol = when {
                        rawSymbol.equals("MM", ignoreCase = true) -> "MM-PESOS"
                        rawSymbol.equals("DOLARUSA", ignoreCase = true) -> "DOLARUSA"
                        else -> rawSymbol
                    }
                    currentSpecies = StatementParsing.cleanDescription(line)
                }
            }
        }

        // Apply the shared active-lot filter per species: older lots that are
        // fully sold must not be added again.
        val active = movements
            .groupBy { it.symbol }
            .flatMap { (_, group) ->
                val originals = group.sortedBy { it.date }
                val summary = BrokerMovementImporter.summarize(
                    originals.map { movement ->
                        HoldingMovement(
                            date = movement.date,
                            signedAmountCents = movement.signedAmountCents,
                            operationCode = movement.operationCode,
                            species = movement.speciesName,
                            quantity = movement.quantity,
                            price = movement.price,
                        )
                    },
                )
                summary.movements.map { movement ->
                    StatementAssetMovement(
                        symbol = originals.first().symbol,
                        speciesName = originals.first().speciesName,
                        date = movement.date,
                        signedAmountCents = movement.signedAmountCents,
                        operationCode = movement.operationCode,
                        quantity = movement.quantity,
                        price = movement.price,
                        currency = CurrencyCode.ARS,
                        source = StatementSource.IEB,
                    )
                }
            }

        if (active.isEmpty()) {
            warnings += "IEB no tiene movimientos de compra/venta activos para importar."
        }

        val positions = parsePositions(text)

        return ParsedStatement(
            source = StatementSource.IEB,
            fileName = fileName,
            assetMovements = active,
            positions = positions,
            warnings = warnings,
        )
    }

    private fun parseDetailAmounts(text: String): Map<String, Long> {
        val amounts = mutableMapOf<String, Long>()
        // The species section repeats the same comprobante numbers but only
        // carries quantity/price, so the cash amounts live before it.
        val speciesStart = text.indexOf("MOVIMIENTOS POR ESPECIE", ignoreCase = true)
        val detailText = if (speciesStart > 0) text.substring(0, speciesStart) else text
        detailText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            val match = detailRow.find(line) ?: return@forEach
            val operation = match.groupValues[3]
            if (operation !in buyOperations && operation !in sellOperations) return@forEach
            val comprobante = match.groupValues[4]
            val amount = StatementParsing.lastAmountCents(match.groupValues[5])
            if (amount != null && amount != 0L) {
                amounts[comprobante] = abs(amount)
            }
        }
        return amounts
    }

    /**
     * Reads the last `POSICION AL <fecha>` block. Security rows end with six
     * numeric columns: quantity, price, ARS value, ARS %, USD value and USD %.
     * The two USD cash rows (`DOLARES USA` and `U$`) are merged into one
     * `DOLARUSA` position.
     */
    private fun parsePositions(text: String): List<StatementPosition> {
        val matches = positionHeader.findAll(text).toList()
        if (matches.isEmpty()) return emptyList()
        val last = matches.last()
        val date = StatementParsing.parseDate(last.groupValues[1]) ?: return emptyList()
        val sectionStart = last.range.last + 1
        val totalIndex = text.indexOf("TOTAL POSICION", sectionStart, ignoreCase = true)
        val section = if (totalIndex > sectionStart) {
            text.substring(sectionStart, totalIndex)
        } else {
            text.substring(sectionStart)
        }

        val positions = mutableListOf<StatementPosition>()
        var dollarQuantity = 0.0
        var dollarValueCents = 0L
        var hasDollar = false

        section.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            val normalized = StatementParsing.normalize(line)
            if (isPositionNoise(normalized)) return@forEach

            val tokens = line.split(Regex("""\s+"""))
            if (tokens.size < 7) return@forEach
            val tail = tokens.takeLast(6)
            val quantity = StatementParsing.parseDecimal(tail[0]) ?: return@forEach
            val price = StatementParsing.parseDecimal(tail[1]) ?: return@forEach
            val pesosCents = StatementParsing.parseCents(tail[2]) ?: return@forEach
            val usdCents = StatementParsing.parseCents(tail[4])
            val symbol = tokens.first().uppercase(Locale.ROOT)
            val label = StatementParsing.cleanDescription(tokens.dropLast(6).joinToString(" "))

            when (symbol) {
                "DOLARES", "U$" -> {
                    dollarQuantity += quantity
                    dollarValueCents += usdCents ?: 0L
                    hasDollar = true
                }
                "PESOS" -> Unit // ARS cash is not a tracked holding.
                else -> {
                    positions += StatementPosition(
                        symbol = tokens.first(),
                        label = label.ifBlank { tokens.first() },
                        date = date,
                        quantity = quantity,
                        price = price,
                        valueCents = pesosCents,
                        currency = CurrencyCode.ARS,
                        source = StatementSource.IEB,
                    )
                }
            }
        }

        if (hasDollar) {
            positions += StatementPosition(
                symbol = "DOLARUSA",
                label = "Dólares USA / Caja USD (IEB)",
                date = date,
                quantity = dollarQuantity,
                price = 1.0,
                valueCents = dollarValueCents,
                currency = CurrencyCode.USD,
                source = StatementSource.IEB,
            )
        }
        return positions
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

    private fun deriveAmountCents(symbol: String, quantity: Double, price: Double?): Long {
        val qty = abs(quantity)
        if (price == null || price == 0.0) {
            return if (symbol == "MM-PESOS") (qty * 100.0).toLong() else 0L
        }
        val value = if (symbol in bondSymbols) qty * abs(price) / 100.0 else qty * abs(price)
        return (value * 100.0).toLong()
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
