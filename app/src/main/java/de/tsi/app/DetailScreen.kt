package de.tsi.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.tsi.app.core.Analysis
import de.tsi.app.core.Benchmarks
import de.tsi.app.core.Factor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(a: Analysis, onBack: () -> Unit, onDelete: () -> Unit) {
    val ranges = listOf("3 M" to 63, "6 M" to 126, "1 J" to 252, "Max" to Int.MAX_VALUE)
    var rangeIdx by rememberSaveable { mutableIntStateOf(1) }
    var sel by remember { mutableStateOf<Int?>(null) }
    var askDelete by remember { mutableStateOf(false) }
    val total = a.closes.size
    val from = maxOf(a.warmup, total - ranges[rangeIdx].second)
    val n = total - from
    val closes = a.closes.copyOfRange(from, total)
    val sma = a.sma200.copyOfRange(from, total)
    val tsi = a.tsi.copyOfRange(from, total)
    val sig = a.signal.copyOfRange(from, total)
    val times = a.times.copyOfRange(from, total)
    val s = sel?.coerceIn(0, n - 1)
    val periodChange = (closes.last() / closes.first() - 1) * 100
    val color = recColor(a.rec)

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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column {
                Text(a.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(listOf(a.symbol, a.exchange, a.currency).filter { it.isNotBlank() }.joinToString(" · "),
                    color = C.muted, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(Fmt.price(a.price, a.currency), fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                    Text(Fmt.pct(a.changePct), color = if (a.changePct >= 0) C.up else C.down,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 4.dp))
                }
            }

            // ---- Empfehlungs-Score
            SectionCard(container = color.copy(alpha = 0.10f)) {
                Text("Empfehlungs-Score", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                ScoreGauge(a.score)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Text(Fmt.score(a.score), fontSize = 34.sp, fontWeight = FontWeight.Bold, color = color)
                    Spacer(Modifier.width(12.dp))
                    RecPill(a.rec)
                }
                Spacer(Modifier.height(6.dp))
                a.rec?.let { Text(it.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth()) }
                Spacer(Modifier.height(4.dp))
                Text(
                    "${a.result.used} von ${Factor.entries.size} Faktoren aktiv · Vergleichsindex ${Benchmarks.name(a.benchSymbol)}" +
                        if (a.result.stress) " · Marktfilter aktiv" else "",
                    style = MaterialTheme.typography.labelSmall, color = C.muted,
                )
                if (a.result.stress) {
                    Spacer(Modifier.height(8.dp))
                    Pill("Stressphase: Trendfaktoren gedämpft", C.warn)
                }
            }

            // ---- Faktoren
            SectionCard("Woraus sich der Score ergibt", "Balken = Beitrag je Faktor von −1 bis +1") {
                a.result.parts.forEach { FactorRow(it) }
            }

            // ---- Charts
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ranges.forEachIndexed { i, r ->
                    FilterChip(selected = i == rangeIdx, onClick = { rangeIdx = i; sel = null }, label = { Text(r.first) })
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = C.card)) {
                Text(
                    if (s != null) "${Fmt.date(times[s])} · Kurs ${Fmt.price(closes[s], a.currency)} · TSI ${Fmt.signed(tsi[s])} · Signal ${Fmt.signed(sig[s])}"
                    else "Zeitraum ${Fmt.pct(periodChange)} · Diagramm antippen oder wischen",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
                )
            }
            ChartCard("Kurs mit 200-Tage-Linie", times, legend = listOf("Kurs" to C.text, "200-Tage-Linie" to C.signal)) {
                LineChart(closes, if (periodChange >= 0) C.up else C.down, Modifier.fillMaxWidth().height(180.dp),
                    overlay = sma, sel = s, onSel = { sel = it })
            }
            ChartCard("TSI (kurzfristiges Momentum) mit Signallinie", times,
                legend = listOf("TSI" to C.text, "Signal" to C.signal)) {
                TsiChart(tsi, sig, s, { sel = it }, Modifier.fillMaxWidth().height(160.dp))
            }

            // ---- Fundamentaldaten
            val f = a.fundamentals
            SectionCard("Fundamentaldaten", if (f != null && f.source.isNotBlank()) "Quelle: ${f.source}" else null) {
                if (f == null) {
                    Text("Für diesen Wert liegen keine Fundamentaldaten vor (z. B. Index, ETF, Bank ohne Bruttogewinn), " +
                        "oder die Quelle ist in den Stellschrauben ausgeschaltet.",
                        style = MaterialTheme.typography.bodySmall, color = C.muted)
                } else {
                    val cur = Fmt.cur(f.currency.ifBlank { a.currency })
                    InfoLine("Bruttogewinn (12 Monate)", if (f.grossProfit.isNaN()) "–" else Fmt.num(f.grossProfit / 1e9, 1) + " Mrd. " + cur)
                    InfoLine("Bilanzsumme", if (f.assets.isNaN()) "–" else Fmt.num(f.assets / 1e9, 1) + " Mrd. " + cur)
                    InfoLine("Bruttoprofitabilität (GP/A)", Fmt.num(f.gpa, 2))
                    InfoLine("Gewinn je Aktie (12 Monate)", if (f.eps.isNaN()) "–" else Fmt.num(f.eps, 2) + " " + Fmt.cur(a.currency))
                    val ep = if (f.eps.isNaN()) Double.NaN else f.eps / a.price
                    InfoLine("KGV", if (ep.isNaN() || ep <= 0) "–" else Fmt.num(1 / ep, 1))
                    InfoLine("Stand der Daten", f.asOf.ifBlank { "–" })
                }
            }

            SectionCard("So entsteht der Score") {
                Bullet("Jeder Faktor wird auf −1 bis +1 abgebildet und mit den Stellschrauben (Einstellungen) gewichtet. Der Score ist der gewichtete Mittelwert × 100.")
                Bullet("Ab +15 positiv, ab +40 stark positiv; entsprechend negativ. Der Pfeil zeigt bei +100 senkrecht nach oben, bei −100 nach unten.")
                Bullet("Marktfilter: Liegt der Vergleichsindex unter seiner 200-Tage-Linie oder ist der VIX hoch, werden die Trendfaktoren gedämpft. Momentum-Strategien brechen gerade in solchen Phasen ein (Daniel & Moskowitz 2016).")
                Bullet("Ob der Score für deine Liste in der Vergangenheit funktioniert hätte, zeigt der Reiter „Backtest“.")
                Bullet("Der Score beschreibt nachweislich wirksame, aber schwache Zusammenhänge. Er ist keine Prognose und keine Anlageberatung.")
            }
        }
    }
    if (askDelete) DeleteDialog(a.name, onConfirm = { askDelete = false; onDelete() }, onDismiss = { askDelete = false })
}

@Composable
fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = C.muted, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ChartCard(
    title: String,
    times: LongArray,
    legend: List<Pair<String, androidx.compose.ui.graphics.Color>> = emptyList(),
    chart: @Composable () -> Unit,
) {
    SectionCard {
        Text(title, style = MaterialTheme.typography.titleSmall, color = C.muted)
        if (legend.isNotEmpty()) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            legend.forEach { (l, c) ->
                Box(Modifier.size(12.dp, 3.dp).background(c))
                Text("  $l   ", style = MaterialTheme.typography.labelSmall, color = C.muted)
            }
        }
        Spacer(Modifier.height(8.dp))
        chart()
        if (times.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(Fmt.date(times.first()), style = MaterialTheme.typography.labelSmall, color = C.muted)
            Spacer(Modifier.weight(1f))
            Text(Fmt.date(times.last()), style = MaterialTheme.typography.labelSmall, color = C.muted)
        }
    }
}
