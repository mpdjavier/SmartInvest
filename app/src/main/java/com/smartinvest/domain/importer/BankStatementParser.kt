package com.smartinvest.domain.importer

import com.smartinvest.domain.model.BankSource
import com.smartinvest.domain.model.CurrencyCode
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

/**
 * Detects and parses Argentine bank / wallet account statements carrying peso movements:
 * - Banco Galicia: "Resumen de Caja de Ahorro en Pesos".
 * - Mercado Pago: "Resumen de cuenta en pesos" (ARS section only).
 * - Ualá: "Caja de Ahorro en Pesos" (may have no movements in a given month).
 */
object BankStatementParser {

    private val moneyRegex = Regex("""-?\d{1,3}(?:\.\d{3})*,\d{2}""")
    private val galiciaRowRegex = Regex("""^(\d{2}/\d{2}/\d{2,4})\s+(.*)$""")
    private val mpRowRegex = Regex(
        """^(\d{2}-\d{2}-\d{4})\s+(.*?)\s+(\d{10,})\s+\$\s*(-?[\d.,]+)\s+\$\s*(-?[\d.,]+)\s*$""",
    )
    private val ualaRowRegex = Regex(
        """^(\d{2}[/-]\d{2}[/-]\d{2,4}|\d{4}-\d{2}-\d{2})\s+(.*)$""",
    )
    private val isoPeriodRegex = Regex("""(\d{4}-\d{2}-\d{2})\s*[-–]\s*(\d{4}-\d{2}-\d{2})""")
    private val codeOnlyRegex = Regex("""[0-9\s./-]+""")
    private val galiciaOriginCodeRegex = Regex("""^(00[0-9A-Z]{2}|\d{4})$""")
    private val pageNumberRegex = Regex("""^\d+/\d+$""")
    private val longHashRegex = Regex("""^\d{10,}[a-z]?$""")

    private val monthNames = mapOf(
        "enero" to 1,
        "febrero" to 2,
        "marzo" to 3,
        "abril" to 4,
        "mayo" to 5,
        "junio" to 6,
        "julio" to 7,
        "agosto" to 8,
        "septiembre" to 9,
        "setiembre" to 9,
        "octubre" to 10,
        "noviembre" to 11,
        "diciembre" to 12,
    )

    fun detectSource(rawText: String): BankSource? {
        val norm = StatementParsing.normalize(rawText)
        return when {
            norm.contains("mercado pago") ||
                norm.contains("mercadopago") ||
                (norm.contains("resumen de cuenta en pesos") && norm.contains("cvu")) ->
                BankSource.MERCADO_PAGO

            norm.contains("banco de galicia") ||
                norm.contains("bancogalicia") ||
                norm.contains("resumen de caja de ahorro en pesos") ->
                BankSource.GALICIA

            (norm.contains("uala") &&
                (norm.contains("caja de ahorro") ||
                    norm.contains("movimientos del mes") ||
                    norm.contains("saldo final"))) ||
                (norm.contains("caja de ahorro en pesos") &&
                    norm.contains("saldo inicial") &&
                    norm.contains("movimientos del mes")) ->
                BankSource.UALA

            else -> null
        }
    }

    fun parseIfSupported(fileName: String, rawText: String): ParsedBankStatement? =
        when (detectSource(rawText)) {
            BankSource.GALICIA -> parseGalicia(rawText, fileName)
            BankSource.MERCADO_PAGO -> parseMercadoPago(rawText, fileName)
            BankSource.UALA -> parseUala(rawText, fileName)
            null -> null
        }

