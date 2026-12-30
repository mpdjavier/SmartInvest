package com.smartinvest.domain.model

import java.security.MessageDigest
import java.time.LocalDate
import java.util.Locale

object BankFingerprint {

    fun movement(
        source: BankSource,
        accountLabel: String,
        date: LocalDate,
        description: String,
        detail: String,
        amountCents: Long,
    ): String = sha256(
        listOf(
            "bank_movement",
            source.name,
            normalize(accountLabel),
            date.toString(),
            normalize(description),
            normalize(detail),
            amountCents.toString(),
        ).joinToString("|"),
    )

    fun statement(
        source: BankSource,
        accountLabel: String,
        periodStart: LocalDate,
        periodEnd: LocalDate,
    ): String = sha256(
        listOf(
            "bank_statement",
            source.name,
            normalize(accountLabel),
            periodStart.toString(),
            periodEnd.toString(),
        ).joinToString("|"),
    )

    private fun normalize(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    private fun sha256(raw: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
}
