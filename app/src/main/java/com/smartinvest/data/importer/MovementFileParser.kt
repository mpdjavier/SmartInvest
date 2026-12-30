package com.smartinvest.data.importer

import com.smartinvest.domain.engine.BrokerMovementImporter
import com.smartinvest.domain.importer.BankStatementParser
import com.smartinvest.domain.importer.ParsedBankStatement
import com.smartinvest.domain.importer.StatementFile
import com.smartinvest.domain.importer.StatementFxHint
import com.smartinvest.domain.importer.StatementParser
import com.smartinvest.domain.importer.StatementQuote
import com.smartinvest.domain.model.BrokerMovementInput
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class ParsedMovementFile(
    val fileName: String,
    val sourceLabel: String,
    val movements: List<BrokerMovementInput>,
    val quotes: List<StatementQuote> = emptyList(),
    val fxHint: StatementFxHint? = null,
    val bankStatement: ParsedBankStatement? = null,
    val warnings: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
)

@Singleton
class MovementFileParser @Inject constructor(
    private val pdfTextExtractor: PdfTextExtractor,
) {
    suspend fun parse(fileName: String, bytes: ByteArray): ParsedMovementFile {
        if (bytes.isEmpty()) {
            return ParsedMovementFile(
                fileName = fileName,
                sourceLabel = "Desconocido",
                movements = emptyList(),
                errors = listOf("El archivo \"$fileName\" está vacío."),
            )
        }

        if (isPdf(fileName, bytes)) {
            val extracted = pdfTextExtractor.extractText(bytes)
            val text = extracted.getOrElse { err ->
                return ParsedMovementFile(
                    fileName = fileName,
                    sourceLabel = "PDF",
                    movements = emptyList(),
                    errors = listOf("No pude leer el PDF \"$fileName\": ${err.message ?: "error de lectura"}"),
                )
            }
            val bankParsed = BankStatementParser.parseIfSupported(fileName, text)
            if (bankParsed != null) {
                return ParsedMovementFile(
                    fileName = fileName,
                    sourceLabel = bankParsed.source.label,
                    movements = emptyList(),
                    bankStatement = bankParsed,
                    warnings = bankParsed.warnings,
                    errors = bankParsed.errors,
                )
            }
            val parsed = StatementParser.parse(StatementFile(fileName = fileName, text = text))
            val movements = parsed.assetMovements.map { mov ->
                BrokerMovementInput(
                    symbol = mov.symbol,
                    speciesName = mov.speciesName,
                    date = mov.date,
                    operationCode = mov.operationCode,
                    signedAmountCents = mov.signedAmountCents,
                    quantity = mov.quantity,
                    price = mov.price,
                    currency = mov.currency,
                    source = mov.source.label,
                    fileName = fileName,
                )
            }
            return ParsedMovementFile(
                fileName = fileName,
                sourceLabel = parsed.source.label,
                movements = movements,
                quotes = parsed.quotes,
                fxHint = parsed.fxHint,
                warnings = parsed.warnings,
                errors = parsed.errors,
            )
        }

        val movements = runCatching {
            BrokerMovementImporter.parseSpreadsheetBytes(bytes, fileName)
        }.getOrElse { err ->
            return ParsedMovementFile(
                fileName = fileName,
                sourceLabel = "Planilla",
                movements = emptyList(),
                errors = listOf("No pude leer la planilla \"$fileName\": ${err.message ?: "formato inválido"}"),
            )
        }

        val sourceLabel = movements.firstOrNull()?.source ?: "Planilla broker"
        val warnings = if (movements.isEmpty()) {
            listOf("No encontré compras, ventas, suscripciones ni rescates en \"$fileName\".")
        } else {
            emptyList()
        }
        return ParsedMovementFile(
            fileName = fileName,
            sourceLabel = sourceLabel,
            movements = movements,
            warnings = warnings,
        )
    }

    private fun isPdf(fileName: String, bytes: ByteArray): Boolean {
        val hasPdfMagic = bytes.size >= 4 &&
            bytes[0] == '%'.code.toByte() &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'D'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        return hasPdfMagic || fileName.lowercase(Locale.ROOT).endsWith(".pdf")
    }
}
