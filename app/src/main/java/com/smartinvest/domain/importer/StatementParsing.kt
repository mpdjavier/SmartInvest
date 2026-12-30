package com.smartinvest.domain.importer

import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Shared helpers for Argentine broker statement parsing (IEB+ and Eco Valores).
 * Handles legacy PDF encoding artefacts (`Nu±ez`, `Descripci¾n`, `N║`) and both
 * Argentine (`1.234,56`) and US (`1,234.56` / `658.02-`) number formats.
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
        .replace(whitespace, " ")
        .trim()

    fun parseDate(raw: String?): LocalDate? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value == "-") return null
        dateFormats.forEach { formatter ->
            runCatching { LocalDate.parse(value, formatter) }.getOrNull()?.let { return it }
        }
        return runCatching { LocalDate.parse(value.take(10)) }.getOrNull()
    }

    fun parseCents(raw: String?): Long? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value == "-") return null

        val negative = value.startsWith("-") || value.startsWith("−") ||
            value.endsWith("-") || value.endsWith("−") ||
            (value.startsWith("(") && value.endsWith(")"))
        val body = value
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

    fun parseDecimal(raw: String?): Double? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value == "-") return null
        val negative = value.startsWith("-") || value.startsWith("−") || value.endsWith("-")
        val body = value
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
}
