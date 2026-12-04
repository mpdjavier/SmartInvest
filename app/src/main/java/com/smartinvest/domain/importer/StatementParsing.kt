package com.smartinvest.domain.importer

import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Shared helpers for bank / wallet / broker report parsing.
 *
 * The PDFs exported by the Argentine providers are full of legacy encoding
 * artefacts (`Descripci¾n`, `Nu±ez`, `DOLARES` with a diaeresis, etc.), so every
 * parser works on a tolerant, accent-free version of the text and only uses the
 * readable version for descriptions.
 */
internal object StatementParsing {

    private val accentMarks = Regex("\\p{M}+")
    private val numericToken = Regex("""[+-]?[\d.,]+-?""")
    private val whitespace = Regex("""\s+""")

    private val dateFormats = listOf(
        DateTimeFormatter.ofPattern("d/M/yyyy"),
        DateTimeFormatter.ofPattern("d/M/yy"),
        DateTimeFormatter.ofPattern("d-M-yyyy"),
        DateTimeFormatter.ofPattern("d-M-yy"),
        DateTimeFormatter.ofPattern("yyyy-M-d"),
    )

    /** Accent-free, lowercase text used for markers, names and comparisons. */
    fun normalize(raw: String): String {
        val replaced = raw
            .replace('\u00A0', ' ')
            .replace("±", "n")
            .replace("Ñ", "N")
            .replace("ñ", "n")
            .replace("Ð", "N")
            .replace("ð", "n")
            .replace("¾", "o")
            .replace("·", "o")
            .replace("Ë", "O")
            .replace("ë", "o")
            .replace("Ú", "e")
            .replace("ú", "e")
            .replace("Ý", "i")
            .replace("ý", "i")
            .replace("ß", "a")
            .replace("║", "N")
            .replace("#", "")
        val stripped = Normalizer.normalize(replaced, Normalizer.Form.NFD)
            .replace(accentMarks, "")
        return stripped.lowercase(Locale.ROOT)
    }

    /** Normalized text without spaces or punctuation: used for own-name detection. */
    fun compact(raw: String): String = normalize(raw).filter { it.isLetterOrDigit() }

    /** Accent-free text with the usual PDF artefacts repaired, for display. */
    fun display(raw: String): String = raw
        .replace('\u00A0', ' ')
        .replace("±", "ñ")
        .replace("¾", "ó")
        .replace("·", "ó")
        .replace("Ë", "Ó")
        .replace("Ú", "é")
        .replace("Ý", "í")
        .replace("ß", "á")
        .replace("Ð", "Ñ")
        .replace("║", "N")
        .replace("#", "ñ")
        .replace(whitespace, " ")
        .trim()

    fun cleanDescription(raw: String): String = display(raw)
        .trim(' ', '-', '/', '.', ',', ':')
        .replace(Regex("""\s+"""), " ")
        .trim()