    private fun parseGalicia(rawText: String, fileName: String): ParsedBankStatement {
        val lines = rawText.replace("\r\n", "\n").replace('\r', '\n').lines()
        val warnings = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val movIndex = lines.indexOfFirst { raw ->
            val norm = StatementParsing.normalize(raw).trim()
            norm == "movimientos" || norm.startsWith("movimientos ")
        }
        val headerText = if (movIndex > 0) lines.take(movIndex).joinToString("\n") else rawText.take(2500)

        var periodStart: LocalDate? = null
        var periodEnd: LocalDate? = null
        val headerDates = Regex("""\b(\d{2}/\d{2}/\d{4})\b""")
            .findAll(headerText)
            .mapNotNull { StatementParsing.parseDate(it.value) }
            .toList()
        if (headerDates.size >= 2 && !headerDates[1].isBefore(headerDates[0])) {
            periodStart = headerDates[0]
            periodEnd = headerDates[1]
        }

        val accountMatch = Regex("""N[°º]\s*([0-9][0-9\s-]*)""").find(headerText)
        val accountRaw = accountMatch?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
        val accountLabel = if (accountRaw != null) {
            "Galicia · Caja de Ahorro $accountRaw"
        } else {
            "Galicia · Caja de Ahorro en Pesos"
        }

        val movements = mutableListOf<BankMovementInput>()
        var current: GaliciaRow? = null

        fun flush() {
            val row = current ?: return
            current = null
            val detail = row.detail
                .map { StatementParsing.cleanDescription(it) }
                .filter { it.isNotBlank() && !isCodeOnly(it) }
                .distinct()
                .take(5)
                .joinToString(" · ")
            movements += BankMovementInput(
                date = row.date,
                description = row.description,
                detail = detail,
                signedAmountCents = row.amountCents,
                currency = CurrencyCode.ARS,
            )
        }

        val startIndex = if (movIndex >= 0) movIndex + 1 else 0
        var collecting = movIndex >= 0
        if (!collecting) {
            // Fallback for layouts where the table header is merged with other text.
            collecting = lines.any { galiciaRowRegex.matches(it.trim()) }
        }
        if (collecting) {
            for (index in startIndex until lines.size) {
                val line = lines[index].trim()
                if (line.isEmpty()) continue
                val norm = StatementParsing.normalize(line).trim()

                if (norm.startsWith("total")) {
                    flush()
                    break
                }
                if (isGaliciaNoise(norm)) continue

                val rowMatch = galiciaRowRegex.find(line)
                if (rowMatch != null) {
                    val date = StatementParsing.parseDate(rowMatch.groupValues[1])
                    if (date == null) {
                        flush()
                        continue
                    }
                    val rest = rowMatch.groupValues[2]
                    val moneyMatches = moneyRegex.findAll(rest).toList()
                    if (moneyMatches.size < 2) {
                        warnings += "No pude leer el importe de un movimiento de Galicia del ${StatementParsing.display(rowMatch.groupValues[1])}."
                        flush()
                        current = null
                        continue
                    }
                    val tokens = moneyMatches.mapNotNull { StatementParsing.parseCents(it.value) }
                    if (tokens.size < 2) {
                        warnings += "No pude leer el importe de un movimiento de Galicia del ${StatementParsing.display(rowMatch.groupValues[1])}."
                        flush()
                        current = null
                        continue
                    }
                    val descRaw = rest.substring(0, moneyMatches.first().range.first).trim()
                    val description = cleanGaliciaDescription(descRaw)
                    if (description.isBlank() || tokens.first() == 0L) {
                        flush()
                        current = null
                        continue
                    }
                    val amountCents = if (tokens.size == 2) tokens[0] else tokens.dropLast(1).sum()
                    if (amountCents == 0L) {
                        flush()
                        current = null
                        continue
                    }
                    flush()
                    current = GaliciaRow(
                        date = date,
                        description = description,
                        detail = mutableListOf(),
                        amountCents = amountCents,
                    )
                } else {
                    val active = current
                    if (active != null) {
                        val cleaned = StatementParsing.cleanDescription(line)
                        if (cleaned.isNotBlank() && !isCodeOnly(cleaned) && !isGaliciaNoise(norm)) {
                            active.detail += cleaned
                        }
                    }
                }
            }
        }
        flush()

        if (movements.isEmpty()) {
            warnings += "Galicia no tiene movimientos en el período importado."
        }
        if (periodStart == null || periodEnd == null) {
            val dates = movements.map { it.date }.sorted()
            if (dates.isNotEmpty()) {
                periodStart = dates.first()
                periodEnd = dates.last()
            }
        }
        if (periodStart == null || periodEnd == null) {
            errors += "No pude detectar el período del resumen de Galicia."
        }

        return ParsedBankStatement(
            source = BankSource.GALICIA,
            fileName = fileName,
            accountLabel = accountLabel,
            periodStart = periodStart,
            periodEnd = periodEnd,
            movements = movements.sortedBy { it.date },
            warnings = warnings,
            errors = errors,
        )
    }

