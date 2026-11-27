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
import de.tsi.app.core.Fundamentals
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

    // Rohdaten (nur auf dem Main-Thread verändert)
    private val stocks = HashMap<String, StockData>()
    private val errors = HashMap<String, String>()
    private val funds = HashMap<String, Fundamentals?>()
    private var ctx = MarketContext.EMPTY

    private var refreshJob: Job? = null
    private var recomputeJob: Job? = null
    private var backtestJob: Job? = null
    private var searchJob: Job? = null

    init { refresh() }

    // ------------------------------------------------------------ Laden

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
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

    private suspend fun loadFundamentals(s: Settings, notes: MutableList<String>) {
        val eligible = stocks.filter { (_, d) ->
            d.currency.isNotBlank() && !d.symbol.startsWith("^") && !d.symbol.endsWith("-USD")
        }
        if (eligible.isEmpty()) return
        val result: Map<String, Fundamentals?> = withContext(Dispatchers.IO) {
            val tickers: Map<String, Long>? = if (s.secContact.isBlank()) null else try {
                cache.secTickers(s.secContact)
            } catch (e: Exception) {
                notes += "SEC: ${friendly(e)}"
                null
            }
            val sem = Semaphore(3)
            val jobs = eligible.map { (key, d) ->
                async { sem.withPermit { key to runCatching { cache.fundamentals(d.symbol) { loadFundamentalsFor(d, tickers, s.secContact) } } } }
            }
            val out = HashMap<String, Fundamentals?>()
            var failed = 0
            for ((k, r) in jobs.awaitAll()) {
                r.onSuccess { out[k] = it }.onFailure { failed++ }
            }
            if (failed > 0) notes += "Fundamentaldaten für $failed Aktie(n) nicht abrufbar."
            out
        }
        funds.putAll(result)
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
        val errs = HashMap(errors)
        val c = ctx
        val w = watch
        val (newEntries, mv) = withContext(Dispatchers.Default) {
            val es = w.map { item ->
                val d = snap[item.symbol]
                val a = d?.let { Analysis.build(it, c, if (s.useSec) f[item.symbol] else null, s) }
                when {
                    a != null -> Entry(item.symbol, a.name, a)
                    d != null -> Entry(item.symbol, d.name, error = "Zu wenig Kursdaten für die Auswertung")
                    errs[item.symbol] != null -> Entry(item.symbol, item.name.ifBlank { item.symbol }, error = errs[item.symbol])
                    else -> Entry(item.symbol, item.name.ifBlank { item.symbol })
                }
            }
            es to MarketView.build(c, s, w.map { Benchmarks.forSymbol(it.symbol, s.benchmark) })
        }
        entries = newEntries
        market = mv
    }

    private fun scheduleRecompute() {
        recomputeJob?.cancel()
        recomputeJob = viewModelScope.launch {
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
        backtestJob = viewModelScope.launch {
            backtestBusy = true
            backtest = withContext(Dispatchers.Default) { Backtest.run(list, c, s) }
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
            (new.useSec && !old.useSec) || (new.useFred && !old.useFred) || new.secContact != old.secContact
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
        stocks.remove(symbol); errors.remove(symbol); funds.remove(symbol)
        entries = entries.filterNot { it.symbol == symbol }
        scheduleRecompute()
    }

    // ------------------------------------------------------------ Suche

    fun onQuery(q: String) {
        query = q
        searchJob?.cancel()
        searchError = null
        if (q.isBlank()) { hits = emptyList(); searching = false; return }
        searchJob = viewModelScope.launch {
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
