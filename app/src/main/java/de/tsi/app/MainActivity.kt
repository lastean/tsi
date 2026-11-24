package de.tsi.app

import android.graphics.Color as AColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
        )
        setContent { TsiTheme { App() } }
    }
}

@Composable
fun App(vm: MainViewModel = viewModel()) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val entry = vm.entries.find { it.symbol == selected }
    if (entry?.analysis != null) {
        BackHandler { selected = null }
        DetailScreen(entry.analysis, onBack = { selected = null }, onDelete = {
            vm.remove(entry.symbol); selected = null
        })
    } else {
        ListScreen(vm, onOpen = { selected = it })
    }
}

// ---------------------------------------------------------------- Liste

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(vm: MainViewModel, onOpen: (String) -> Unit) {
    var showAdd by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Entry?>(null) }
    val sorted = vm.entries.sortedWith(
        compareBy<Entry> { if (it.analysis != null) 0 else if (it.loading) 1 else 2 }
            .thenByDescending { it.analysis?.tsiNow ?: 0.0 }
    )
    Scaffold(
        containerColor = C.bg,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("TSI Trends", fontWeight = FontWeight.Bold)
                        Text(
                            vm.lastUpdate?.let { "Stand ${Fmt.time(it)} · sortiert nach Trendstärke" } ?: "Lade Kurse …",
                            style = MaterialTheme.typography.labelSmall, color = C.muted,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Aktualisieren") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = C.bg),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Aktie hinzufügen") },
                containerColor = C.accent, contentColor = Color(0xFF04121F),
            )
        },
    ) { pad ->
        PullToRefreshBox(
            isRefreshing = vm.refreshing, onRefresh = vm::refresh,
            modifier = Modifier.padding(pad).fillMaxSize(),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item { Overview(vm.entries.mapNotNull { it.analysis }) }
                if (sorted.isEmpty()) item {
                    Text("Noch keine Aktien. Tippe auf „Aktie hinzufügen“.", color = C.muted, modifier = Modifier.padding(24.dp))
                }
                items(sorted, key = { it.symbol }) { e ->
                    StockCard(e, onClick = { if (e.analysis != null) onOpen(e.symbol) }, onLongClick = { confirmDelete = e })
                }
                item {
                    Text(
                        "Gedrückt halten zum Entfernen · Daten: Yahoo Finance (ggf. verzögert) · keine Anlageberatung",
                        style = MaterialTheme.typography.labelSmall, color = C.muted,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        }
    }
    if (showAdd) AddDialog(vm) { showAdd = false; vm.clearSearch() }
    confirmDelete?.let { e ->
        DeleteDialog(e.name, onConfirm = { vm.remove(e.symbol); confirmDelete = null }, onDismiss = { confirmDelete = null })
    }
}

@Composable
fun Overview(list: List<Analysis>) {
    if (list.isEmpty()) return
    val counts = Trend.entries.associateWith { t -> list.count { it.trend == t } }
    Card(colors = CardDefaults.cardColors(containerColor = C.card), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("Trendübersicht", style = MaterialTheme.typography.titleSmall, color = C.muted)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))) {
                Trend.entries.forEach { t ->
                    val c = counts[t] ?: 0
                    if (c > 0) Box(Modifier.weight(c.toFloat()).fillMaxHeight().background(t.color))
                }
            }
            Spacer(Modifier.height(12.dp))
            Trend.entries.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    row.forEach { t ->
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(t.color))
                            Spacer(Modifier.width(6.dp))
                            Text("${counts[t]} × ${t.label}", style = MaterialTheme.typography.labelMedium, color = C.text,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun StockCard(e: Entry, onClick: () -> Unit, onLongClick: () -> Unit) {
    val a = e.analysis
    val accent = a?.trend?.color ?: C.grid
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
                        Text(
                            listOfNotNull(e.symbol, a?.exchange?.takeIf { it.isNotBlank() }).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall, color = C.muted,
                        )
                    }
                    if (a != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(Fmt.signed(a.tsiNow), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = a.trend.color)
                            Text("TSI", style = MaterialTheme.typography.labelSmall, color = C.muted)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                when {
                    a != null -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(Fmt.price(a.price, a.currency), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                Text(Fmt.pct(a.changePct) + " heute", style = MaterialTheme.typography.labelMedium,
                                    color = if (a.changePct >= 0) C.up else C.down)
                            }
                            Sparkline(a.tsi.tail(90), a.trend.color, Modifier.width(110.dp).height(40.dp))
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TrendChip(a.trend)
                            a.lastCross?.let { cr ->
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    (if (cr.up) "▲ Signal nach oben " else "▼ Signal nach unten ") + Fmt.ago(cr.daysAgo),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (cr.up) C.up else C.down, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    e.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Lade Kursdaten …", color = C.muted, style = MaterialTheme.typography.bodySmall)
                    }
                    else -> Text("⚠ ${e.error}", color = C.down, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private fun DoubleArray.tail(n: Int): DoubleArray = if (size <= n) this else copyOfRange(size - n, size)

@Composable
fun TrendChip(t: Trend) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(t.color.copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(t.color))
        Spacer(Modifier.width(6.dp))
        Text(t.label, style = MaterialTheme.typography.labelMedium, color = t.color, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun DeleteDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Entfernen?") },
        text = { Text("„$name“ aus der Liste entfernen?") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Entfernen", color = C.down) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
        containerColor = C.cardHi,
    )
}

// ---------------------------------------------------------------- Suche

@Composable
fun AddDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            color = C.cardHi, shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = 620.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Aktie suchen", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Schließen") }
                }
                OutlinedTextField(
                    value = vm.query, onValueChange = vm::onQuery,
                    placeholder = { Text("Name, WKN-Name oder Kürzel, z. B. BASF") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                if (vm.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
                vm.searchError?.let { Text("⚠ $it", color = C.down, modifier = Modifier.padding(8.dp)) }
                LazyColumn(Modifier.fillMaxWidth()) {
                    items(vm.hits, key = { it.symbol }) { h ->
                        val have = vm.contains(h.symbol)
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !have) { vm.add(h.symbol, h.name); onDismiss() }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(h.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(listOf(h.symbol, h.exchange, h.type).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall, color = C.muted)
                            }
                            Icon(if (have) Icons.Filled.Check else Icons.Filled.Add, null, tint = if (have) C.up else C.accent)
                        }
                    }
                    val q = vm.query.trim()
                    if (q.isNotEmpty() && !vm.searching && vm.hits.none { it.symbol.equals(q, true) } && !q.contains(' ')) {
                        item {
                            TextButton(onClick = { vm.add(q, ""); onDismiss() }) {
                                Text("Kürzel „${q.uppercase()}“ direkt hinzufügen")
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Detail

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(a: Analysis, onBack: () -> Unit, onDelete: () -> Unit) {
    val ranges = listOf("3 M" to 63, "6 M" to 126, "1 J" to 252, "Max" to Int.MAX_VALUE)
    var rangeIdx by rememberSaveable { mutableIntStateOf(1) }
    var sel by remember { mutableStateOf<Int?>(null) }
    var askDelete by remember { mutableStateOf(false) }
    val n = minOf(ranges[rangeIdx].second, a.closes.size)
    val from = a.closes.size - n
    val closes = a.closes.copyOfRange(from, a.closes.size)
    val tsi = a.tsi.copyOfRange(from, a.tsi.size)
    val sig = a.signal.copyOfRange(from, a.signal.size)
    val times = a.times.copyOfRange(from, a.times.size)
    val s = sel?.coerceIn(0, n - 1)
    val periodChange = (closes.last() / closes.first() - 1) * 100

    Scaffold(
        containerColor = C.bg,
        topBar = {
            TopAppBar(
                title = { Text(a.symbol) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } },
                actions = { IconButton(onClick = { askDelete = true }) { Icon(Icons.Filled.Delete, "Entfernen") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = C.bg),
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(bottom = 32.dp),
        ) {
            Text(a.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(listOf(a.symbol, a.exchange, a.currency).filter { it.isNotBlank() }.joinToString(" · "),
                color = C.muted, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(Fmt.price(a.price, a.currency), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(10.dp))
                Text(Fmt.pct(a.changePct), color = if (a.changePct >= 0) C.up else C.down,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 5.dp))
            }
            Spacer(Modifier.height(14.dp))

            // Trend-Karte
            Card(colors = CardDefaults.cardColors(containerColor = a.trend.color.copy(alpha = 0.12f)), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp).fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TrendChip(a.trend)
                        Spacer(Modifier.weight(1f))
                        Text(Fmt.signed(a.tsiNow), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = a.trend.color)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(a.trend.explain, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    Text("TSI ${Fmt.signed(a.tsiNow)} · Signal ${Fmt.signed(a.signalNow)}" +
                        (a.lastCross?.let { " · Kreuzung " + (if (it.up) "nach oben " else "nach unten ") + Fmt.ago(it.daysAgo) } ?: ""),
                        style = MaterialTheme.typography.labelMedium, color = C.muted)
                }
            }
            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ranges.forEachIndexed { i, r ->
                    FilterChip(selected = i == rangeIdx, onClick = { rangeIdx = i; sel = null }, label = { Text(r.first) })
                }
            }
            Spacer(Modifier.height(10.dp))

            // Auswahl-Info
            Card(colors = CardDefaults.cardColors(containerColor = C.card), shape = RoundedCornerShape(14.dp)) {
                Text(
                    if (s != null) "${Fmt.date(times[s])}   Kurs ${Fmt.price(closes[s], a.currency)}   TSI ${Fmt.signed(tsi[s])}   Signal ${Fmt.signed(sig[s])}"
                    else "Zeitraum: ${Fmt.pct(periodChange)} · Diagramm antippen oder wischen für Details",
                    style = MaterialTheme.typography.labelMedium, color = C.text,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(10.dp))

            ChartCard("Kursverlauf", times) {
                PriceChart(closes, if (periodChange >= 0) C.up else C.down, s, { sel = it }, Modifier.fillMaxWidth().height(180.dp))
            }
            Spacer(Modifier.height(12.dp))
            ChartCard("True Strength Index (25/13) mit Signal (7)", times, legend = true) {
                TsiChart(tsi, sig, s, { sel = it }, Modifier.fillMaxWidth().height(180.dp))
            }
            Spacer(Modifier.height(14.dp))
            InfoCard()
        }
    }
    if (askDelete) DeleteDialog(a.name, onConfirm = { askDelete = false; onDelete() }, onDismiss = { askDelete = false })
}

@Composable
fun ChartCard(title: String, times: LongArray, legend: Boolean = false, chart: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = C.card), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = C.muted)
            if (legend) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp, 3.dp).background(C.text)); Text("  TSI   ", style = MaterialTheme.typography.labelSmall, color = C.muted)
                Box(Modifier.size(12.dp, 3.dp).background(C.signal)); Text("  Signal", style = MaterialTheme.typography.labelSmall, color = C.muted)
            }
            Spacer(Modifier.height(8.dp))
            chart()
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(Fmt.date(times.first()), style = MaterialTheme.typography.labelSmall, color = C.muted)
                Spacer(Modifier.weight(1f))
                Text(Fmt.date(times.last()), style = MaterialTheme.typography.labelSmall, color = C.muted)
            }
        }
    }
}

@Composable
fun InfoCard() {
    Card(colors = CardDefaults.cardColors(containerColor = C.card), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("So liest du den TSI", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            listOf(
                "Der TSI (True Strength Index nach W. Blau) misst das doppelt geglättete Kursmomentum auf einer Skala von −100 bis +100.",
                "Über 0 überwiegen steigende, unter 0 fallende Tageskurse.",
                "Kreuzt der TSI seine Signallinie nach oben/unten, dreht das kurzfristige Momentum.",
                "Werte über +25 bzw. unter −25 gelten als ausgeprägte (teils überdehnte) Trends.",
                "Der TSI ist ein nachlaufender Indikator, kein Prognosemodell. Keine Anlageberatung.",
            ).forEach { Text("•  $it", style = MaterialTheme.typography.bodySmall, color = C.muted, modifier = Modifier.padding(vertical = 2.dp)) }
        }
    }
}
