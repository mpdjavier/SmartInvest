package com.smartinvest.domain.importer

/**
 * Detects and parses Argentine broker account statements (IEB+ and Eco Valores).
 */
object StatementParser {

    fun detectSource(fileName: String, rawText: String): StatementSource {
        val normText = StatementParsing.normalize(rawText)
        val normName = StatementParsing.normalize(fileName)
        return when {
            normText.contains("movimientos por especie") ||
                normText.contains("resumen de cuenta") && normText.contains("invertir en bolsa") ||
                normText.contains("posicion al ") && normText.contains("comitente:") ||
                normName.contains("ieb") -> StatementSource.IEB

            normText.contains("ssmf") ||
                normText.contains("lrsm") ||
                normText.contains("eco valores") ||
                normText.contains("adcap") && normText.contains("comitente") ||
                normName.contains("eco") -> StatementSource.ECO_VALORES

            else -> StatementSource.UNKNOWN
        }
    }

    fun parse(file: StatementFile): ParsedStatement = when (detectSource(file.fileName, file.text)) {
        StatementSource.IEB -> IebStatementParser.parse(file.text, file.fileName)
        StatementSource.ECO_VALORES -> EcoValoresStatementParser.parse(file.text, file.fileName)
        else -> ParsedStatement(
            source = StatementSource.UNKNOWN,
            fileName = file.fileName,
            errors = listOf(
                "No reconocí el formato de \"${file.fileName}\". Soportado: resúmenes PDF de IEB+ y Eco Valores, o planillas .xlsx / .xls / .csv.",
            ),
        )
    }
}
