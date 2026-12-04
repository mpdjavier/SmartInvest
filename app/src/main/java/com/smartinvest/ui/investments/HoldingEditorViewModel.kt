package com.smartinvest.ui.investments

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartinvest.core.money.MoneyFormatter
import com.smartinvest.core.money.MoneyParser
import com.smartinvest.core.money.QuantityParser
import com.smartinvest.core.time.DateUtils
import com.smartinvest.data.network.MarketKeyParser
import com.smartinvest.data.network.MarketPreset
import com.smartinvest.domain.engine.BrokerImportSummary
import com.smartinvest.domain.engine.BrokerMovementImporter
import com.smartinvest.domain.engine.PortfolioReconciliationEngine
import com.smartinvest.domain.engine.PortfolioValuationEngine
import com.smartinvest.domain.model.AssetType
import com.smartinvest.domain.model.BondAmortizationKind
import com.smartinvest.domain.model.BondLaw
import com.smartinvest.domain.model.CouponFrequency
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.Holding
import com.smartinvest.domain.model.QuoteUnit
import com.smartinvest.domain.model.SovereignBondCatalog
import com.smartinvest.domain.model.SovereignBondProfile
import com.smartinvest.domain.repository.InvestmentRepository
import com.smartinvest.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.roundToLong

data class HoldingForm(
    val id: Long = 0,
    val symbol: String = "",
    val name: String = "",
    val assetType: AssetType = AssetType.LECAP,
    val currency: CurrencyCode = CurrencyCode.ARS,
    val valueText: String = "",
    val altCurrencyValueText: String = "",
    val manualValuationLocked: Boolean = true,
    val mepRate: Double = 1_000.0,
    val latestQuotePrice: Double? = null,
    val latestQuoteDate: LocalDate? = null,
    val costText: String = "",
    val deltaAmountText: String = "",
    val tnaText: String = "",
    val remuneratedCapText: String = "",
    val maturity: LocalDate? = null,
    val notes: String = "",
    val marketKey: String = "",
    val quantityText: String = "",
    val quoteUnit: QuoteUnit = QuoteUnit.PER_UNIT,
    val isWallet: Boolean = false,
    val settlementDays: Int = 1,
    /** Remunerated account: project the principal forward every day with the TNA. */
    val autoCompoundDaily: Boolean = false,
    /** Date the principal was loaded / accrual starts. */
    val anchorDate: LocalDate? = null,
    /** Value loaded from the database, used to detect an explicit principal update. */
    val originalValueCents: Long = 0,
    // Sovereign bond structure (only used when assetType == SOVEREIGN_BOND).
    val couponRateText: String = "",
    val bondFrequency: CouponFrequency = CouponFrequency.SEMIANNUAL,
    val bondAmortization: BondAmortizationKind = BondAmortizationKind.BULLET,
    val residualText: String = "",
    val bondLaw: BondLaw = BondLaw.ARGENTINA,
    val firstCoupon: LocalDate? = null,
    val holdToMaturity: Boolean = true,
    val hasBondProfile: Boolean = false,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val error: String? = null,
    val infoMessage: String? = null,
    val saved: Boolean = false,
    val deleted: Boolean = false,
)

