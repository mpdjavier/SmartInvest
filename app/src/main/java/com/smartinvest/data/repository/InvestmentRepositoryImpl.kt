package com.smartinvest.data.repository

import com.smartinvest.core.time.DateUtils
import com.smartinvest.data.local.dao.BrokerMovementDao
import com.smartinvest.data.local.dao.FxRateDao
import com.smartinvest.data.local.dao.InstrumentQuoteDao
import com.smartinvest.data.local.dao.ManualPositionDao
import com.smartinvest.data.local.entity.InstrumentQuoteEntity
import com.smartinvest.data.mapper.toDomain
import com.smartinvest.data.mapper.toEntity
import com.smartinvest.data.network.ArgentinaDatosService
import com.smartinvest.data.network.DolarApiService
import com.smartinvest.data.network.MarketDataService
import com.smartinvest.data.network.MarketFetch
import com.smartinvest.data.network.MarketKeyParser
import com.smartinvest.data.network.toDomain
import com.smartinvest.di.IoDispatcher
import com.smartinvest.domain.engine.HoldingsEngine
import com.smartinvest.domain.engine.ManualPositionEngine
import com.smartinvest.domain.model.FxRate
import com.smartinvest.domain.model.Holding
import com.smartinvest.domain.model.HoldingCatalog
import com.smartinvest.domain.model.InstrumentQuote
import com.smartinvest.domain.model.MacroMarketSnapshot
import com.smartinvest.domain.model.ManualPosition
import com.smartinvest.domain.model.StoredBrokerMovement
import com.smartinvest.domain.repository.InvestmentRepository
import com.smartinvest.domain.repository.MarketSyncResult
import com.smartinvest.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class InvestmentRepositoryImpl @Inject constructor(
    private val brokerMovementDao: BrokerMovementDao,
    private val instrumentQuoteDao: InstrumentQuoteDao,
    private val fxRateDao: FxRateDao,
    private val manualPositionDao: ManualPositionDao,
    private val marketDataService: MarketDataService,
    private val dolarApi: DolarApiService,
    private val argentinaDatos: ArgentinaDatosService,
    private val settingsRepository: SettingsRepository,
    @IoDispatcher private val io: CoroutineDispatcher,
) : InvestmentRepository {

    override fun observeMovements(symbol: String?): Flow<List<StoredBrokerMovement>> =
        if (symbol.isNullOrBlank()) {
            brokerMovementDao.observeAll().map { list -> list.map { it.toDomain() } }
        } else {
            brokerMovementDao.observeBySymbol(symbol).map { list -> list.map { it.toDomain() } }
        }

    override fun observeAllQuotes(): Flow<List<InstrumentQuote>> =
        instrumentQuoteDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeQuotesForMarket(marketKey: String): Flow<List<InstrumentQuote>> =
        instrumentQuoteDao.observeForMarket(marketKey).map { list -> list.map { it.toDomain() } }

    override fun observeFxRates(): Flow<List<FxRate>> =
        fxRateDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeManualPositions(): Flow<List<ManualPosition>> =
        manualPositionDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun addManualPosition(position: ManualPosition): Result<ManualPosition> =
        withContext(io) {
            runCatching {
                val cleanSymbol = position.symbol.trim().uppercase()
                require(cleanSymbol.isNotBlank()) { "Ingresá un ticker o símbolo" }
                require(position.investedAmountCents > 0L) { "Ingresá un monto invertido mayor a cero" }

                val descriptor = HoldingCatalog.resolveManualDescriptor(
                    rawTicker = cleanSymbol,
                    fallbackType = position.assetType,
                    fallbackCurrency = position.currency,
                )
                val now = System.currentTimeMillis()
                var entryPrice = position.entryPrice.takeIf { it > 0.0 }
                var candidate = position.copy(
                    symbol = descriptor.symbol,
                    name = descriptor.name.ifBlank { cleanSymbol },
                    assetType = descriptor.assetType,
                    currency = descriptor.currency,
                    quoteUnit = descriptor.quoteUnit,
                    marketKey = descriptor.marketKey,
                    source = descriptor.source,
                    entryPrice = entryPrice ?: 0.0,
                    entryDate = position.entryDate,
                    createdAt = position.createdAt.takeIf { it > 0L } ?: now,
                    updatedAt = now,
                )

                val today = DateUtils.today()
                val fetch = if (candidate.marketKey.isNotBlank()) {
                    runCatching {
                        marketDataService.fetchForHolding(
                            ManualPositionEngine.toHolding(candidate, mepRate = 1.0),
                            today,
                        )
                    }.getOrNull()
                } else {
                    null
                }

                if (entryPrice == null) {
                    val latest = fetch?.latestPrice?.takeIf { it > 0.0 }
                        ?: throw IllegalStateException(
                            "No se pudo obtener la cotización de $cleanSymbol. " +
                                "Ingresá el precio de compra manualmente.",
                        )
                    entryPrice = latest
                    candidate = candidate.copy(entryPrice = latest)
                }

                if (fetch != null && fetch.history.isNotEmpty()) {
                    storeQuotes(
                        holding = ManualPositionEngine.toHolding(candidate, mepRate = 1.0),
                        normalizedKey = MarketKeyParser.normalize(candidate.marketKey),
                        fetch = fetch,
                        fetchedAt = now,
                    )
                }

                val id = manualPositionDao.insert(candidate.toEntity())
                candidate.copy(id = id)
            }
        }

    override suspend fun deleteManualPosition(id: Long) = withContext(io) {
        manualPositionDao.deleteById(id)
    }

    override suspend fun syncMarketQuotes(): MarketSyncResult = withContext(io) {
        val movements = brokerMovementDao.getAll().map { it.toDomain() }
        val derived = HoldingsEngine.derive(movements)
        val manualPositions = manualPositionDao.getAll().map { it.toDomain() }
        val manualHoldings = manualPositions.map { ManualPositionEngine.toHolding(it, mepRate = 1.0) }
        val allHoldings = derived.holdings + manualHoldings
        val syncableHoldings = allHoldings
            .filter { it.marketKey.isNotBlank() && MarketKeyParser.parse(it.marketKey) != null }
            .distinctBy { MarketKeyParser.normalize(it.marketKey) }

        if (syncableHoldings.isEmpty()) {
            return@withContext MarketSyncResult(
                syncedCount = 0,
                skippedCount = allHoldings.size,
                errors = emptyList(),
            )
        }

        val today = DateUtils.today()
        val now = System.currentTimeMillis()
        var synced = 0
        val errors = mutableListOf<String>()

        for (holding in syncableHoldings) {
            val normalizedKey = MarketKeyParser.normalize(holding.marketKey)
            runCatching {
                marketDataService.fetchForHolding(holding, today)
            }.onSuccess { fetch ->
                if (fetch != null && fetch.history.isNotEmpty()) {
                    storeQuotes(holding, normalizedKey, fetch, now)
                    synced++
                }
            }.onFailure { err ->
                errors += "${holding.symbol}: ${err.message ?: "error de conexión"}"
            }
        }

        instrumentQuoteDao.deleteOlderThan(today.minusDays(730).toEpochDay())

        MarketSyncResult(
            syncedCount = synced,
            skippedCount = (allHoldings.size - syncableHoldings.size).coerceAtLeast(0),
            errors = errors,
        )
    }

    private suspend fun storeQuotes(
        holding: Holding,
        normalizedKey: String,
        fetch: MarketFetch,
        fetchedAt: Long,
    ) {
        val entities = fetch.history.map { pt ->
            InstrumentQuoteEntity(
                marketKey = normalizedKey,
                symbol = holding.symbol,
                source = fetch.source,
                price = pt.price,
                currency = holding.currency,
                quoteUnit = holding.quoteUnit,
                dateEpochDay = pt.date.toEpochDay(),
                fetchedAt = fetchedAt,
            )
        }
        instrumentQuoteDao.upsertAll(entities)
        instrumentQuoteDao.deleteForMarketAfter(normalizedKey, fetch.latestDate.toEpochDay())
    }

    override suspend fun refreshDollarRates(): Result<List<FxRate>> = withContext(io) {
        runCatching {
            val rates = dolarApi.getDollarRates()
                .map { it.toDomain() }
                .filter { it.mid > 0.0 }
            if (rates.isNotEmpty()) {
                fxRateDao.upsertAll(rates.map { it.toEntity() })
            }
            rates
        }
    }

    override suspend fun refreshMacroMarket(force: Boolean): Result<MacroMarketSnapshot> =
        withContext(io) {
            val current = settingsRepository.currentSettings()
            val previous = current.macroMarket
            val age = System.currentTimeMillis() - previous.fetchedAtMillis
            val fresh = previous.fetchedAtMillis > 0L &&
                age in 0..MACRO_SNAPSHOT_TTL_MILLIS &&
                previous.hasAnyData
            if (!force && fresh) return@withContext Result.success(previous)

            runCatching {
                val sources = mutableListOf<String>()

                val countrySeries = runCatching { argentinaDatos.countryRiskHistory() }
                    .onSuccess { if (it.isNotEmpty()) sources += "ArgentinaDatos · riesgo país" }
                    .getOrDefault(emptyList())
                val fxSeries = listOf(
                    "MEP" to runCatching { argentinaDatos.mepHistory() },
                    "mayorista" to runCatching { argentinaDatos.wholesaleHistory() },
                    "blue" to runCatching { argentinaDatos.blueHistory() },
                    "oficial" to runCatching { argentinaDatos.officialHistory() },
                ).map { (label, result) ->
                    val series = result.getOrDefault(emptyList())
                    if (series.isNotEmpty()) sources += "ArgentinaDatos · dólar $label"
                    label to series
                }.toMap()

                val fixedTerm = runCatching { argentinaDatos.fixedTermRates() }
                    .onSuccess { if (it.isNotEmpty()) sources += "ArgentinaDatos · tasas plazo fijo (BCRA)" }
                    .getOrDefault(emptyList())

                fun latestCountryOnOrBefore(date: LocalDate) = countrySeries
                    .filter { it.fecha.isNotBlank() && it.valor > 0 && it.fecha <= date.toString() }
                    .maxByOrNull { it.fecha }

                fun saleOnOrBefore(
                    series: List<com.smartinvest.data.network.ArgentinaDolarPointDto>,
                    date: LocalDate?,
                ): Double? {
                    val point = series
                        .filter {
                            it.fecha.isNotBlank() &&
                                (it.venta ?: 0.0) > 0.0 &&
                                (date == null || it.fecha <= date.toString())
                        }
                        .maxByOrNull { it.fecha }
                    return point?.venta?.takeIf { it > 0.0 }
                }

                val countryLast = countrySeries
                    .filter { it.fecha.isNotBlank() && it.valor > 0 }
                    .maxByOrNull { it.fecha }
                val countryDate = countryLast?.fecha
                val countryBase = countryDate
                    ?.let { runCatching { LocalDate.parse(it).minusDays(30) }.getOrNull() }
                    ?.let { latestCountryOnOrBefore(it) }
                val countryChange = if (countryLast != null && countryBase != null) {
                    countryLast.valor - countryBase.valor
                } else {
                    previous.countryRisk30dChange
                }

                val mepSeries = fxSeries["MEP"].orEmpty()
                val wholesaleSeries = fxSeries["mayorista"].orEmpty()
                val blueSeries = fxSeries["blue"].orEmpty()

                val mepLast = mepSeries
                    .filter { it.fecha.isNotBlank() && (it.venta ?: 0.0) > 0.0 }
                    .maxByOrNull { it.fecha }
                val wholesaleLast = wholesaleSeries
                    .filter { it.fecha.isNotBlank() && (it.venta ?: 0.0) > 0.0 }
                    .maxByOrNull { it.fecha }
                val blueLast = blueSeries
                    .filter { it.fecha.isNotBlank() && (it.venta ?: 0.0) > 0.0 }
                    .maxByOrNull { it.fecha }
                val fxDate = listOfNotNull(mepLast?.fecha, wholesaleLast?.fecha).minOrNull()

                val mep = saleOnOrBefore(mepSeries, null)
                val wholesale = saleOnOrBefore(wholesaleSeries, null)
                val blue = saleOnOrBefore(blueSeries, null)
                val fxGap = if (mep != null && wholesale != null && wholesale > 0.0) {
                    (mep / wholesale - 1.0) * 100.0
                } else {
                    previous.fxGapPercent
                }
                val blueGap = if (blue != null && wholesale != null && wholesale > 0.0) {
                    (blue / wholesale - 1.0) * 100.0
                } else {
                    previous.blueGapPercent
                }
                val fxGap14dAgo = fxDate
                    ?.let { runCatching { LocalDate.parse(it).minusDays(14) }.getOrNull() }
                    ?.let { target ->
                        val mep14 = saleOnOrBefore(mepSeries, target)
                        val wholesale14 = saleOnOrBefore(wholesaleSeries, target)
                        if (mep14 != null && wholesale14 != null && wholesale14 > 0.0) {
                            (mep14 / wholesale14 - 1.0) * 100.0
                        } else {
                            null
                        }
                    }
                    ?: previous.fxGap14dAgoPercent
                    ?: current.previousFxGapPercent.takeIf { it >= 0.0 }

                val rawTna = fixedTerm
                    .mapNotNull { (it.tnaClientes ?: it.tnaNoClientes)?.takeIf { value -> value > 0.0 } }
                    .sorted()
                val medianTna = when {
                    rawTna.isEmpty() -> null
                    rawTna.size % 2 == 1 -> rawTna[rawTna.size / 2]
                    else -> (rawTna[rawTna.size / 2 - 1] + rawTna[rawTna.size / 2]) / 2.0
                }
                val shortTna = medianTna?.let { if (it <= 1.0) it * 100.0 else it }

                val snapshot = MacroMarketSnapshot(
                    fetchedAtMillis = System.currentTimeMillis(),
                    countryRiskPoints = countryLast?.valor
                        ?: previous.countryRiskPoints
                        ?: current.countryRiskPoints.takeIf { it > 0 },
                    countryRiskDate = countryDate ?: previous.countryRiskDate,
                    countryRisk30dChange = countryChange,
                    fxGapPercent = fxGap,
                    fxGap14dAgoPercent = fxGap14dAgo,
                    blueGapPercent = blueGap,
                    shortTnaPercent = shortTna ?: previous.shortTnaPercent,
                    shortTnaDate = if (shortTna != null) {
                        DateUtils.today().toString()
                    } else {
                        previous.shortTnaDate
                    },
                    officialRate = saleOnOrBefore(fxSeries["oficial"].orEmpty(), null)
                        ?: previous.officialRate,
                    mepRate = mep ?: previous.mepRate,
                    wholesaleRate = wholesale ?: previous.wholesaleRate,
                    blueRate = blue ?: previous.blueRate,
                    fxDate = fxDate ?: previous.fxDate,
                    sources = sources.distinct().ifEmpty { previous.sources },
                )
                require(snapshot.hasAnyData) {
                    "Las fuentes alternativas no devolvieron datos macro"
                }
                settingsRepository.update {
                    it.copy(macroMarketJson = MacroMarketSnapshot.encode(snapshot))
                }
                snapshot
            }
        }

    override suspend fun clearAllMovements() = withContext(io) {
        brokerMovementDao.deleteAll()
    }

    private companion object {
        const val MACRO_SNAPSHOT_TTL_MILLIS = 12L * 60L * 60L * 1000L
    }
}
