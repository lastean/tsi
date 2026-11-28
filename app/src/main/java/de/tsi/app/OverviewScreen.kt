package de.tsi.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.tsi.app.core.Rec

private val sorts = listOf("Score", "TSI", "Heute", "A–Z")

private fun sortEntries(list: List<Entry>, mode: Int): List<Entry> {
    val withData = list.filter { it.analysis != null }
    val rest = list.filter { it.analysis == null }.sortedBy { if (it.loading) 0 else 1 }
    val sorted = when (mode) {
        0 -> withData.sortedByDescending { it.analysis!!.score.takeUnless { s -> s.isNaN() } ?: -999.0 }
        1 -> withData.sortedByDescending { it.analysis!!.tsiNow }
        2 -> withData.sortedByDescending { it.analysis!!.changePct }
        else -> withData.sortedBy { it.name.lowercase() }
    }
    return sorted + rest
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewScreen(vm: MainViewModel, onOpen: (String) -> Unit, modifier: Modifier) {
    var sort by rememberSaveable { mutableIntStateOf(0) }
    var confirmDelete by remember { mutableStateOf<Entry?>(null) }
    val list = sortEntries(vm.entries, sort)
    PullToRefreshBox(isRefreshing = vm.refreshing, onRefresh = vm::refresh, modifier = modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item { SummaryCard(vm.entries) }
            item { AiCard(vm) }
            item { UpcomingCard(vm.entries, onOpen) }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Sortieren:", style = MaterialTheme.typography.labelMedium, color = C.muted)
                    sorts.forEachIndexed { i, s -> FilterChip(selected = sort == i, onClick = { sort = i }, label = { Text(s) }) }
                }
            }
            if (list.isEmpty()) item {
                Text("Noch keine Aktien. Tippe auf „Aktie hinzufügen“.", color = C.muted, modifier = Modifier.padding(24.dp))
            }
            items(list, key = { it.symbol }) { e ->
                StockCard(e, onClick = { if (e.analysis != null) onOpen(e.symbol) }, onLongClick = { confirmDelete = e })
            }
            if (vm.notices.isNotEmpty()) item {
                SectionCard(container = C.warn.copy(alpha = 0.10f)) {
                    vm.notices.forEach { Text("⚠ $it", style = MaterialTheme.typography.bodySmall, color = C.warn) }
                }
            }
            item {
                Text(
                    "Antippen für Details · gedrückt halten zum Entfernen\nDaten: Yahoo Finance, CBOE, US-Finanzministerium u. a. (teils verzögert) · keine Anlageberatung",
                    style = MaterialTheme.typography.labelSmall, color = C.muted, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        }
    }
    confirmDelete?.let { e ->
        DeleteDialog(e.name, onConfirm = { vm.remove(e.symbol); confirmDelete = null }, onDismiss = { confirmDelete = null })
    }
}

@Composable
private fun SummaryCard(entries: List<Entry>) {
    val list = entries.mapNotNull { it.analysis }.filter { !it.score.isNaN() }
    if (list.isEmpty()) return
    val counts = Rec.entries.associateWith { r -> list.count { it.rec == r } }
    val stressed = list.count { it.result.stress }
    val avg = list.map { it.score }.average()
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Watchlist-Stimmung", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Ø Score ${Fmt.score(avg)} über ${list.size} Werte", style = MaterialTheme.typography.labelMedium, color = C.muted)
            }
            ScoreDial(avg, 44.dp)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))) {
            Rec.entries.reversed().forEach { r ->
                val c = counts[r] ?: 0
                if (c > 0) Box(Modifier.weight(c.toFloat()).fillMaxHeight().background(recColor(r)))
            }
        }
        Spacer(Modifier.height(10.dp))
        Rec.entries.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                row.forEach { r ->
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(recColor(r)))
                        Spacer(Modifier.width(5.dp))
                        Text("${counts[r]} ${r.label}", style = MaterialTheme.typography.labelSmall, color = C.text,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (stressed > 0) {
            Spacer(Modifier.height(10.dp))
            Pill("Marktfilter aktiv bei $stressed Wert(en): Trendsignale gedämpft", C.warn)
        }
    }
}

/** Stand der KI-Einschätzungen und „Alle bewerten“ (mit Kostenschätzung und Rückfrage). */
@Composable
private fun AiCard(vm: MainViewModel) {
    val now = System.currentTimeMillis() / 1000
    val withData = vm.entries.filter { it.analysis != null }
    if (withData.isEmpty()) return
    val fresh = withData.count { e -> vm.radar[e.symbol]?.result?.let { it.rec != null && it.isFresh(now) } == true }
    var confirm by remember { mutableStateOf(false) }
    SectionCard("KI-Einschätzung", "$fresh von ${withData.size} Aktien in den letzten 24 Stunden eingeschätzt") {
        val b = vm.batch
        when {
            vm.apiKeyHint == null -> Text("Für KI-Einschätzungen einen Anthropic-API-Schlüssel unter Stellschrauben eintragen.",
                style = MaterialTheme.typography.bodySmall, color = C.muted)
            b != null -> {
                LinearProgressIndicator(progress = { if (b.second == 0) 0f else b.first.toFloat() / b.second }, modifier = Modifier.fillMaxWidth())
                Text("Claude schätzt ${b.first} von ${b.second} Aktien ein …", style = MaterialTheme.typography.bodySmall, color = C.muted,
                    modifier = Modifier.padding(top = 6.dp))
            }
            else -> {
                val n = vm.batchCandidates().size
                if (n == 0) Text("Alle Aktien sind aktuell eingeschätzt (jünger als 6 Stunden).", style = MaterialTheme.typography.bodySmall, color = C.muted)
                else Button(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("$n Aktien einschätzen (≈ ${Fmt.num(n * vm.costPerStockUsd(), 2)} $)")
                }
            }
        }
    }
    if (confirm) {
        val n = vm.batchCandidates().size
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("$n Aktien mit KI einschätzen?") },
            text = {
                Text("Es werden Kennzahlen, Termine, Schlagzeilen und Firmennamen an Anthropic gesendet. " +
                    "Geschätzte Kosten: ≈ ${Fmt.num(n * vm.costPerStockUsd(), 2)} $ über dein Anthropic-Konto. " +
                    "Aktien mit einer Einschätzung, die jünger als 6 Stunden ist, werden übersprungen.")
            },
            confirmButton = { TextButton(onClick = { confirm = false; vm.analyzeAll() }) { Text("Einschätzen") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Abbrechen") } },
            containerColor = C.cardHi,
        )
    }
}