@HiltViewModel
class HoldingEditorViewModel @Inject constructor(
    private val investments: InvestmentRepository,
    private val settingsRepository: SettingsRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val holdingId: Long = savedStateHandle.get<String>("holdingId")?.toLongOrNull() ?: 0L
    private val form = MutableStateFlow(HoldingForm(id = holdingId))

    val uiState = form.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        HoldingForm(id = holdingId),
    )

    init {
        viewModelScope.launch {
            val fxRates = runCatching { investments.observeFxRates().first() }.getOrDefault(emptyList())
            val fallbackMep = runCatching { settingsRepository.currentSettings().fallbackMepRate }.getOrDefault(1_000.0)
            val (mep, _) = PortfolioValuationEngine.mepRate(fxRates, fallbackMep)
            val allQuotes = runCatching { investments.observeAllQuotes().first() }.getOrDefault(emptyList())

            if (holdingId > 0) {
                val holding = investments.observeHoldings().first().firstOrNull { it.id == holdingId }
                if (holding == null) {
                    form.update { it.copy(isLoading = false, mepRate = mep, error = "El activo ya no existe") }
                } else {
                    val latestQuote = PortfolioValuationEngine.quotesFor(holding, allQuotes).lastOrNull()
                    form.update {
                        fromHolding(holding).copy(
                            mepRate = mep,
                            latestQuotePrice = latestQuote?.price,
                            latestQuoteDate = latestQuote?.date,
                        )
                    }
                }
            } else {
                form.update { it.copy(isLoading = false, mepRate = mep) }
            }
        }
    }

    fun setSymbol(value: String) = form.update { it.copy(symbol = value.uppercase(), error = null) }
    fun setName(value: String) = form.update { it.copy(name = value, error = null) }
    fun setType(value: AssetType) = form.update {
        val cleanSym = it.symbol.trim().uppercase()
        val nextCurrency = when {
            value != AssetType.SOVEREIGN_BOND -> it.currency
            cleanSym in setOf("AO27", "AL30", "GD30", "GD35") -> CurrencyCode.ARS
            cleanSym.isBlank() || cleanSym.endsWith("D") -> CurrencyCode.USD
            else -> it.currency
        }
        it.copy(
            assetType = value,
            isWallet = if (value == AssetType.FCI) it.isWallet else false,
            settlementDays = if (value == AssetType.FCI) it.settlementDays else 1,
            currency = nextCurrency,
            quoteUnit = if (value == AssetType.SOVEREIGN_BOND) QuoteUnit.PER_100_NOMINAL else it.quoteUnit,
            error = null,
        )
    }
    fun setCurrency(value: CurrencyCode) = form.update { it.copy(currency = value, error = null) }
    fun setValue(value: String) = form.update {
        it.copy(
            valueText = value,
            manualValuationLocked = if (value.isNotBlank()) true else it.manualValuationLocked,
            error = null,
        )
    }
    fun setAltCurrencyValue(value: String) = form.update { it.copy(altCurrencyValueText = value, error = null) }
    fun setManualValuationLocked(locked: Boolean) = form.update {
        it.copy(manualValuationLocked = locked, error = null)
    }

    fun convertAltCurrencyToValue() {
        val current = form.value
        val altCents = MoneyParser.parseToCents(current.altCurrencyValueText)
        if (altCents == null || altCents <= 0L) {
            form.update { it.copy(error = "Ingresá un monto válido en la moneda alternativa") }
            return
        }
        val mep = current.mepRate.takeIf { it > 0.0 } ?: 1_000.0
        val convertedCents = if (current.currency == CurrencyCode.ARS) {
            // Alt currency is USD -> convert to ARS
            (altCents * mep).roundToLong()
        } else {
            // Alt currency is ARS -> convert to USD
            (altCents / mep).roundToLong()
        }
        form.update {
            it.copy(
                valueText = centsInput(convertedCents),
                altCurrencyValueText = "",
                manualValuationLocked = true,
                error = null,
            )
        }
    }

    fun applyCalculatedValuation() {
        val current = form.value
        val qty = QuantityParser.parse(current.quantityText) ?: 0.0
        val price = current.latestQuotePrice ?: 0.0
        if (qty <= 0.0 || price <= 0.0) {
            form.update { it.copy(error = "Configurá cantidad y sincronizá la cotización para calcular") }
            return
        }
        val factor = if (current.quoteUnit == QuoteUnit.PER_100_NOMINAL) 0.01 else 1.0
        val calcCents = (price * factor * qty * 100.0).roundToLong()
        form.update {
            it.copy(
                valueText = centsInput(calcCents),
                manualValuationLocked = false,
                error = null,
            )
        }
    }
    fun setCost(value: String) = form.update { it.copy(costText = value, error = null) }
    fun setDeltaAmount(value: String) = form.update { it.copy(deltaAmountText = value, error = null) }
    fun setTna(value: String) = form.update { it.copy(tnaText = value, error = null) }
    fun setRemuneratedCap(value: String) = form.update { it.copy(remuneratedCapText = value, error = null) }

    fun setAutoCompoundDaily(value: Boolean) = form.update {
        it.copy(
            autoCompoundDaily = value,
            anchorDate = when {
                !value -> it.anchorDate
                it.anchorDate != null -> it.anchorDate
                else -> DateUtils.today()
            },
            error = null,
        )
    }

    fun setAnchorDate(value: LocalDate?) = form.update {
        it.copy(anchorDate = value, error = null)
    }

    /** Balance projected to today with the current principal, TNA and anchor date. */
    fun projectedValueCents(today: LocalDate = DateUtils.today()): Long {
        val current = form.value
        val principal = MoneyParser.parseToCents(current.valueText) ?: 0L
        val tna = current.tnaText.trim().replace(',', '.').toDoubleOrNull() ?: 0.0
        val cap = MoneyParser.parseToCents(current.remuneratedCapText) ?: 0L
        return PortfolioValuationEngine.compoundedValueCents(
            principalCents = principal,
            tnaPercent = tna,
            anchorDate = current.anchorDate,
            asOf = today,
            capCents = cap,
        )
    }

    /**
     * Moves the accrued interest into the principal: the projected balance becomes the
     * new capital and the accrual re-anchors to today, so nothing is counted twice.
     */
    fun capitalizeAccrued() {
        val projected = projectedValueCents()
        if (projected <= 0L) return
        form.update {
            it.copy(
                valueText = centsInput(projected),
                originalValueCents = projected,
                anchorDate = DateUtils.today(),
                manualValuationLocked = true,
                error = null,
            )
        }
    }

    fun applyFundsDelta(add: Boolean) {
        val current = form.value
        val deltaCents = MoneyParser.parseToCents(current.deltaAmountText)
        if (deltaCents == null || deltaCents <= 0L) {
            form.update { it.copy(error = "Ingresá un monto válido para sumar o retirar") }
            return
        }
        val oldValueCents = MoneyParser.parseToCents(current.valueText) ?: 0L
        val newValueCents = if (add) {
            oldValueCents + deltaCents
        } else {
            if (deltaCents > oldValueCents) {
                form.update { it.copy(error = "El retiro supera la valuación actual del activo") }
                return
            }
            oldValueCents - deltaCents
        }

        val oldCostCents = MoneyParser.parseToCents(current.costText) ?: 0L
        val newCostCents = when {
            oldCostCents <= 0L -> 0L
            add -> oldCostCents + deltaCents
            oldValueCents > 0L -> (oldCostCents.toDouble() * newValueCents.toDouble() / oldValueCents.toDouble()).toLong()
            else -> 0L
        }

        val oldQty = QuantityParser.parse(current.quantityText) ?: 0.0
        val newQtyText = if (oldQty > 0.0 && oldValueCents > 0L) {
            val scaledQty = oldQty * (newValueCents.toDouble() / oldValueCents.toDouble())
            QuantityParser.format(scaledQty).ifBlank { current.quantityText }
        } else {
            current.quantityText
        }

        val sign = if (add) "+" else "-"
        val dateLabel = com.smartinvest.core.time.DateUtils.today()
            .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
        val formattedDelta = if (current.currency == CurrencyCode.USD) {
            com.smartinvest.core.money.MoneyFormatter.usd(deltaCents)
        } else {
            com.smartinvest.core.money.MoneyFormatter.ars(deltaCents)
        }
        val logEntry = "$dateLabel: $sign$formattedDelta"
        val updatedNotes = if (current.notes.isBlank()) logEntry else "${current.notes.trim()}\n$logEntry"

        form.update {
            it.copy(
                valueText = centsInput(newValueCents),
                costText = if (newCostCents > 0L) centsInput(newCostCents) else it.costText,
                quantityText = newQtyText,
                deltaAmountText = "",
                notes = updatedNotes,
                error = null,
            )
        }
    }
    fun setMaturity(value: LocalDate?) = form.update { it.copy(maturity = value, error = null) }
    fun setNotes(value: String) = form.update { it.copy(notes = value) }
    fun setMarketKey(value: String) = form.update { it.copy(marketKey = value, error = null) }
    fun setQuantity(value: String) = form.update { it.copy(quantityText = value, error = null) }
    fun setQuoteUnit(value: QuoteUnit) = form.update { it.copy(quoteUnit = value, error = null) }
    fun setWallet(value: Boolean) = form.update {
        it.copy(
            isWallet = value,
            settlementDays = if (value) 0 else it.settlementDays,
            error = null,
        )
    }
    fun setSettlementDays(value: Int) = form.update {
        it.copy(settlementDays = value.coerceIn(0, 10), error = null)
    }
    fun setCouponRate(value: String) = form.update {
        it.copy(couponRateText = value, hasBondProfile = true, error = null)
    }
    fun setBondFrequency(value: CouponFrequency) = form.update {
        it.copy(bondFrequency = value, hasBondProfile = true, error = null)
    }
    fun setBondAmortization(value: BondAmortizationKind) = form.update {
        it.copy(bondAmortization = value, hasBondProfile = true, error = null)
    }
    fun setResidual(value: String) = form.update {
        it.copy(residualText = value, hasBondProfile = true, error = null)
    }
    fun setBondLaw(value: BondLaw) = form.update {
        it.copy(bondLaw = value, hasBondProfile = true, error = null)
    }
    fun setFirstCoupon(value: LocalDate?) = form.update {
        it.copy(firstCoupon = value, hasBondProfile = value != null || it.hasBondProfile, error = null)
    }
    fun setHoldToMaturity(value: Boolean) = form.update {
        it.copy(holdToMaturity = value, error = null)
    }
    /** Drops the manual structure so the built-in Rava library is used again. */
    fun clearBondProfile() = form.update {
        it.copy(
            couponRateText = "",
            bondFrequency = CouponFrequency.SEMIANNUAL,
            bondAmortization = BondAmortizationKind.BULLET,
            residualText = "",
            bondLaw = BondLaw.ARGENTINA,
            firstCoupon = null,
            hasBondProfile = false,
            error = null,
        )
    }
    fun clearError() = form.update { it.copy(error = null) }
    fun clearInfo() = form.update { it.copy(infoMessage = null) }

    fun importBrokerFileBytes(bytes: ByteArray) {
        val current = form.value
        val filter = current.marketKey.ifBlank { current.symbol }
        val summary = BrokerMovementImporter.parseBrokerFileBytes(bytes, filter)
            .let { parsed ->
                if (parsed.movements.isEmpty() && filter.isNotBlank()) {
                    BrokerMovementImporter.parseBrokerFileBytes(bytes, "")
                } else {
                    parsed
                }
            }
        if (summary.movements.isEmpty()) {
            form.update {
                it.copy(error = "No se encontraron suscripciones, rescates o compras para este activo en el archivo")
            }
            return
        }
        applyImportedSummary(summary)
    }

    fun applyBrokerPresetMovements() {
        val current = form.value
        val movs = BrokerMovementImporter.presetMovementsFor(current.symbol, current.marketKey)
        if (movs.isNullOrEmpty()) {
            form.update { it.copy(error = "No hay movimientos predefinidos para este activo") }
            return
        }
        applyImportedSummary(BrokerMovementImporter.summarize(movs))
    }

    private fun applyImportedSummary(summary: BrokerImportSummary) {
        val current = form.value
        val fmt = { cents: Long ->
            if (current.currency == CurrencyCode.USD) MoneyFormatter.usd(cents) else MoneyFormatter.ars(cents)
        }
        val notesBlock = summary.toNotesBlock(current.currency)
        val nonMovementNotes = current.notes.lineSequence()
            .filter { line -> BrokerMovementImporter.parseMovementNotes(line).isEmpty() }
            .joinToString("\n")
            .trim()
        val combinedNotes = if (nonMovementNotes.isBlank()) notesBlock else "$nonMovementNotes\n$notesBlock"

        val currentValCents = MoneyParser.parseToCents(current.valueText) ?: 0L
        val newValueText = if (currentValCents > 0L) {
            current.valueText
        } else {
            centsInput(summary.netInvestedCents.coerceAtLeast(0L))
        }

        val newQtyText = if (summary.netQuantity > 0.0) {
            QuantityParser.format(summary.netQuantity)
        } else {
            current.quantityText
        }

        val qtyNote = if (summary.netQuantity > 0.0) " · Cantidad: $newQtyText" else ""
        val info = "Importados ${summary.movements.size} movimientos$qtyNote · " +
            "Comprado/Suscripto: ${fmt(summary.totalSubscribedCents)} · " +
            "Rescatado/Vendido: ${fmt(summary.totalRedeemedCents)} · " +
            "Costo neto: ${fmt(summary.netInvestedCents)}"

        form.update {
            it.copy(
                valueText = newValueText,
                costText = if (summary.netInvestedCents > 0L) centsInput(summary.netInvestedCents) else it.costText,
                quantityText = newQtyText,
                notes = combinedNotes,
                infoMessage = info,
                error = null,
            )
        }
    }

    fun applyPreset(preset: MarketPreset) {
        form.update {
            it.copy(
                symbol = preset.symbol,
                name = preset.name,
                assetType = preset.assetType,
                currency = preset.currency,
                quoteUnit = preset.quoteUnit,
                marketKey = preset.marketKey,
                settlementDays = preset.settlementDays,
                maturity = preset.maturityDate ?: it.maturity,
                isWallet = preset.symbol.equals("MP-ARS", ignoreCase = true),
                autoCompoundDaily = preset.autoCompoundDaily,
                anchorDate = if (preset.autoCompoundDaily) {
                    it.anchorDate ?: DateUtils.today()
                } else {
                    null
                },
                couponRateText = "",
                bondFrequency = CouponFrequency.SEMIANNUAL,
                bondAmortization = BondAmortizationKind.BULLET,
                residualText = "",
                bondLaw = BondLaw.ARGENTINA,
                firstCoupon = null,
                hasBondProfile = false,
                error = null,
            )
        }
    }

    fun save() {
        val current = form.value
        if (current.isSaving) return
        if (current.symbol.isBlank()) {
            form.update { it.copy(error = "Ingresá el ticker o símbolo") }
            return
        }
        val quantity = QuantityParser.parse(current.quantityText) ?: 0.0
        if (quantity < 0.0) {
            form.update { it.copy(error = "Cantidad inválida") }
            return
        }
        val normalizedKey = MarketKeyParser.normalize(current.marketKey)
        val value = if (current.valueText.isBlank() && quantity > 0.0 && normalizedKey.isNotBlank()) {
            0L
        } else {
            MoneyParser.parseToCents(current.valueText)
        }
        if (value == null) {
            form.update { it.copy(error = "Ingresá una valuación o configurá cantidad + fuente automática") }
            return
        }
        val cost = if (current.costText.isBlank()) 0L else MoneyParser.parseToCents(current.costText)
        if (cost == null) {
            form.update { it.copy(error = "Costo inválido") }
            return
        }
        val tna = current.tnaText.trim().replace(',', '.').toDoubleOrNull()

        // A remunerated account re-anchors only when the user explicitly changes the
        // principal (or creates the holding). Editing the TNA keeps the accrued interest.
        val anchorDate = when {
            current.id == 0L -> current.anchorDate ?: DateUtils.today()
            value != current.originalValueCents -> DateUtils.today()
            else -> current.anchorDate ?: DateUtils.today()
        }
        val capCents = if (current.remuneratedCapText.isBlank()) {
            0L
        } else {
            MoneyParser.parseToCents(current.remuneratedCapText) ?: 0L
        }
        val notesWithLock = PortfolioReconciliationEngine.withManualValuationLock(
            notes = current.notes.trim(),
            locked = current.manualValuationLocked && value > 0L,
            date = anchorDate,
        )
        val finalNotes = PortfolioReconciliationEngine.withRemuneratedCap(
            notes = notesWithLock,
            capCents = capCents,
        )

        val isWallet = current.isWallet && current.assetType == AssetType.FCI
        val bondProfile = if (current.assetType == AssetType.SOVEREIGN_BOND) {
            buildBondProfile(current)
        } else {
            null
        }
        val effectiveQuantity = if (
            current.id > 0L &&
            value > 0L &&
            value != current.originalValueCents &&
            quantity > 0.0 &&
            (current.isWallet || current.assetType == AssetType.FCI)
        ) {
            val price = current.latestQuotePrice ?: 0.0
            if (price > 0.0) {
                val factor = if (current.quoteUnit == QuoteUnit.PER_100_NOMINAL) 0.01 else 1.0
                (value / 100.0) / (price * factor)
            } else if (current.originalValueCents > 0L) {
                quantity * (value.toDouble() / current.originalValueCents.toDouble())
            } else {
                quantity
            }
        } else {
            quantity
        }
        val holding = Holding(
            id = current.id,
            symbol = current.symbol.trim().uppercase(),
            name = current.name.trim(),
            assetType = current.assetType,
            currency = current.currency,
            currentValueCents = value,
            costCents = if (isWallet) value else cost,
            tnaPercent = tna,
            maturityDate = current.maturity,
            notes = finalNotes,
            marketKey = normalizedKey,
            source = MarketKeyParser.sourceFor(normalizedKey),
            quantity = effectiveQuantity,
            quoteUnit = current.quoteUnit,
            isWallet = isWallet,
            settlementDays = if (current.assetType == AssetType.FCI) current.settlementDays else 1,
            bondProfile = bondProfile,
            autoCompoundDaily = current.autoCompoundDaily,
        )

        form.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            runCatching {
                investments.upsertHolding(holding)
                if (normalizedKey.isNotBlank()) {
                    runCatching { investments.syncMarketQuotes() }
                }
                runCatching { investments.refreshSnapshot() }
            }
                .onSuccess { form.update { it.copy(isSaving = false, saved = true) } }
                .onFailure { error ->
                    form.update {
                        it.copy(isSaving = false, error = error.message ?: "No se pudo guardar el activo")
                    }
                }
        }
    }

    fun delete() {
        val id = form.value.id
        if (id <= 0) return
        viewModelScope.launch {
            runCatching { investments.deleteHolding(id) }
                .onSuccess { form.update { it.copy(deleted = true) } }
                .onFailure { error ->
                    form.update { it.copy(error = error.message ?: "No se pudo eliminar el activo") }
                }
        }
    }

    private fun fromHolding(holding: Holding): HoldingForm = HoldingForm(
        id = holding.id,
        symbol = holding.symbol,
        name = holding.name,
        assetType = holding.assetType,
        currency = holding.currency,
        valueText = centsInput(holding.currentValueCents),
        manualValuationLocked = PortfolioReconciliationEngine.isManualValuationLocked(holding) ||
            holding.currentValueCents > 0L,
        costText = if (holding.costCents > 0) centsInput(holding.costCents) else "",
        tnaText = holding.tnaPercent?.takeIf { it > 0.0 }?.toString()?.replace('.', ',') ?: "",
        remuneratedCapText = PortfolioReconciliationEngine.remuneratedCapCents(holding)
            .takeIf { it > 0L }
            ?.let(::centsInput)
            .orEmpty(),
        maturity = holding.maturityDate,
        notes = holding.notes,
        marketKey = holding.marketKey,
        quantityText = if (holding.quantity > 0.0) QuantityParser.format(holding.quantity) else "",
        quoteUnit = holding.quoteUnit,
        isWallet = holding.isWallet,
        settlementDays = holding.settlementDays,
        autoCompoundDaily = holding.autoCompoundDaily,
        anchorDate = PortfolioReconciliationEngine.manualValuationDate(holding),
        originalValueCents = holding.currentValueCents,
        couponRateText = holding.bondProfile?.couponRatePercent
            ?.takeIf { it > 0.0 }
            ?.let { it.toString().replace('.', ',') }
            ?: "",
        bondFrequency = holding.bondProfile?.frequency ?: CouponFrequency.SEMIANNUAL,
        bondAmortization = holding.bondProfile?.amortization ?: BondAmortizationKind.BULLET,
        residualText = holding.bondProfile?.residualPercent
            ?.takeIf { it in 0.01..99.99 }
            ?.let { it.toString().replace('.', ',') }
            ?: "",
        bondLaw = holding.bondProfile?.law ?: BondLaw.ARGENTINA,
        firstCoupon = holding.bondProfile?.firstCouponDate,
        holdToMaturity = holding.bondProfile?.holdToMaturity ?: true,
        hasBondProfile = holding.bondProfile != null &&
            ((holding.bondProfile.couponRatePercent > 0.0 && !holding.bondProfile.hasCustomSchedule) ||
                holding.bondProfile.firstCouponEpochDay != null),
        isLoading = false,
    )

    /**
     * Returns the manual structure only when the user filled something or disabled
     * `holdToMaturity`. Otherwise the holding keeps `bondProfile = null` and the
     * built-in [SovereignBondCatalog] supplies the exact Rava schedule.
     */
    private fun buildBondProfile(form: HoldingForm): SovereignBondProfile? {
        if (!form.hasBondProfile) {
            if (form.holdToMaturity) return null
            val base = SovereignBondCatalog.profileFor(form.symbol) ?: SovereignBondProfile()
            return base.copy(holdToMaturity = false)
        }
        val coupon = form.couponRateText.trim().replace(',', '.').toDoubleOrNull() ?: 0.0
        val residual = form.residualText.trim().replace(',', '.').toDoubleOrNull() ?: 100.0
        return SovereignBondProfile(
            couponRatePercent = coupon.coerceAtLeast(0.0),
            frequency = form.bondFrequency,
            amortization = form.bondAmortization,
            residualPercent = residual.takeIf { it in 0.01..100.0 } ?: 100.0,
            firstCouponEpochDay = form.firstCoupon?.toEpochDay(),
            maturityEpochDay = form.maturity?.toEpochDay() ?: SovereignBondCatalog
                .profileFor(form.symbol)
                ?.maturityEpochDay,
            law = form.bondLaw,
            sourceLabel = "Estructura manual",
            holdToMaturity = form.holdToMaturity,
        )
    }

    private fun centsInput(cents: Long): String =
        if (cents <= 0) "" else (cents / 100.0).toString().replace('.', ',')
}
