package de.tsi.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.tsi.app.core.Analysis
import de.tsi.app.core.Backtest
import de.tsi.app.core.BacktestResult
import de.tsi.app.core.Bench
import de.tsi.app.core.Benchmarks
import de.tsi.app.core.EventCalendar
import de.tsi.app.core.Fundamentals
import de.tsi.app.core.News
import de.tsi.app.core.NewsItem
import de.tsi.app.core.NewsRadar
import de.tsi.app.core.Profile
import de.tsi.app.core.RadarContext
import de.tsi.app.core.HttpException
import de.tsi.app.core.MarketContext
import de.tsi.app.core.MarketView
import de.tsi.app.core.SearchHit
import de.tsi.app.core.Settings
import de.tsi.app.core.StockData
import de.tsi.app.core.Macro
import de.tsi.app.core.Prices
import de.tsi.app.core.Sec
import de.tsi.app.core.Yahoo
import de.tsi.app.core.Ids
import de.tsi.app.core.SecurityIds
import de.tsi.app.core.Candidate
import de.tsi.app.core.Discovery
import de.tsi.app.core.Horizon
import de.tsi.app.core.Mentions
import de.tsi.app.core.Region
import de.tsi.app.core.Reports
import de.tsi.app.core.ScanResult
import de.tsi.app.core.ScoreResult
import de.tsi.app.core.Series
import de.tsi.app.core.Spark
import de.tsi.app.core.UEntry
import de.tsi.app.core.Universe
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalDate

data class NewsState(
    val loading: Boolean = false,
    val items: List<NewsItem> = emptyList(),
    val error: String? = null,
    val fetchedAt: Long = 0L,
)

data class RadarState(
    val loading: Boolean = false,
    val result: NewsRadar.Result? = null,
    val error: String? = null,
)

data class IdsState(val loading: Boolean = false, val ids: SecurityIds? = null, val error: String? = null, val done: Boolean = false)

data class ReportsState(
    val loading: Boolean = false,
    val mentions: Map<String, Mentions> = emptyMap(),
    val headlines: Int = 0,
    val fetchedAt: Long = 0L,
    val error: String? = null,
)

enum class PotSort(val label: String) { SCORE("Score"), REPORTS("Berichte") }

/** Eine Zeile der Top-Potential-Liste. */
class PotRow(val c: Candidate, val e: UEntry, val r: ScoreResult, val m: Mentions?, val inWatch: Boolean)

class PotView(
    val rows: List<PotRow>,
    /** ausgeblendet, weil Kurs fast unbewegt (vermutlich Übernahmeangebot) */
    val pinned: List<PotRow>,
    /** nur langfristig: Anzahl Zeilen mit Fundamentaldaten am Listenanfang */
    val withFundamentals: Int,
)