/** Anstehende Quartalszahlen und Ex-Dividenden-Tage der nächsten 45 Tage (nur von Yahoo gelieferte Termine). */
@Composable
private fun UpcomingCard(entries: List<Entry>, onOpen: (String) -> Unit) {
    val now = System.currentTimeMillis() / 1000
    val horizon = now + 45 * 86_400L
    data class Ev(val time: Long, val symbol: String, val name: String, val what: String)
    val events = entries.mapNotNull { e -> e.analysis?.let { e to it } }.flatMap { (e, a) ->
        val c = a.calendar ?: return@flatMap emptyList<Ev>()
        listOfNotNull(
            c.nextEarnings(now)?.takeIf { it <= horizon }?.let { Ev(it, e.symbol, a.name, if (c.earningsEstimate) "Quartalszahlen (geschätzt)" else "Quartalszahlen") },
            c.exDividend?.takeIf { it in (now - 86_400)..horizon }?.let { Ev(it, e.symbol, a.name, "Ex-Dividende") },
        )
    }.sortedBy { it.time }
    if (events.isEmpty()) return
    SectionCard("Anstehende Termine", "nächste 45 Tage · Quelle: Yahoo Finance") {
        events.take(8).forEach { ev ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onOpen(ev.symbol) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.width(78.dp)) {
                    Text(Fmt.date(ev.time), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = C.accent)
                    Text(Fmt.inDays(ev.time), style = MaterialTheme.typography.labelSmall, color = C.muted)
                }
                Column(Modifier.weight(1f)) {
                    Text(ev.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(ev.what, style = MaterialTheme.typography.labelSmall, color = C.muted)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StockCard(e: Entry, onClick: () -> Unit, onLongClick: () -> Unit) {
    val a = e.analysis
    val accent = recColor(a?.rec)
    Card(
        colors = CardDefaults.cardColors(containerColor = C.card),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(5.dp).fillMaxHeight().background(accent))
            Column(Modifier.padding(14.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(e.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(e.symbol, a?.exchange?.takeIf { it.isNotBlank() }).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall, color = C.muted)
                    }
                    if (a != null) {
                        Spacer(Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            ScoreDial(a.score, 50.dp)
                            Text(Fmt.score(a.score), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = accent)
                        }
                    }
                }
                when {
                    a != null -> {
                        Spacer(Modifier.height(6.dp))
                        AiLine(a)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(Fmt.price(a.price, a.currency), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                Text(Fmt.pct(a.changePct) + " heute", style = MaterialTheme.typography.labelMedium,
                                    color = if (a.changePct >= 0) C.up else C.down)
                            }
                            val n = a.closes.size
                            val last6m = a.closes.copyOfRange(maxOf(0, n - 126), n)
                            Sparkline(last6m, if (last6m.last() >= last6m.first()) C.up else C.down,
                                Modifier.width(110.dp).height(38.dp), baseline = last6m.first())
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RecPill(a.rec)
                            val next = a.calendar?.nextEarnings(System.currentTimeMillis() / 1000)
                            val days = next?.let { Fmt.daysUntil(it) }
                            val radar = a.radar?.takeIf { it.isFresh(System.currentTimeMillis() / 1000) }
                            if (days != null && days in 0L..14L) {
                                Pill(if (days == 0L) "Zahlen heute" else "Zahlen in $days T.", C.accent, dot = false)
                            } else if (radar != null && radar.risk == "hoch") {
                                Pill("News-Risiko hoch", C.down)
                            } else {
                                Text("TSI ${Fmt.signed(a.tsiNow)} · ${a.tsiState.label}", style = MaterialTheme.typography.labelSmall,
                                    color = tsiColor(a.tsiState), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    e.loading -> Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Lade Kursdaten …", color = C.muted, style = MaterialTheme.typography.bodySmall)
                    }
                    else -> Text("⚠ ${e.error}", color = C.down, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
    }
}

/** Kurzfassung der letzten KI-Einschätzung in der Aktienkarte. */
@Composable
private fun AiLine(a: de.tsi.app.core.Analysis) {
    val r = a.radar ?: return
    val rec = r.rec ?: return
    val now = System.currentTimeMillis() / 1000
    Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("KI: " + RadarUi.newLabel(rec.newPosition), RadarUi.actionColor(rec.newPosition))
        Text(
            "Im Depot: ${RadarUi.heldLabel(rec.existingPosition)} · ${Fmt.since(r.createdAt)}" + if (!r.isFresh(now)) " (veraltet)" else "",
            style = MaterialTheme.typography.labelSmall, color = if (r.isFresh(now)) C.muted else C.warn,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
