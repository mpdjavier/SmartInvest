package com.smartinvest.domain.engine

import com.smartinvest.core.money.MoneyParser
import com.smartinvest.data.importer.XlsxReader
import com.smartinvest.domain.importer.EcoValoresStatementParser
import com.smartinvest.domain.model.BrokerMovementInput
import com.smartinvest.domain.model.BrokerOperation
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.HoldingCatalog
import org.jsoup.Jsoup
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

object BrokerMovementImporter {

    private val EXCEL_EPOCH: LocalDate = LocalDate.of(1899, 12, 30)
    private val DATE_DD_MM_YYYY = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val DATE_DD_MM_YY = DateTimeFormatter.ofPattern("dd/MM/yy")

    fun parseSpreadsheetBytes(bytes: ByteArray, fileName: String): List<BrokerMovementInput> {
        if (bytes.isEmpty()) return emptyList()
        val rowsBySheet = if (isZipArchive(bytes)) {
            runCatching { XlsxReader.read(bytes) }.getOrNull().orEmpty().map { it.rows }
        } else {
            val text = bytes.toString(Charsets.UTF_8).trimStart('\uFEFF').trim()
            if (text.isEmpty()) return emptyList()
            if (text.contains("<table", ignoreCase = true) || text.contains("<tr", ignoreCase = true)) {
                parseHtmlTables(text)
            } else {
                listOf(parseCsvRows(text))
            }
        }
        val source = detectSpreadsheetSource(fileName, rowsBySheet)
        return rowsBySheet.flatMap { rows -> parseTableRows(rows, source, fileName) }
    }

    fun buildFingerprint(
        symbol: String,
        date: LocalDate,
        operationCode: String,
        signedAmountCents: Long,
        quantity: Double?,
        price: Double?,
        source: String,
    ): String {
        val qtyKey = quantity?.let { String.format(Locale.US, "%.4f", it) } ?: "null"
        val priceKey = price?.let { String.format(Locale.US, "%.5f", it) } ?: "null"
        return listOf(
            symbol.trim().uppercase(Locale.ROOT),
            date.toString(),
            operationCode.trim().uppercase(Locale.ROOT),
            signedAmountCents.toString(),
            qtyKey,
            priceKey,
            source.trim().uppercase(Locale.ROOT),
        ).joinToString("|")
    }

    private fun detectSpreadsheetSource(fileName: String, sheets: List<List<List<String>>>): String {
        val lowerName = fileName.lowercase(Locale.ROOT)
        if (lowerName.contains("ieb")) return "IEB+"
        if (lowerName.contains("eco")) return "Eco Valores"
        val sample = sheets.flatten().take(20).flatten().joinToString(" ").lowercase(Locale.ROOT)
        return when {
            sample.contains("ssmf") || sample.contains("lrsm") || sample.contains("adcap") -> "Eco Valores"
            sample.contains("ieb") || sample.contains("comitente") -> "IEB+"
            else -> "Planilla broker"
        }
    }

    private fun isZipArchive(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()

    private fun parseHtmlTables(html: String): List<List<List<String>>> {
        val doc = Jsoup.parse(html)
        return doc.select("table").map { table ->
            table.select("tr").map { row ->
                row.select("th, td").map { it.text().replace('\u00A0', ' ').trim() }
            }
        }
    }

    private fun parseCsvRows(csv: String): List<List<String>> {
        val lines = csv.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size < 2) return emptyList()
        val sep = if (lines.first().count { it == ';' } >= lines.first().count { it == ',' }) ';' else ','
        return lines.map { line -> line.split(sep).map { it.trim().trim('"') } }
    }