data class Entry(
    val symbol: String,
    val name: String,
    val analysis: Analysis? = null,
    val error: String? = null,
) {
    val loading get() = analysis == null && error == null
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val watchStore = WatchlistStore(app)
    private val settingsStore = SettingsStore(app)
    private val cache = Cache(app)
    private val secrets = SecretStore(app)
    private var watch = watchStore.load()

    var settings by mutableStateOf(settingsStore.load()); private set
    var entries by mutableStateOf(watch.map { Entry(it.symbol, it.name) }); private set
    var market by mutableStateOf<MarketView?>(null); private set
    var backtest by mutableStateOf<BacktestResult?>(null); private set
    var backtestBusy by mutableStateOf(false); private set
    var refreshing by mutableStateOf(false); private set
    var lastUpdate by mutableStateOf<Long?>(null); private set
    var notices by mutableStateOf<List<String>>(emptyList()); private set

    var query by mutableStateOf(""); private set
    var hits by mutableStateOf<List<SearchHit>>(emptyList()); private set
    var searching by mutableStateOf(false); private set
    var searchError by mutableStateOf<String?>(null); private set
    var news by mutableStateOf<Map<String, NewsState>>(emptyMap()); private set
    var radar by mutableStateOf<Map<String, RadarState>>(
        watch.mapNotNull { w -> cache.radarGet(w.symbol)?.let { w.symbol to RadarState(result = it) } }.toMap()
    ); private set
    /** Fortschritt von „Alle bewerten“: (fertig, gesamt), null = läuft nicht */
    var batch by mutableStateOf<Pair<Int, Int>?>(null); private set
    /** Letzte vier Zeichen des gespeicherten Schlüssels (null = keiner) */
    var apiKeyHint by mutableStateOf(secrets.load()?.takeLast(4)); private set

    // Rohdaten (nur auf dem Main-Thread verändert)
    private val stocks = HashMap<String, StockData>()
    private val errors = HashMap<String, String>()
    private val funds = HashMap<String, Fundamentals?>()
    private val profiles = HashMap<String, Profile?>()
    private val calendars = HashMap<String, EventCalendar?>()
    private var ctx = MarketContext.EMPTY

    private var refreshJob: Job? = null
    private var recomputeJob: Job? = null
    private var backtestJob: Job? = null
    private var searchJob: Job? = null

    // ------------------------------------------------------------ Top Potential (Zustand)
    var potRegion by mutableStateOf(Region.DE); private set
    var potHorizon by mutableStateOf(Horizon.SHORT); private set
    /** MDAX/SDAX bzw. null = alle */
    var potSegment by mutableStateOf<String?>(null); private set
    var potSort by mutableStateOf(PotSort.SCORE); private set
    var scans by mutableStateOf<Map<Region, ScanResult>>(emptyMap()); private set
    /** Fortschritt des Kursabrufs (erledigte, gesamte Anfragen) je Region */
    var scanProgress by mutableStateOf<Map<Region, Pair<Int, Int>>>(emptyMap()); private set
    var scanErrors by mutableStateOf<Map<Region, String>>(emptyMap()); private set
    var reportStates by mutableStateOf<Map<Region, ReportsState>>(emptyMap()); private set
    var enriching by mutableStateOf<Region?>(null); private set
    var potNote by mutableStateOf<String?>(null); private set
    var ids by mutableStateOf<Map<String, IdsState>>(emptyMap()); private set
    private val scanJobs = HashMap<Region, Job>()
    private val reportJobs = HashMap<Region, Job>()
    private val enrichedAt = HashMap<Region, Long>()

    /** Fehler in Hintergrundaufgaben dürfen die App nicht beenden: als Hinweis anzeigen. */
    private val errorHandler = CoroutineExceptionHandler { _, e ->
        android.util.Log.e("TSI", "Fehler in Hintergrundaufgabe", e)
        notices = (notices + "Interner Fehler: ${e.javaClass.simpleName}: ${e.message ?: ""}").takeLast(6)
        refreshing = false
        backtestBusy = false
    }

    init { refresh() }

    // ------------------------------------------------------------ Laden

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch(errorHandler) {
            refreshing = true
            val s = settings
            val notes = mutableListOf<String>()
            val list = watch
            val years = s.historyYears
            val sem = Semaphore(4)
            val benchSyms = (list.map { Benchmarks.forSymbol(it.symbol, s.benchmark) } + listOf("^GDAXI", "^GSPC")).distinct()
            val startDay = LocalDate.now().minusYears(s.historyYears.toLong()).minusMonths(2).toEpochDay()

            val stockJobs = list.map { w ->
                async(Dispatchers.IO) { sem.withPermit { w to runCatching { Prices.chart(w.symbol, years, w.name) } } }
            }
            val benchJobs = benchSyms.map { b ->
                async(Dispatchers.IO) { sem.withPermit { b to runCatching { Prices.chart(b, years, Benchmarks.name(b)) } } }
            }
            val vixJob = if (s.useFred) async(Dispatchers.IO) { runCatching { Macro.vix(startDay) } } else null
            val curveStart = LocalDate.now().minusYears(2).minusMonths(1).toEpochDay()
            val curveJob = if (s.useFred) async(Dispatchers.IO) { runCatching { Macro.curve(curveStart) } } else null

            var stale = 0
            for ((w, r) in stockJobs.awaitAll()) {
                r.onSuccess { d ->
                    stocks[w.symbol] = if (w.name.isBlank()) d else d.copy(name = w.name)
                    errors.remove(w.symbol)
                }.onFailure { e ->
                    if (stocks.containsKey(w.symbol)) stale++ else errors[w.symbol] = friendly(e)
                }
            }
            if (stale > 0) notes += "$stale Aktie(n) konnten nicht aktualisiert werden, es werden ältere Kurse gezeigt."

            val benches = HashMap(ctx.benches)
            for ((b, r) in benchJobs.awaitAll()) {
                r.onSuccess { benches[b] = Bench(b, it.series) }
                    .onFailure { notes += "Index ${Benchmarks.name(b)}: ${friendly(it)}" }
            }
            val vix = vixJob?.await()?.onFailure { notes += "VIX: ${friendly(it)}" }?.getOrNull()
                ?: if (s.useFred) ctx.vix else null
            val curve = curveJob?.await()?.onFailure { notes += "Zinsstruktur: ${friendly(it)}" }?.getOrNull()
                ?: if (s.useFred && ctx.curve != null) ctx.curve!! to ctx.curveLabel else null
            ctx = MarketContext(benches, vix, curve?.first, curve?.second ?: "")
            recomputeNow()
            lastUpdate = System.currentTimeMillis()

            if (s.useSec) {
                loadFundamentals(s, notes)
                recomputeNow()
            }
            notices = notes
            refreshing = false
            runBacktest()
        }
    }

    private class Extras(
        val funds: Map<String, Fundamentals?>,
        val profiles: Map<String, Profile?>,
        val calendars: Map<String, EventCalendar?>,
    )

    /** Fundamentaldaten, Branche und Termine (jeweils zwischengespeichert). */
    private suspend fun loadFundamentals(s: Settings, notes: MutableList<String>) {
        val eligible = stocks.filter { (_, d) ->
            d.currency.isNotBlank() && !d.symbol.startsWith("^") && !d.symbol.endsWith("-USD")
        }
        if (eligible.isEmpty()) return
        val ex: Extras = withContext(Dispatchers.IO) {
            val tickers: Map<String, Long>? = if (s.secContact.isBlank()) null else try {
                cache.secTickers(s.secContact)
            } catch (e: Exception) {
                notes += "SEC: ${friendly(e)}"
                null
            }
            val sem = Semaphore(3)
            val fJobs = eligible.map { (key, d) ->
                async { sem.withPermit { key to runCatching { cache.fundamentals(d.symbol) { loadFundamentalsFor(d, tickers, s.secContact) } } } }
            }
            val pJobs = eligible.map { (key, d) ->
                async { sem.withPermit { key to runCatching { cache.profile(d.symbol) { Yahoo.profile(d.symbol) } } } }
            }
            // Termine brauchen ggf. Cookie/Crumb: nach dem ersten Fehlschlag nicht weiter anfragen
            val calFailed = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
            val cJobs = if (!s.calendarOn) emptyList() else eligible.map { (key, d) ->
                async {
                    sem.withPermit {
                        if (calFailed.get() != null) key to Result.failure<EventCalendar?>(calFailed.get()!!)
                        else key to runCatching { cache.calendar(d.symbol) { Yahoo.calendar(d.symbol) } }.onFailure { calFailed.compareAndSet(null, it) }
                    }
                }
            }
            val f = HashMap<String, Fundamentals?>()
            var failed = 0
            for ((k, r) in fJobs.awaitAll()) r.onSuccess { f[k] = it }.onFailure { failed++ }
            if (failed > 0) notes += "Fundamentaldaten für $failed Aktie(n) nicht abrufbar."
            val p = HashMap<String, Profile?>()
            for ((k, r) in pJobs.awaitAll()) r.onSuccess { p[k] = it }
            val c = HashMap<String, EventCalendar?>()
            for ((k, r) in cJobs.awaitAll()) r.onSuccess { c[k] = it }
            calFailed.get()?.let { notes += "Termine: Yahoo liefert keine Termine (${friendly(it)}). Angezeigt werden geschätzte Zeitfenster." }
            Extras(f, p, c)
        }
        funds.putAll(ex.funds)
        profiles.putAll(ex.profiles)
        calendars.putAll(ex.calendars)
    }

    /** Yahoo zuerst; für US-Aktien ggf. SEC als Ersatz (nur mit Kontakt-E-Mail). */
    private fun loadFundamentalsFor(d: StockData, tickers: Map<String, Long>?, contact: String): Fundamentals? {
        var err: Exception? = null
        val y = try { Yahoo.fundamentals(d.symbol, d.currency) } catch (e: Exception) { err = e; null }
        if (y != null && !y.gpa.isNaN() && !y.eps.isNaN()) return y
        val cik = tickers?.get(d.symbol.uppercase())
        if (cik != null && d.currency == "USD") {
            try { return Sec.fundamentals(cik, contact) } catch (e: Exception) { if (err == null) err = e }
        }
        if (y == null && err != null) throw err
        return y
    }

    private fun friendly(e: Throwable): String = when (e) {
        is UnknownHostException -> "Keine Internetverbindung"
        is SocketTimeoutException -> "Zeitüberschreitung"
        else -> e.message ?: "Unbekannter Fehler"
    }

    // ------------------------------------------------------------ Berechnen

    private suspend fun recomputeNow() {
        val s = settings
        val snap = HashMap(stocks)
        val f = HashMap(funds)
        val pr = HashMap(profiles)
        val cal = HashMap(calendars)
        val rad = radar.mapValues { it.value.result }
        val errs = HashMap(errors)
        val c = ctx
        val w = watch
        val (newEntries, mv) = withContext(Dispatchers.Default) {
            val es = w.map { item ->
                val d = snap[item.symbol]
                var buildError: Exception? = null
                val a = d?.let {
                    try {
                        Analysis.build(it, c, if (s.useSec) f[item.symbol] else null, s,
                            profile = if (s.useSec) pr[item.symbol] else null, calendar = if (s.calendarOn) cal[item.symbol] else null,
                        radar = rad[item.symbol])
                    } catch (e: Exception) {
                        android.util.Log.e("TSI", "Auswertung ${item.symbol} fehlgeschlagen", e)
                        buildError = e
                        null
                    }
                }
                when {
                    a != null -> Entry(item.symbol, a.name, a)
                    buildError != null -> Entry(item.symbol, d?.name ?: item.symbol, error = "Auswertung fehlgeschlagen: ${buildError?.javaClass?.simpleName}")
                    d != null -> Entry(item.symbol, d.name, error = "Zu wenig Kursdaten für die Auswertung")
                    errs[item.symbol] != null -> Entry(item.symbol, item.name.ifBlank { item.symbol }, error = errs[item.symbol])
                    else -> Entry(item.symbol, item.name.ifBlank { item.symbol })
                }
            }
            es to runCatching { MarketView.build(c, s, w.map { Benchmarks.forSymbol(it.symbol, s.benchmark) }) }
                .onFailure { android.util.Log.e("TSI", "Marktansicht fehlgeschlagen", it) }.getOrNull()
        }
        entries = newEntries
        market = mv
    }

    private fun scheduleRecompute() {
        recomputeJob?.cancel()
        recomputeJob = viewModelScope.launch(errorHandler) {
            delay(150)
            recomputeNow()
            runBacktest()
        }
    }

    private fun runBacktest() {
        backtestJob?.cancel()
        val s = settings
        val list = watch.mapNotNull { stocks[it.symbol] }
        val c = ctx
        backtestJob = viewModelScope.launch(errorHandler) {
            backtestBusy = true
            backtest = withContext(Dispatchers.Default) {
                runCatching { Backtest.run(list, c, s) }.onFailure { android.util.Log.e("TSI", "Backtest fehlgeschlagen", it) }.getOrNull()
            }
            backtestBusy = false
        }
    }

    // ------------------------------------------------------------ Einstellungen

    fun updateSettings(new: Settings) {
        val old = settings
        if (new == old) return
        settings = new
        settingsStore.save(new)
        if (!new.useFred && old.useFred) ctx = MarketContext(ctx.benches, null, null, "")
        if (new.secContact != old.secContact) cache.clearFundamentals()
        val refetch = new.historyYears != old.historyYears || new.benchmark != old.benchmark ||
            (new.useSec && !old.useSec) || (new.useFred && !old.useFred) || new.secContact != old.secContact ||
            (new.calendarOn && !old.calendarOn)
        if (refetch) refresh() else scheduleRecompute()
    }

    fun resetSettings() = updateSettings(Settings(secContact = settings.secContact))

    // ------------------------------------------------------------ Watchlist

    fun contains(symbol: String) = watch.any { it.symbol.equals(symbol, true) }

    fun add(symbol: String, name: String) {
        val sym = symbol.trim().uppercase()
        if (sym.isEmpty() || contains(sym)) return
        watch = watch + WatchItem(sym, name)
        watchStore.save(watch)
        entries = entries + Entry(sym, name.ifBlank { sym })
        refresh()
    }

    fun remove(symbol: String) {
        watch = watch.filterNot { it.symbol == symbol }
        watchStore.save(watch)
        stocks.remove(symbol); errors.remove(symbol); funds.remove(symbol); profiles.remove(symbol); calendars.remove(symbol)
        entries = entries.filterNot { it.symbol == symbol }
        scheduleRecompute()
    }

    // ------------------------------------------------------------ Nachrichten

    /** Lädt Schlagzeilen bei Bedarf (beim Öffnen des Reiters), 15 Minuten im Speicher. */
    fun loadNews(symbol: String, name: String, force: Boolean = false) {
        if (!settings.newsOn) return
        val cur = news[symbol]
        if (!force && cur != null && (cur.loading || System.currentTimeMillis() - cur.fetchedAt < 15 * 60_000L)) return
        news = news + (symbol to (cur ?: NewsState()).copy(loading = true, error = null))
        viewModelScope.launch(errorHandler) {
            val r = withContext(Dispatchers.IO) { runCatching { News.forStock(symbol, name) } }
            news = news + (symbol to r.fold(
                { NewsState(items = it, fetchedAt = System.currentTimeMillis()) },
                { NewsState(items = cur?.items ?: emptyList(), error = friendly(it)) },
            ))
        }
    }

    // ------------------------------------------------------------ KI-News-Radar

    fun saveApiKey(key: String) {
        val k = key.trim()
        if (k.isEmpty()) return
        secrets.save(k)
        apiKeyHint = k.takeLast(4)
    }

    /** Nur nach erfolgreicher Entsperr-Abfrage aufrufen (QR-Anzeige für ein weiteres Gerät). */
    fun revealApiKey(): String? = secrets.load()

    fun clearApiKey() {
        secrets.clear()
        apiKeyHint = null
    }

    /** KI-Einschätzung einer Aktie (nur auf ausdrücklichen Wunsch, kostet Tokens). */
    fun analyzeNews(symbol: String, name: String) {
        val key = secrets.load()
        if (key.isNullOrBlank()) {
            radar = radar + (symbol to RadarState(error = "Kein API-Schlüssel hinterlegt (Stellschrauben → KI-Einschätzung)."))
            return
        }
        if (radar[symbol]?.loading == true) return
        viewModelScope.launch(errorHandler) {
            if (runOne(symbol, name, key, settings.model())) scheduleRecompute()
        }
    }

    /** Aktien, deren Einschätzung fehlt, älter als 6 Stunden ist oder noch keine Empfehlung enthält. */
    fun batchCandidates(): List<Entry> {
        val now = System.currentTimeMillis() / 1000
        return entries.filter { e ->
            e.analysis != null && radar[e.symbol]?.result?.let { it.rec != null && it.isFresh(now, 6 * 3600L) } != true
        }
    }

    /** Grobe Kostenschätzung je Aktie in US-$ (aus bisherigen Auswertungen, sonst Erfahrungswert). */
    fun costPerStockUsd(): Double {
        val m = settings.model()
        val seen = radar.values.mapNotNull { it.result }.filter { it.model == m && it.rec != null && !it.costUsd.isNaN() }.map { it.costUsd }
        return if (seen.isNotEmpty()) seen.average() else if (m == NewsRadar.MODEL_HAIKU) 0.002 else 0.04
    }

    fun analyzeAll() {
        val key = secrets.load() ?: return
        if (batch != null) return
        val list = batchCandidates()
        if (list.isEmpty()) return
        val model = settings.model()
        batch = 0 to list.size
        viewModelScope.launch(errorHandler) {
            val sem = Semaphore(2)
            list.map { e ->
                async {
                    sem.withPermit { runOne(e.symbol, e.name, key, model) }
                    batch = batch?.let { (d, t) -> (d + 1) to t }
                }
            }.awaitAll()
            batch = null
            scheduleRecompute()
        }
    }

    /** Eine Auswertung inklusive Kennzahlen-Kontext; true bei Erfolg. */
    private suspend fun runOne(symbol: String, name: String, key: String, model: String): Boolean {
        val prev = radar[symbol]?.result
        radar = radar + (symbol to RadarState(loading = true, result = prev))
        val analysis = entries.find { it.symbol == symbol }?.analysis
        val bt = backtest
        val cachedNews = news[symbol]?.items
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val context = analysis?.let { RadarContext.text(it, bt) } ?: ""
                val items = cachedNews?.takeIf { it.isNotEmpty() } ?: runCatching { News.forStock(symbol, name) }.getOrDefault(emptyList())
                NewsRadar.analyze(key, model, name, symbol, items, context)
            }
        }
        return r.fold(
            { res ->
                cache.radarPut(symbol, res)
                radar = radar + (symbol to RadarState(result = res))
                true
            },
            { e ->
                radar = radar + (symbol to RadarState(result = prev, error = e.message ?: friendly(e)))
                false
            },
        )
    }

    private fun Settings.model() = radarModel

    // ------------------------------------------------------------ ISIN/WKN

    /** Lädt ISIN und WKN bei Bedarf (zwischengespeichert, 180 Tage). */
    fun loadIds(symbol: String, name: String) {
        val cur = ids[symbol]
        if (cur != null && (cur.loading || cur.done)) return
        ids = ids + (symbol to IdsState(loading = true))
        viewModelScope.launch(errorHandler) {
            val r = withContext(Dispatchers.IO) { runCatching { cache.ids(symbol) { Ids.lookup(symbol, name) } } }
            ids = ids + (symbol to r.fold({ IdsState(ids = it, done = true) }, { IdsState(error = friendly(it)) }))
        }
    }

    // ------------------------------------------------------------ Top Potential

    /** Beim Öffnen des Reiters: Zwischenspeicher nutzen (Kurse 12 h, Berichte 3 h), sonst laden. */
    fun openPotential() {
        scan(potRegion, force = false)
        loadReports(potRegion, force = false)
    }

    fun selectPotRegion(r: Region) {
        if (r == potRegion) return
        potRegion = r
        potSegment = null
        openPotential()
    }

    fun selectPotHorizon(h: Horizon) {
        potHorizon = h
        if (h == Horizon.LONG) enrich(potRegion)
    }

    fun selectPotSegment(seg: String?) { potSegment = seg }
    fun selectPotSort(sort: PotSort) { potSort = sort }

    fun refreshPotential() {
        scan(potRegion, force = true)
        loadReports(potRegion, force = true)
    }

    private fun scan(r: Region, force: Boolean) {
        if (scanJobs[r]?.isActive == true) return
        val now = System.currentTimeMillis() / 1000
        if (!force) {
            val have = scans[r] ?: cache.scanGet(r)?.also { scans = scans + (r to it) }
            if (have != null && now - have.createdAt < 12 * 3600) {
                if (potHorizon == Horizon.LONG) enrich(r)
                return
            }
        }
        val s = settings
        scanJobs[r] = viewModelScope.launch(errorHandler) {
            scanErrors = scanErrors - r
            val syms = Universe.of(r).map { it.symbol } + Universe.benches(r)
            val chunks = syms.chunked(Spark.MAX_SYMBOLS)
            scanProgress = scanProgress + (r to (0 to chunks.size))
            val sem = Semaphore(3)
            var done = 0
            var failed = 0
            var lastErr: Throwable? = null
            val data = HashMap<String, Series>()
            chunks.map { ch ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val res = runCatching { Spark.fetch(ch, "2y") }
                        withContext(Dispatchers.Main) {
                            res.onSuccess { data.putAll(it) }.onFailure { failed++; lastErr = it }
                            done++
                            scanProgress = scanProgress + (r to (done to chunks.size))
                        }
                    }
                }
            }.awaitAll()
            scanProgress = scanProgress - r
            if (data.size < 20) {
                scanErrors = scanErrors + (r to "Kurse nicht abrufbar: " + (lastErr?.let { friendly(it) } ?: "keine Daten"))
                return@launch
            }
            val result = withContext(Dispatchers.Default) { Discovery.evaluate(r, data, s) }
            enrichedAt.remove(r)
            scans = scans + (r to result)
            withContext(Dispatchers.IO) { cache.scanPut(result) }
            if (failed > 0) potNote = "$failed von ${chunks.size} Kursabfragen fehlgeschlagen; die Liste ist unvollständig."
            else potNote = null
            if (potHorizon == Horizon.LONG) enrich(r)
        }
    }

    /** Fundamentaldaten für die Vorauswahl des langfristigen Profils (30 Werte, zwischengespeichert). */
    private fun enrich(r: Region) {
        val scan = scans[r] ?: return
        if (!settings.useSec || enriching != null || enrichedAt[r] == scan.createdAt) return
        val s = settings
        val vix = market?.vixNow ?: Double.NaN
        val pre = Discovery.prescreen(scan, s, vix, 30)
        enrichedAt[r] = scan.createdAt
        if (pre.isEmpty()) return
        enriching = r
        viewModelScope.launch(errorHandler) {
            val got: Map<String, Result<Fundamentals?>> = withContext(Dispatchers.IO) {
                val sem = Semaphore(3)
                pre.map { c ->
                    async { sem.withPermit { c.symbol to runCatching { cache.fundamentals(c.symbol) { Yahoo.fundamentals(c.symbol, r.currency) } } } }
                }.awaitAll().toMap()
            }
            val cur = scans[r]
            if (cur != null && cur.createdAt == scan.createdAt) {
                val upd = cur.withCandidates(cur.candidates.map { c ->
                    val res = got[c.symbol]
                    if (res != null && res.isSuccess) c.withFundamentals(res.getOrNull(), s) else c
                })
                scans = scans + (r to upd)
                withContext(Dispatchers.IO) { cache.scanPut(upd) }
                val miss = got.values.count { it.isFailure }
                if (miss > 0) potNote = "Fundamentaldaten für $miss von ${got.size} Werten nicht abrufbar."
            }
            enriching = null
            // Während des Ladens auf eine andere Region gewechselt: dort jetzt nachholen
            if (potHorizon == Horizon.LONG && potRegion != r) enrich(potRegion)
        }
    }

    private fun loadReports(r: Region, force: Boolean) {
        if (reportJobs[r]?.isActive == true) return
        val now = System.currentTimeMillis() / 1000
        val entries = Universe.of(r)
        if (!force) {
            reportStates[r]?.let { if (it.error == null && now - it.fetchedAt < 3 * 3600) return }
            cache.reportsGet(r)?.let { (at, items) ->
                if (now - at < 3 * 3600) {
                    val m = Reports.assign(items, entries, now)
                    reportStates = reportStates + (r to ReportsState(mentions = m, headlines = items.size, fetchedAt = at))
                    return
                }
            }
        }
        val prev = reportStates[r]
        reportStates = reportStates + (r to (prev ?: ReportsState()).copy(loading = true, error = null))
        reportJobs[r] = viewModelScope.launch(errorHandler) {
            val res = withContext(Dispatchers.IO) { runCatching { Reports.fetch(r) } }
            res.onSuccess { items ->
                val at = System.currentTimeMillis() / 1000
                val m = withContext(Dispatchers.Default) { Reports.assign(items, entries, at) }
                withContext(Dispatchers.IO) { cache.reportsPut(r, at, items) }
                reportStates = reportStates + (r to ReportsState(mentions = m, headlines = items.size, fetchedAt = at))
            }.onFailure { e ->
                reportStates = reportStates + (r to (prev ?: ReportsState()).copy(loading = false, error = friendly(e)))
            }
        }
    }

    /** Rangliste für die aktuelle Auswahl (Region, Horizont, Segment, Sortierung). */
    fun potentialView(): PotView? {
        val scan = scans[potRegion] ?: return null
        val s = settings
        val vix = market?.vixNow ?: Double.NaN
        val ments = reportStates[potRegion]?.mentions ?: emptyMap()
        val h = potHorizon
        // entries ist Compose-Zustand: nach „Zur Watchlist hinzufügen“ wird die Liste sofort neu aufgebaut
        val inWatch = entries.map { it.symbol }.toHashSet()
        val all = scan.candidates.mapNotNull { c ->
            val e = c.entry ?: return@mapNotNull null
            if (potSegment != null && e.index != potSegment) return@mapNotNull null
            PotRow(c, e, Discovery.score(c, h, s, Discovery.stressFor(scan, e, s, vix)), ments[c.symbol], c.symbol in inWatch)
        }
        val (pinned, rest) = all.partition { it.c.pinned }
        val byScore = compareByDescending<PotRow> { if (it.r.score.isNaN()) Double.NEGATIVE_INFINITY else it.r.score }
        val rows = when (potSort) {
            PotSort.REPORTS -> rest.filter { (it.m?.count ?: 0) > 0 }
                .sortedWith(compareByDescending<PotRow> { it.m?.count ?: 0 }.thenByDescending { it.m?.analyst ?: 0 }.then(byScore))
            PotSort.SCORE -> if (h == Horizon.LONG) {
                rest.sortedWith(compareByDescending<PotRow> { it.c.fundamentals && it.c.hasFundamentals }.then(byScore))
            } else rest.sortedWith(byScore)
        }
        val wf = if (h == Horizon.LONG && potSort == PotSort.SCORE) rows.count { it.c.fundamentals && it.c.hasFundamentals } else 0
        return PotView(rows, pinned.sortedWith(byScore), wf)
    }

    // ------------------------------------------------------------ Suche

    fun onQuery(q: String) {
        query = q
        searchJob?.cancel()
        searchError = null
        if (q.isBlank()) { hits = emptyList(); searching = false; return }
        searchJob = viewModelScope.launch(errorHandler) {
            delay(350)
            searching = true
            try {
                hits = withContext(Dispatchers.IO) { Yahoo.search(q.trim()) }
            } catch (e: Exception) {
                hits = emptyList()
                searchError = friendly(e)
            } finally {
                searching = false
            }
        }
    }

    fun clearSearch() {
        searchJob?.cancel(); query = ""; hits = emptyList(); searching = false; searchError = null
    }
}