    private fun parseMercadoPago(rawText: String, fileName: String): ParsedBankStatement {
        val lines = rawText.replace("\r\n", "\n").replace('\r', '\n').lines()
        val warnings = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val normalizedText = StatementParsing.normalize(rawText)

        var periodStart: LocalDate? = null
        var periodEnd: LocalDate? = null
        parseSpanishPeriod(normalizedText)?.let { (start, end) ->
            periodStart = start
            periodEnd = end
        }

        val cvuMatch = Regex("""CVU:\s*(\d+)""").find(rawText)
        val cvu = cvuMatch?.groupValues?.getOrNull(1)
        val accountLabel = if (cvu != null && cvu.length >= 4) {
            "Mercado Pago · CVU ****${cvu.takeLast(4)}"
        } else {
            "Mercado Pago · Cuenta en pesos"
        }

        val movements = mutableListOf<BankMovementInput>()
        var current: SimpleRow? = null

        fun flush() {
            val row = current ?: return
            current = null
            val detail = row.detail
                .map { StatementParsing.cleanDescription(it) }
                .filter { it.isNotBlank() && !isCodeOnly(it) }
                .distinct()
                .take(5)
                .joinToString(" · ")
            movements += BankMovementInput(
                date = row.date,
                description = row.description,
                detail = detail,
                signedAmountCents = row.amountCents,
                currency = CurrencyCode.ARS,
            )
        }

        for (rawLine in lines) {
            val line = rawLine.replace('\u00A0', ' ').trim()
            if (line.isEmpty()) continue
            val norm = StatementParsing.normalize(line).trim()

            if (norm.startsWith("resumen de tenencias en dolares") ||
                norm.startsWith("fecha de generacion")
            ) {
                flush()
                break
            }
            if (isMercadoPagoNoise(norm)) continue

            val rowMatch = mpRowRegex.find(line)
            if (rowMatch != null) {
                flush()
                val date = StatementParsing.parseDate(rowMatch.groupValues[1])
                val amount = StatementParsing.parseCents(rowMatch.groupValues[4])
                if (date == null || amount == null) {
                    warnings += "No pude leer un movimiento de Mercado Pago."
                    continue
                }
                val description = StatementParsing.cleanDescription(rowMatch.groupValues[2])
                if (description.isBlank() || amount == 0L) continue
                current = SimpleRow(
                    date = date,
                    description = description,
                    detail = mutableListOf(),
                    amountCents = amount,
                )
            } else {
                val active = current
                if (active != null && !isMercadoPagoNoise(norm)) {
                    val cleaned = StatementParsing.cleanDescription(line)
                    if (cleaned.isNotBlank() && !isCodeOnly(cleaned)) {
                        active.detail += cleaned
                    }
                }
            }
        }
        flush()

        if (movements.isEmpty()) {
            warnings += "Mercado Pago no tiene movimientos en pesos en el período importado."
        }
        if (periodStart == null || periodEnd == null) {
            val dates = movements.map { it.date }.sorted()
            if (dates.isNotEmpty()) {
                periodStart = dates.first()
                periodEnd = dates.last()
            }
        }
        if (periodStart == null || periodEnd == null) {
            errors += "No pude detectar el período del resumen de Mercado Pago."
        }

        return ParsedBankStatement(
            source = BankSource.MERCADO_PAGO,
            fileName = fileName,
            accountLabel = accountLabel,
            periodStart = periodStart,
            periodEnd = periodEnd,
            movements = movements.sortedBy { it.date },
            warnings = warnings,
            errors = errors,
        )
    }

