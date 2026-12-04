package com.smartinvest.domain.importer

/** Detects the report family and dispatches to the matching pure parser. */
object StatementParser {

    fun detectSource(text: String, fileName: String = ""): StatementSource? {
        val normalized = StatementParsing.normalize(text)
        val compact = StatementParsing.compact(text)
        val name = StatementParsing.normalize(fileName)
        val compactName = name.filter { it.isLetterOrDigit() }
        return when {
            // Credit card statements share the "Resumen / Tarjeta de crédito /
            // Detalle del consumo" shape for both Visa and Mastercard.
            normalized.contains("detalle del consumo") ||
                normalized.contains("resumen de tarjeta de credito") ||
                (normalized.contains("tarjeta credito") && normalized.contains("total a pagar")) ->
                StatementSource.CREDIT_CARD
            // Broker reports have unmistakable section headers.
            normalized.contains("movimientos por especie") ||
                normalized.contains("detalle de comisiones") -> StatementSource.IEB
            normalized.contains("ssmf") && normalized.contains("lrsm") -> StatementSource.ECO_VALORES
            // Mercado Pago must win over the generic "Resumen de Cuenta / Comitente"
            // combination because its USD section also shows a Comitente number.
            compact.contains("mercadopago") ||
                normalized.contains("mercado libre s.r.l") ||
                normalized.contains("resumen de cuenta en pesos") -> StatementSource.MERCADO_PAGO
            normalized.contains("banco galicia") ||
                normalized.contains("caja ahorro pesos") -> StatementSource.GALICIA
            compactName.contains("resumen") &&
                (compactName.contains("visa") || compactName.contains("master") ||
                    compactName.contains("tarjeta")) -> StatementSource.CREDIT_CARD
            name.contains("ieb") -> StatementSource.IEB
            name.contains("eco") -> StatementSource.ECO_VALORES
            name.contains("mercado") -> StatementSource.MERCADO_PAGO
            name.contains("galicia") -> StatementSource.GALICIA
            else -> null
        }
    }

    fun parse(text: String, fileName: String, source: StatementSource): ParsedStatement =
        when (source) {
            StatementSource.MERCADO_PAGO -> MercadoPagoStatementParser.parse(text, fileName)
            StatementSource.IEB -> IebStatementParser.parse(text, fileName)
            StatementSource.ECO_VALORES -> EcoValoresStatementParser.parse(text, fileName)
            StatementSource.CREDIT_CARD -> CreditCardStatementParser.parse(text, fileName)
            StatementSource.GALICIA -> ParsedStatement(
                source = StatementSource.GALICIA,
                fileName = fileName,
                errors = listOf("El reporte de Galicia se lee como planilla XLSX."),
            )
            StatementSource.UNKNOWN -> ParsedStatement(
                source = StatementSource.UNKNOWN,
                fileName = fileName,
                errors = listOf("No pude reconocer el formato del reporte."),
            )
        }
}
