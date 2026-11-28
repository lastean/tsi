package de.tsi.app

import android.graphics.Color as AColor
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel

/** FragmentActivity (statt ComponentActivity) wird für die Entsperr-Abfrage (BiometricPrompt) benötigt. */
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
        )
        val ctx = this
        setContent {
            TsiTheme {
                // Nach einem Absturz zuerst den Bericht zeigen, bevor die Daten erneut geladen werden
                var crash by remember { mutableStateOf(CrashLog.read(ctx)) }
                val report = crash
                if (report != null) {
                    CrashScreen(
                        report,
                        onContinue = { CrashLog.clear(ctx); crash = null },
                        onReset = { CrashLog.resetData(ctx); CrashLog.clear(ctx); crash = null },
                    )
                } else {
                    App()
                }
            }
        }
    }
}

@Composable
fun CrashScreen(report: String, onContinue: () -> Unit, onReset: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    Surface(color = C.bg, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.systemBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Die App wurde beim letzten Mal unerwartet beendet", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Bitte kopiere den Fehlerbericht und schick ihn zur Fehlersuche. Er enthält nur App-Version, Android-Version, Gerätemodell und den technischen Ablauf, keine persönlichen Daten.",
                style = MaterialTheme.typography.bodyMedium, color = C.muted)
            Card(colors = CardDefaults.cardColors(containerColor = C.card), modifier = Modifier.weight(1f).fillMaxWidth()) {
                Text(report, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = C.text,
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(12.dp))
            }
            Button(onClick = { clipboard.setText(AnnotatedString(report)); copied = true }, modifier = Modifier.fillMaxWidth()) {
                Text(if (copied) "Kopiert ✓" else "Fehlerbericht kopieren")
            }
            OutlinedButton(onClick = onReset, modifier = Modifier.fillMaxWidth()) { Text("Zwischenspeicher und Stellschrauben zurücksetzen, dann starten") }
            TextButton(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("App normal starten") }
        }
    }
}

private class Tab(val label: String, val title: String, val icon: ImageVector)

private const val TAB_OVERVIEW = 0
private const val TAB_POTENTIAL = 1
private const val TAB_MARKET = 2
private const val TAB_BACKTEST = 3

private val tabs = listOf(
    Tab("Übersicht", "TSI Trends", Icons.AutoMirrored.Filled.List),
    Tab("Top Potential", "Top Potential", Icons.Filled.Star),
    Tab("Markt", "Marktumfeld", AppIcons.TrendingUp),
    Tab("Backtest", "Backtest", AppIcons.Bars),
    Tab("Stellschrauben", "Stellschrauben", Icons.Filled.Settings),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(vm: MainViewModel = viewModel()) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }

    val entry = vm.entries.find { it.symbol == selected }
    if (entry != null && entry.analysis != null) {
        BackHandler { selected = null }
        DetailScreen(entry.analysis, vm, onBack = { selected = null }, onDelete = {
            vm.remove(entry.symbol); selected = null
        })
        return
    }
    BackHandler(enabled = tab != 0) { tab = 0 }

    Scaffold(
        containerColor = C.bg,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(tabs[tab].title, fontWeight = FontWeight.Bold)
                        val sub = when (tab) {
                            TAB_OVERVIEW -> vm.lastUpdate?.let { "Stand ${Fmt.time(it)} · Empfehlungs-Score aus ${de.tsi.app.core.Factor.entries.size} Faktoren" } ?: "Lade Kurse …"
                            TAB_POTENTIAL -> "Nebenwerte abseits von DAX und S&P 500"
                            TAB_MARKET -> "Vergleichsindizes, VIX, Zinsstruktur"
                            TAB_BACKTEST -> "Wie gut der Score in der Vergangenheit war"
                            else -> "Gewichte, Filter und Datenquellen"
                        }
                        Text(sub, style = MaterialTheme.typography.labelSmall, color = C.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                actions = {
                    if (tab == TAB_OVERVIEW || tab == TAB_MARKET) IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Aktualisieren") }
                    if (tab == TAB_POTENTIAL) IconButton(onClick = vm::refreshPotential) { Icon(Icons.Filled.Refresh, "Neu laden") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = C.bg),
            )
        },
        bottomBar = { BottomBar(tab) { tab = it } },
        floatingActionButton = {
            if (tab == TAB_OVERVIEW) ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Aktie hinzufügen") },
                containerColor = C.accent, contentColor = Color(0xFF04121F),
            )
        },
    ) { pad ->
        val m = Modifier.padding(pad)
        when (tab) {
            TAB_OVERVIEW -> OverviewScreen(vm, onOpen = { selected = it }, modifier = m)
            TAB_POTENTIAL -> PotentialScreen(vm, onOpen = { selected = it }, modifier = m)
            TAB_MARKET -> MarketScreen(vm, m)
            TAB_BACKTEST -> BacktestScreen(vm, m)
            else -> SettingsScreen(vm, m)
        }
    }
    if (showAdd) AddDialog(vm) { showAdd = false; vm.clearSearch() }
}

/**
 * Eigene Navigationsleiste statt NavigationBar: Fünf Reiter mit langen Beschriftungen („Top Potential“,
 * „Stellschrauben“) passen ohne die festen 8-dp-Abstände der Material-Leiste auch auf 360-dp-Displays.
 */
@Composable
private fun BottomBar(selected: Int, onSelect: (Int) -> Unit) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    Surface(color = C.card) {
        BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding()) {
            // Einheitliche Schriftgröße, die auch die längste Beschriftung in eine Reiterbreite passen lässt (9–11 sp)
            val itemPx = with(density) { (maxWidth / tabs.size - 6.dp).toPx() }
            val base = TextStyle(fontSize = 11.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold)
            val widest = remember(itemPx) { tabs.maxOf { measurer.measure(it.label, base).size.width }.toFloat() }
            val size = (11f * minOf(1f, itemPx / widest)).coerceAtLeast(9f).sp
            Row(Modifier.fillMaxWidth().height(68.dp).selectableGroup()) {
                tabs.forEachIndexed { i, t ->
                    val sel = i == selected
                    Column(
                        Modifier.weight(1f).fillMaxHeight().selectable(selected = sel, onClick = { onSelect(i) }, role = Role.Tab),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            Modifier.clip(RoundedCornerShape(50)).background(if (sel) Color(0xFF0C4A6E) else Color.Transparent)
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                        ) {
                            Icon(t.icon, null, tint = if (sel) C.text else C.muted, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            t.label, fontSize = size, letterSpacing = 0.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            color = if (sel) C.text else C.muted, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }
        }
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

@Composable
fun AddDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = C.cardHi, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = 620.dp)) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Aktie suchen", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Schließen") }
                }
                OutlinedTextField(
                    value = vm.query, onValueChange = vm::onQuery,
                    placeholder = { Text("Name oder Kürzel, z. B. BASF") },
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
                            TextButton(onClick = { vm.add(q, ""); onDismiss() }) { Text("Kürzel „${q.uppercase()}“ direkt hinzufügen") }
                        }
                    }
                }
            }
        }
    }
}