    private fun parseUala(rawText: String, fileName: String): ParsedBankStatement {
        val lines = rawText.replace("\r\n", "\n").replace('\r', '\n').lines()
        val warnings = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val normalizedText = StatementParsing.normalize(rawText)

        var periodStart: LocalDate? = null
        var periodEnd: LocalDate? = null
        isoPeriodRegex.find(rawText)?.let { match ->
            runCatching { LocalDate.parse(match.groupValues[1]) }.getOrNull()?.let { periodStart = it }
            runCatching { LocalDate.parse(match.groupValues[2]) }.getOrNull()?.let { periodEnd = it }
        }
        if (periodStart == null || periodEnd == null) {
            parseSpanishPeriod(normalizedText)?.let { (start, end) ->
                periodStart = start
                periodEnd = end
            }
        }
        if (periodStart != null && periodEnd != null && periodEnd!!.isBefore(periodStart!!)) {
            periodStart = null
            periodEnd = null
        }

        val accountMatch = Regex("""\b(\d{10,}-\d{2})\b""").find(rawText)
        val accountLabel = accountMatch?.groupValues?.getOrNull(1)?.let { "Ualá · Cuenta $it" }
            ?: "Ualá · Caja de Ahorro en Pesos"

        val movements = mutableListOf<BankMovementInput>()
        val tableStart = lines.indexOfFirst {
            StatementParsing.normalize(it).trim().startsWith("movimientos del mes")
        }
        val hasNoMovements = normalizedText.contains("tu cuenta no tuvo movimientos durante el mes")

        if (!hasNoMovements) {
            var previousBalance: Long? = null
            val saldoInicialLine = lines.take(if (tableStart >= 0) tableStart else lines.size)
                .firstOrNull { StatementParsing.normalize(it).trim().startsWith("saldo inicial") }
            if (saldoInicialLine != null) {
                previousBalance = moneyRegex.findAll(saldoInicialLine)
                    .mapNotNull { StatementParsing.parseCents(it.value) }
                    .lastOrNull()
            }

            var current: SimpleRow? = null
            fun flush() {
                val row = current ?: return
                current = null
                val detail = row.detail
                    .map { StatementParsing.cleanDescription(it) }
                    .filter { it.isNotBlank() && !isCodeOnly(it) }
                    .distinct()
                    .take(5)
                    .joinToString(" · ")
                movements += BankMovementInput(
                    date = row.date,
                    description = row.description,
                    detail = detail,
                    signedAmountCents = row.amountCents,
                    currency = CurrencyCode.ARS,
                )
            }

            val startIndex = if (tableStart >= 0) tableStart + 1 else 0
            for (index in startIndex until lines.size) {
                val line = lines[index].replace('\u00A0', ' ').trim()
                if (line.isEmpty()) continue
                val norm = StatementParsing.normalize(line).trim()
                if (norm.startsWith("informacion util") || norm.startsWith("canales de atencion")) {
                    flush()
                    break
                }
                if (isUalaNoise(norm)) continue

                val rowMatch = ualaRowRegex.find(line)
                if (rowMatch != null) {
                    val rest = rowMatch.groupValues[2]
                    val moneyMatches = moneyRegex.findAll(rest).toList()
                    if (moneyMatches.size < 2) {
                        continue
                    }
                    val date = StatementParsing.parseDate(rowMatch.groupValues[1]) ?: continue
                    val tokens = moneyMatches.mapNotNull { StatementParsing.parseCents(it.value) }
                    if (tokens.size < 2) continue
                    val balance = tokens.last()
                    val candidates = tokens.dropLast(1)
                    val amountCents = resolveUalaAmount(tokens, candidates, previousBalance)
                    previousBalance = balance
                    if (amountCents == 0L) continue
                    val descRaw = rest.substring(0, moneyMatches.first().range.first).trim()
                    val description = StatementParsing.cleanDescription(descRaw)
                    if (description.isBlank()) continue
                    flush()
                    current = SimpleRow(
                        date = date,
                        description = description,
                        detail = mutableListOf(),
                        amountCents = amountCents,
                    )
                } else {
                    val active = current
                    if (active != null && !isUalaNoise(norm)) {
                        val cleaned = StatementParsing.cleanDescription(line)
                        if (cleaned.isNotBlank() && !isCodeOnly(cleaned)) {
                            active.detail += cleaned
                        }
                    }
                }
            }
            flush()
        }

        if (movements.isEmpty() && !hasNoMovements) {
            warnings += "Ualá no tiene movimientos en el período importado."
        } else if (hasNoMovements) {
            warnings += "Ualá no registró movimientos durante el mes."
        }
        if (periodStart == null || periodEnd == null) {
            val dates = movements.map { it.date }.sorted()
            if (dates.isNotEmpty()) {
                periodStart = dates.first()
                periodEnd = dates.last()
            }
        }
        if (periodStart == null || periodEnd == null) {
            errors += "No pude detectar el período del resumen de Ualá."
        }

        return ParsedBankStatement(
            source = BankSource.UALA,
            fileName = fileName,
            accountLabel = accountLabel,
            periodStart = periodStart,
            periodEnd = periodEnd,
            movements = movements.sortedBy { it.date },
            warnings = warnings,
            errors = errors,
        )
    }

