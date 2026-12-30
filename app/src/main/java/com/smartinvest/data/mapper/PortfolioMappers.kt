package com.smartinvest.data.mapper

import com.smartinvest.data.local.entity.BankMovementEntity
import com.smartinvest.data.local.entity.BankStatementEntity
import com.smartinvest.data.local.entity.BrokerMovementEntity
import com.smartinvest.data.local.entity.FxRateEntity
import com.smartinvest.data.local.entity.InstrumentQuoteEntity
import com.smartinvest.data.local.entity.ManualPositionEntity
import com.smartinvest.domain.model.BankMovement
import com.smartinvest.domain.model.BankSource
import com.smartinvest.domain.model.BankStatement
import com.smartinvest.domain.model.ExpenseCategory
import com.smartinvest.domain.model.FxRate
import com.smartinvest.domain.model.InstrumentQuote
import com.smartinvest.domain.model.ManualPosition
import com.smartinvest.domain.model.StoredBrokerMovement
import java.time.LocalDate

fun BrokerMovementEntity.toDomain(): StoredBrokerMovement = StoredBrokerMovement(
    id = id,
    fingerprint = fingerprint,
    symbol = symbol,
    speciesName = speciesName,
    date = LocalDate.ofEpochDay(dateEpochDay),
    operationCode = operationCode,
    signedAmountCents = signedAmountCents,
    quantity = quantity,
    price = price,
    currency = currency,
    source = source,
    fileName = fileName,
    createdAt = createdAt,
)

fun StoredBrokerMovement.toEntity(): BrokerMovementEntity = BrokerMovementEntity(
    id = id,
    fingerprint = fingerprint,
    symbol = symbol,
    speciesName = speciesName,
    dateEpochDay = date.toEpochDay(),
    operationCode = operationCode,
    signedAmountCents = signedAmountCents,
    quantity = quantity,
    price = price,
    currency = currency,
    source = source,
    fileName = fileName,
    createdAt = createdAt,
)

fun InstrumentQuoteEntity.toDomain(): InstrumentQuote = InstrumentQuote(
    id = id,
    marketKey = marketKey,
    symbol = symbol,
    source = source,
    price = price,
    currency = currency,
    quoteUnit = quoteUnit,
    date = LocalDate.ofEpochDay(dateEpochDay),
    fetchedAt = fetchedAt,
)

fun InstrumentQuote.toEntity(): InstrumentQuoteEntity = InstrumentQuoteEntity(
    id = id,
    marketKey = marketKey,
    symbol = symbol,
    source = source,
    price = price,
    currency = currency,
    quoteUnit = quoteUnit,
    dateEpochDay = date.toEpochDay(),
    fetchedAt = fetchedAt,
)

fun FxRateEntity.toDomain(): FxRate = FxRate(
    house = house,
    name = name,
    buy = buy,
    sell = sell,
    updatedAt = updatedAt,
)

fun FxRate.toEntity(): FxRateEntity = FxRateEntity(
    house = house,
    name = name,
    buy = buy,
    sell = sell,
    updatedAt = updatedAt,
)

fun ManualPositionEntity.toDomain(): ManualPosition = ManualPosition(
    id = id,
    symbol = symbol,
    name = name,
    assetType = assetType,
    currency = currency,
    quoteUnit = quoteUnit,
    marketKey = marketKey,
    source = source,
    investedAmountCents = investedAmountCents,
    investedCurrency = investedCurrency,
    entryPrice = entryPrice,
    entryDate = LocalDate.ofEpochDay(entryDateEpochDay),
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun BankMovementEntity.toDomain(): BankMovement = BankMovement(
    id = id,
    fingerprint = fingerprint,
    source = BankSource.entries.firstOrNull { it.name == source } ?: BankSource.UALA,
    accountLabel = accountLabel,
    date = LocalDate.ofEpochDay(dateEpochDay),
    description = description,
    detail = detail,
    amountCents = amountCents,
    currency = currency,
    category = ExpenseCategory.fromName(category) ?: ExpenseCategory.OTHER,
    fileName = fileName,
    createdAt = createdAt,
)

fun BankMovement.toEntity(): BankMovementEntity = BankMovementEntity(
    id = id,
    fingerprint = fingerprint,
    source = source.name,
    accountLabel = accountLabel,
    dateEpochDay = date.toEpochDay(),
    description = description,
    detail = detail,
    amountCents = amountCents,
    currency = currency,
    category = category.name,
    fileName = fileName,
    createdAt = createdAt,
)

fun BankStatementEntity.toDomain(): BankStatement = BankStatement(
    id = id,
    fingerprint = fingerprint,
    source = BankSource.entries.firstOrNull { it.name == source } ?: BankSource.UALA,
    accountLabel = accountLabel,
    periodStart = LocalDate.ofEpochDay(periodStartEpochDay),
    periodEnd = LocalDate.ofEpochDay(periodEndEpochDay),
    fileName = fileName,
    movementCount = movementCount,
    importedAt = importedAt,
)

fun BankStatement.toEntity(): BankStatementEntity = BankStatementEntity(
    id = id,
    fingerprint = fingerprint,
    source = source.name,
    accountLabel = accountLabel,
    periodStartEpochDay = periodStart.toEpochDay(),
    periodEndEpochDay = periodEnd.toEpochDay(),
    fileName = fileName,
    movementCount = movementCount,
    importedAt = importedAt,
)

fun ManualPosition.toEntity(): ManualPositionEntity = ManualPositionEntity(
    id = id,
    symbol = symbol,
    name = name,
    assetType = assetType,
    currency = currency,
    quoteUnit = quoteUnit,
    marketKey = marketKey,
    source = source,
    investedAmountCents = investedAmountCents,
    investedCurrency = investedCurrency,
    entryPrice = entryPrice,
    entryDateEpochDay = entryDate.toEpochDay(),
    createdAt = createdAt,
    updatedAt = updatedAt,
)