    fun parseDate(raw: String?): LocalDate? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value == "-") return null
        dateFormats.forEach { formatter ->
            runCatching { LocalDate.parse(value, formatter) }.getOrNull()?.let { return it }
        }
        return runCatching { LocalDate.parse(value.take(10)) }.getOrNull()
    }

    private val cardMonthNames = mapOf(
        "ene" to 1, "feb" to 2, "mar" to 3, "abr" to 4, "may" to 5, "jun" to 6,
        "jul" to 7, "ago" to 8, "sep" to 9, "set" to 9, "oct" to 10, "nov" to 11,
        "dic" to 12,
    )

    /**
     * Parses the card-statement dates (`15-Oct-26`, `26-11-26`, `05-ene-2027`),
     * which mix numeric months with Spanish three-letter abbreviations.
     */
    fun parseCardDate(raw: String?): LocalDate? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value == "-") return null
        val parts = value.split('-')
        if (parts.size != 3) return parseDate(value)
        val day = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull()
            ?: cardMonthNames[parts[1].lowercase(Locale.ROOT)]
            ?: return null
        val year = when (parts[2].length) {
            2 -> 2000 + (parts[2].toIntOrNull() ?: return null)
            4 -> parts[2].toIntOrNull() ?: return null
            else -> return null
        }
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }

    /**
     * Parses an amount into cents. Accepts `1.234,56`, `1234.56`, `1,234.56`,
     * `-70.000,00`, `70.000,00-`, `$ 184,96`, etc.
     */
    fun parseCents(raw: String?): Long? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value == "-") return null

        val negative = value.startsWith("-") || value.startsWith("−") ||
            value.endsWith("-") || value.endsWith("−") ||
            (value.startsWith("(") && value.endsWith(")"))
        var body = value
            .replace("US$", "", ignoreCase = true)
            .replace("ARS", "", ignoreCase = true)
            .replace("USD", "", ignoreCase = true)
            .replace("$", "")
            .replace("−", "-")
            .trim()
            .trimStart('-', '+', '(')
            .trimEnd('-', ')')
            .trim()

        if (body.isEmpty()) return null
        val hasComma = body.contains(',')
        val hasDot = body.contains('.')
        val normalized = when {
            hasComma && hasDot -> {
                if (body.lastIndexOf(',') > body.lastIndexOf('.')) {
                    body.replace(".", "").replace(',', '.')
                } else {
                    body.replace(",", "")
                }
            }
            hasComma -> body.replace(',', '.')
            hasDot -> {
                val chunks = body.split('.')
                when {
                    chunks.size > 2 -> body.replace(".", "")
                    chunks.last().length == 3 && chunks.first().isNotEmpty() -> body.replace(".", "")
                    else -> body
                }
            }
            else -> body
        }
        if (!normalized.matches(Regex("""\d+(\.\d{1,6})?"""))) return null
        val cents = runCatching {
            (normalized.toDouble() * 100.0).roundToLong()
        }.getOrNull() ?: return null
        return if (negative) -cents else cents
    }

    /** Parses quantities and prices, which keep up to six decimals (`46.00-`, `1,207,904.00`). */
    fun parseDecimal(raw: String?): Double? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value == "-") return null
        val negative = value.startsWith("-") || value.startsWith("−") || value.endsWith("-")
        var body = value
            .replace("−", "-")
            .trim()
            .trimStart('-', '+')
            .trimEnd('-')
            .trim()
        if (body.isEmpty()) return null
        val hasComma = body.contains(',')
        val hasDot = body.contains('.')
        val normalized = when {
            hasComma && hasDot -> {
                if (body.lastIndexOf(',') > body.lastIndexOf('.')) {
                    body.replace(".", "").replace(',', '.')
                } else {
                    body.replace(",", "")
                }
            }
            hasComma -> body.replace(',', '.')
            else -> body
        }
        val parsed = normalized.toDoubleOrNull() ?: return null
        return if (negative) -parsed else parsed
    }

    fun lastAmountCents(text: String): Long? =
        numericToken.findAll(text)
            .mapNotNull { parseCents(it.value) }
            .lastOrNull()

    fun amountTokens(text: String): List<String> = numericToken.findAll(text).map { it.value }.toList()

    /** The account holder is Ricardo Javier Nuñez; every spelling variation is accepted. */
    fun isOwnName(text: String): Boolean {
        val compact = compact(text)
        if (compact.isEmpty()) return false
        val hasRicardo = compact.contains("ricardo")
        val hasSurname = compact.contains("nunez") ||
            compact.contains("nuez") ||
            compact.contains("nunxxez") ||
            compact.contains("nunez") ||
            compact.contains("nunnez")
        if (hasRicardo && hasSurname) return true
        return compact.contains("nunezricardo") || compact.contains("nuezricardo")
    }

    /**
     * Transfers to these relatives are personal movements, not household
     * expenses. Imelda Del Valle Vega is the account holder's mother.
     */
    fun isExcludedTransferName(text: String): Boolean {
        val compact = compact(text)
        if (compact.isEmpty()) return false
        return compact.contains("imelda") ||
            (compact.contains("delvalle") && compact.contains("vega"))
    }

    fun categorize(description: String, source: StatementSource): String {
        val text = normalize(description)
        fun has(vararg keywords: String): Boolean = keywords.any { containsKeyword(text, it) }
        return when {
            has(
                "supermercado", "super", "carrefour", "coto", "jumbo", "dia",
                "mcdonald", "rappi", "starbucks", "casapan", "dario", "juleriaque",
                "almacen", "verduleria", "carniceria",
            ) -> "Supermercado"
            has(
                "edet", "naturgy", "dgr", "status seg", "albiero", "smtuc", "sat sapem",
                "vallemedios", "servicio", "seguro", "tarj", "expensas", "internet",
                "telefon", "luz", "agua", "gas",
            ) -> "Servicios"
            has("colectivo", "sube", "uber", "taxi", "combustible", "ypf", "shell") ->
                "Transporte"
            has("farmacia", "medico", "clinica", "hospital", "obra social") -> "Salud"
            text.contains("transferencia") && source == StatementSource.MERCADO_PAGO ->
                "Transferencias"
            source == StatementSource.GALICIA -> "Servicios"
            else -> "Otros"
        }
    }

    /**
     * Keyword match that never splits inside a longer word ("dia" must not match
     * the end of "Claudia" or "Diaz"), while still accepting suffixes ("super"
     * matches "supermercado", "telefon" matches "telefonia").
     */
    private fun containsKeyword(text: String, keyword: String): Boolean {
        val key = keyword.trim()
        if (key.isEmpty()) return false
        if (key.contains(' ')) return text.contains(key)
        val pattern = if (key in EXACT_KEYWORDS) {
            Regex("(?<![a-z0-9])" + Regex.escape(key) + "(?![a-z0-9])")
        } else {
            Regex("(?<![a-z0-9])" + Regex.escape(key) + "[a-z0-9]*")
        }
        return pattern.containsMatchIn(text)
    }

    /** Short keywords that are also name prefixes and must match as a whole word. */
    private val EXACT_KEYWORDS = setOf("dia")

    fun formatPercent(value: Double): String {
        val rounded = (value * 10.0).roundToLong() / 10.0
        return if (abs(rounded - rounded.roundToLong()) < 0.05) {
            "${rounded.roundToLong()}%"
        } else {
            String.format(Locale.US, "%.1f%%", rounded)
        }
    }
}