    /**
     * Ualá lists Débitos / Créditos / Saldo columns. When a single amount is shown we
     * use the running balance delta to disambiguate debit vs credit, unless the amount
     * already carries an explicit minus sign.
     */
    private fun resolveUalaAmount(
        tokens: List<Long>,
        candidates: List<Long>,
        previousBalance: Long?,
    ): Long {
        if (candidates.isEmpty()) return 0L
        if (candidates.size >= 2) {
            val nonZero = candidates.filter { it != 0L }
            if (nonZero.isEmpty()) return 0L
            if (nonZero.any { it < 0L }) return nonZero.filter { it < 0L }.sum()
            val sum = nonZero.sum()
            val balance = tokens.last()
            if (previousBalance != null) {
                val delta = balance - previousBalance
                if (abs(abs(delta) - abs(sum)) <= 1L) return delta
            }
            return sum
        }
        val only = candidates[0]
        if (only < 0L) return only
        val balance = tokens.last()
        if (previousBalance != null) {
            val delta = balance - previousBalance
            if (abs(abs(delta) - abs(only)) <= 1L) return delta
        }
        return only
    }

    private fun cleanGaliciaDescription(raw: String): String {
        val parts = raw.split(Regex("""\s+""")).filter { it.isNotBlank() }.toMutableList()
        while (parts.isNotEmpty() && galiciaOriginCodeRegex.matches(parts.last().uppercase(Locale.ROOT))) {
            parts.removeAt(parts.lastIndex)
        }
        return StatementParsing.cleanDescription(parts.joinToString(" "))
    }

