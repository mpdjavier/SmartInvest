package com.smartinvest.domain.importer

import com.smartinvest.domain.model.BankSource
import com.smartinvest.domain.model.CurrencyCode
import java.time.LocalDate

data class BankMovementInput(
    val date: LocalDate,
    val description: String,
    val detail: String = "",
    /** Signed amount in cents: negative = outflow, positive = inflow. */
    val signedAmountCents: Long,
    val currency: CurrencyCode = CurrencyCode.ARS,
)

data class ParsedBankStatement(
    val source: BankSource,
    val fileName: String,
    val accountLabel: String,
    val periodStart: LocalDate? = null,
    val periodEnd: LocalDate? = null,
    val movements: List<BankMovementInput> = emptyList(),
    val warnings: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
)