    internal fun parseTableRows(
        rows: List<List<String>>,
        source: String = "Planilla broker",
        fileName: String = "",
    ): List<BrokerMovementInput> {
        val results = mutableListOf<BrokerMovementInput>()
        var headerMap: Map<String, Int>? = null

        for (cells in rows) {
            if (cells.size < 3) continue
            if (headerMap == null) {
                val lower = cells.map { it.lowercase(Locale.ROOT) }
                val opIdx = lower.indexOfFirst { it.contains("operaci") || it == "tipo" || it == "concepto" }
                val impIdx = lower.indexOfFirst {
                    it.contains("importe ars") || it == "importe" || it.contains("monto") || it.contains("neto")
                }
                val dateIdx = lower.indexOfFirst {
                    it.contains("operado") || it.contains("fecha emisi") || it.contains("fecha") || it.contains("liquida")
                }
                if (opIdx >= 0 && impIdx >= 0 && dateIdx >= 0) {
                    headerMap = mapOf(
                        "liquida" to lower.indexOfFirst { it.contains("liquida") },
                        "operado" to dateIdx,
                        "operacion" to opIdx,
                        "especie" to lower.indexOfFirst {
                            it.contains("especie") || it.contains("referencia") || it.contains("instrumento") || it.contains("ticker")
                        },
                        "cantidad" to lower.indexOfFirst {
                            it.contains("cantidad") || it.contains("nominal") || it.contains("cuotaparte")
                        },
                        "precio" to lower.indexOfFirst { it.contains("precio") || it.contains("cotizaci") },
                        "importe" to impIdx,
                    )
                }
                continue
            }

            val map = headerMap
            val rawOp = cellAt(cells, map["operacion"]).uppercase(Locale.ROOT).trim()
            val species = cellAt(cells, map["especie"]).trim()
            if (species.isBlank()) continue
            val upperSpecies = species.uppercase(Locale.ROOT)
            if (upperSpecies in setOf("CAUCION", "DOLAR", "ESPVS", "PESOS")) continue

            val isBuyOrSub = rawOp.startsWith("SSMF") ||
                rawOp.contains("SUSCRIP") ||
                rawOp.startsWith("COMPRA") ||
                rawOp.startsWith("CPA") ||
                rawOp.startsWith("CPRA")
            val isSellOrRedeem = rawOp.startsWith("LRSM") ||
                rawOp.contains("RESCATE") ||
                rawOp.startsWith("VENTA") ||
                rawOp.startsWith("VTA") ||
                rawOp.startsWith("AMORT")
            if (!isBuyOrSub && !isSellOrRedeem) continue

            val operadoStr = cellAt(cells, map["operado"]).ifBlank { cellAt(cells, map["liquida"]) }
            val date = parseFlexibleDate(operadoStr) ?: continue
            val rawAmountCents = parseSignedCents(cellAt(cells, map["importe"])) ?: continue
            if (rawAmountCents == 0L) continue

            val signedAmount = if (isBuyOrSub) abs(rawAmountCents) else -abs(rawAmountCents)
            val rawQty = parseDecimal(cellAt(cells, map["cantidad"]))
            val signedQty = rawQty?.takeIf { abs(it) > 1e-6 }?.let { q ->
                if (isBuyOrSub) abs(q) else -abs(q)
            }
            val rawPrice = parseDecimal(cellAt(cells, map["precio"]))?.takeIf { it > 0.0 }

            val shortOp = when {
                rawOp.startsWith("SSMF") || rawOp.contains("SUSCRIP") -> BrokerOperation.SSMF
                rawOp.startsWith("LRSM") || rawOp.contains("RESCATE") -> BrokerOperation.LRSM
                rawOp.startsWith("AMORT") -> BrokerOperation.AMORT
                isBuyOrSub -> BrokerOperation.COMPRA
                else -> BrokerOperation.VENTA
            }

            val symbol = HoldingCatalog.resolveSymbol(
                rawSymbol = if (species.contains(' ')) "" else species,
                speciesName = species,
            )
            val descriptor = HoldingCatalog.resolveDescriptor(symbol, species)
            val normalizedPrice = if (shortOp == BrokerOperation.LRSM || shortOp == BrokerOperation.SSMF) {
                EcoValoresStatementParser.normalizeFciUnitPrice(signedQty, rawPrice, signedAmount)
            } else {
                rawPrice
            }

            results += BrokerMovementInput(
                symbol = descriptor.symbol,
                speciesName = species,
                date = date,
                operationCode = shortOp,
                signedAmountCents = signedAmount,
                quantity = signedQty,
                price = normalizedPrice,
                currency = descriptor.currency,
                source = source,
                fileName = fileName,
            )
        }
        return results
    }

    private fun cellAt(cells: List<String>, index: Int?): String =
        if (index != null && index in cells.indices) cells[index] else ""

    internal fun parseFlexibleDate(raw: String): LocalDate? {
        val text = raw.trim()
        if (text.isEmpty() || text == "-") return null
        text.toDoubleOrNull()?.let { serial ->
            if (serial in 30_000.0..80_000.0) {
                return EXCEL_EPOCH.plusDays(serial.toLong())
            }
        }
        return runCatching { LocalDate.parse(text, DATE_DD_MM_YYYY) }.getOrNull()
            ?: runCatching { LocalDate.parse(text, DATE_DD_MM_YY) }.getOrNull()
            ?: runCatching { LocalDate.parse(text.take(10)) }.getOrNull()
    }

    internal fun parseSignedCents(raw: String): Long? {
        val clean = raw.trim()
        if (clean.isEmpty() || clean == "-") return null
        val negative = clean.startsWith("-") || clean.startsWith("−") ||
            (clean.startsWith("(") && clean.endsWith(")"))
        val unsigned = clean.trimStart('-', '−', '+', '(', '$', ' ').trimEnd(')', ' ')
        val cents = if (unsigned.contains('.') && !unsigned.contains(',')) {
            val dotAfter = unsigned.substringAfterLast('.')
            if (dotAfter.length != 3) {
                unsigned.toDoubleOrNull()?.let { round(it * 100.0).toLong() }
            } else {
                MoneyParser.parseToCents(unsigned)
            }
        } else {
            MoneyParser.parseToCents(unsigned)
        } ?: return null
        return if (negative) -cents else cents
    }

    private fun parseDecimal(raw: String): Double? {
        val clean = raw.trim().replace(" ", "")
        if (clean.isEmpty() || clean == "-") return null
        val normalized = when {
            clean.contains(',') && clean.contains('.') -> clean.replace(".", "").replace(',', '.')
            clean.contains(',') -> clean.replace(',', '.')
            else -> clean
        }
        return normalized.toDoubleOrNull()
    }
}