    private fun parseSpanishPeriod(normalizedText: String): Pair<LocalDate, LocalDate>? {
        val singleMatch = Regex(
            """del\s+(\d{1,2})\s+al\s+(\d{1,2})\s+de\s+([a-z]+)\s+de\s+(\d{4})""",
        ).find(normalizedText)
        if (singleMatch != null) {
            val startDay = singleMatch.groupValues[1].toIntOrNull()
            val endDay = singleMatch.groupValues[2].toIntOrNull()
            val month = monthNames[singleMatch.groupValues[3]]
            val year = singleMatch.groupValues[4].toIntOrNull()
            if (startDay != null && endDay != null && month != null && year != null) {
                val start = runCatching { LocalDate.of(year, month, startDay) }.getOrNull()
                val end = runCatching { LocalDate.of(year, month, endDay) }.getOrNull()
                if (start != null && end != null && !end.isBefore(start)) return start to end
            }
        }
        val crossMatch = Regex(
            """del\s+(\d{1,2})\s+de\s+([a-z]+)(?:\s+de\s+(\d{4}))?\s+al\s+(\d{1,2})\s+de\s+([a-z]+)\s+de\s+(\d{4})""",
        ).find(normalizedText)
        if (crossMatch != null) {
            val startDay = crossMatch.groupValues[1].toIntOrNull()
            val startMonth = monthNames[crossMatch.groupValues[2]]
            val endDay = crossMatch.groupValues[4].toIntOrNull()
            val endMonth = monthNames[crossMatch.groupValues[5]]
            val endYear = crossMatch.groupValues[6].toIntOrNull()
            val startYear = crossMatch.groupValues[3].toIntOrNull() ?: endYear
            if (startDay != null && startMonth != null && endDay != null &&
                endMonth != null && endYear != null && startYear != null
            ) {
                val start = runCatching { LocalDate.of(startYear, startMonth, startDay) }.getOrNull()
                val end = runCatching { LocalDate.of(endYear, endMonth, endDay) }.getOrNull()
                if (start != null && end != null && !end.isBefore(start)) return start to end
            }
        }
        return null
    }

    private fun isCodeOnly(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return true
        if (codeOnlyRegex.matches(trimmed)) return true
        return trimmed.length >= 12 && !trimmed.contains(' ')
    }

    private fun isGaliciaNoise(norm: String): Boolean {
        return norm.isEmpty() ||
            norm.startsWith("fecha ") ||
            norm.startsWith("descripcion") ||
            norm.startsWith("origen") ||
            norm.startsWith("resumen de caja") ||
            norm.contains("pagina ") ||
            longHashRegex.matches(norm) ||
            norm.startsWith("dispones de") ||
            norm.startsWith("el monto de iva") ||
            norm.startsWith("los depositos") ||
            norm.startsWith("total")
    }

    private fun isMercadoPagoNoise(norm: String): Boolean {
        return norm.isEmpty() ||
            pageNumberRegex.matches(norm) ||
            norm.startsWith("fecha ") ||
            norm.startsWith("descripcion") ||
            norm.startsWith("operacion") ||
            norm.startsWith("resumen de cuenta") ||
            norm.startsWith("detalle de movimientos") ||
            norm.contains("mercado libre s.r.l") ||
            norm.contains("mercadopago.com") ||
            norm.contains("estas operaciones fueron") ||
            norm.contains("industrial valores") ||
            norm.startsWith("cvu:") ||
            norm.startsWith("cuit") ||
            norm.startsWith("periodo:")
    }

    private fun isUalaNoise(norm: String): Boolean {
        return norm.isEmpty() ||
            pageNumberRegex.matches(norm) ||
            norm.startsWith("fecha") ||
            norm.startsWith("descripcion") ||
            norm.startsWith("debitos") ||
            norm.startsWith("creditos") ||
            norm.startsWith("movimientos del mes") ||
            norm.contains("caja de ahorro") && norm.contains("regimen") ||
            longHashRegex.matches(norm)
    }

    private data class GaliciaRow(
        val date: LocalDate,
        val description: String,
        val detail: MutableList<String>,
        val amountCents: Long,
    )

    private data class SimpleRow(
        val date: LocalDate,
        val description: String,
        val detail: MutableList<String>,
        val amountCents: Long,
    )
}
