package de.tsi.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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

data class Entry(
    val symbol: String,
    val name: String,
    val analysis: Analysis? = null,
    val error: String? = null,
) {
    val loading get() = analysis == null && error == null
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val store = WatchlistStore(app)
    private var watch = store.load()

    var entries by mutableStateOf(watch.map { Entry(it.symbol, it.name) })
        private set
    var refreshing by mutableStateOf(false)
        private set
    var lastUpdate by mutableStateOf<Long?>(null)
        private set

    var query by mutableStateOf("")
        private set
    var hits by mutableStateOf<List<SearchHit>>(emptyList())
        private set
    var searching by mutableStateOf(false)
        private set
    var searchError by mutableStateOf<String?>(null)
        private set
    private var searchJob: Job? = null

    init { refresh() }

    fun refresh() {
        if (refreshing) return
        viewModelScope.launch {
            refreshing = true
            val sem = Semaphore(6)
            val result = watch.map { w -> async { sem.withPermit { load(w) } } }.awaitAll()
            // Einträge, die während des Ladens entfernt wurden, nicht wieder einfügen
            val keep = watch.map { it.symbol }.toSet()
            entries = result.filter { it.symbol in keep }
            lastUpdate = System.currentTimeMillis()
            refreshing = false
        }
    }

    private suspend fun load(w: WatchItem): Entry = withContext(Dispatchers.IO) {
        try {
            val d = YahooApi.chart(w.symbol)
            val name = w.name.ifBlank { d.longName }
            val a = Analysis.from(d, name)
            if (a == null) Entry(w.symbol, name, error = "Zu wenig Kursdaten für den TSI")
            else Entry(w.symbol, name, a)
        } catch (e: Exception) {
            Entry(w.symbol, w.name.ifBlank { w.symbol }, error = friendly(e))
        }
    }

    private fun friendly(e: Exception): String = when (e) {
        is UnknownHostException -> "Keine Internetverbindung"
        is SocketTimeoutException -> "Zeitüberschreitung"
        else -> e.message ?: "Unbekannter Fehler"
    }

    fun contains(symbol: String) = watch.any { it.symbol.equals(symbol, true) }

    fun add(symbol: String, name: String) {
        val sym = symbol.trim().uppercase()
        if (sym.isEmpty() || contains(sym)) return
        val item = WatchItem(sym, name)
        watch = watch + item
        store.save(watch)
        entries = entries + Entry(sym, name.ifBlank { sym })
        viewModelScope.launch {
            val e = load(item)
            entries = entries.map { if (it.symbol == sym) e else it }
        }
    }

    fun remove(symbol: String) {
        watch = watch.filterNot { it.symbol == symbol }
        store.save(watch)
        entries = entries.filterNot { it.symbol == symbol }
    }

    fun onQuery(q: String) {
        query = q
        searchJob?.cancel()
        searchError = null
        if (q.isBlank()) { hits = emptyList(); searching = false; return }
        searchJob = viewModelScope.launch {
            delay(350)
            searching = true
            try {
                hits = withContext(Dispatchers.IO) { YahooApi.search(q.trim()) }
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
