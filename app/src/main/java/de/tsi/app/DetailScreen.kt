package de.tsi.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.tsi.app.core.Analysis
import de.tsi.app.core.Benchmarks
import de.tsi.app.core.Factor
import de.tsi.app.core.Schedule
import de.tsi.app.core.Sectors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(a: Analysis, vm: MainViewModel, onBack: () -> Unit, onDelete: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var askDelete by remember { mutableStateOf(false) }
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
        Column(Modifier.padding(pad).fillMaxSize()) {
            // Kopf: Name, Kurs, Score
            Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOf(a.symbol, a.exchange, a.profile?.let { Sectors.german(it.sector) } ?: "").filter { it.isNotBlank() }.joinToString(" · "),
                        color = C.muted, style = MaterialTheme.typography.labelMedium)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(Fmt.price(a.price, a.currency), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Text(Fmt.pct(a.changePct), color = if (a.changePct >= 0) C.up else C.down,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 3.dp))
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ScoreDial(a.score, 54.dp)
                    Text(Fmt.score(a.score), fontWeight = FontWeight.Bold, color = color)
                }
            }
            IdsRow(vm, a.symbol, a.name, Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp))
            TabRow(selectedTabIndex = tab, containerColor = C.bg, contentColor = C.accent) {
                listOf("Analyse", "Eckdaten", "News").forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
                }
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    0 -> AnalysisTab(a, vm)
                    1 -> FactsTab(a)
                    else -> NewsTab(a, vm)
                }
            }
        }
    }
    if (askDelete) DeleteDialog(a.name, onConfirm = { askDelete = false; onDelete() }, onDismiss = { askDelete = false })
}

// ------------------------------------------------------------------ Analyse

@Composable
private fun AnalysisTab(a: Analysis, vm: MainViewModel) {
    val ranges = listOf("3 M" to 63, "6 M" to 126, "1 J" to 252, "Max" to Int.MAX_VALUE)
    var rangeIdx by rememberSaveable { mutableIntStateOf(1) }
    var sel by remember { mutableStateOf<Int?>(null) }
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
            "${a.result.used} von ${Factor.entries.size} Faktoren aktiv · Vergleichsindex ${Benchmarks.name(a.benchSymbol)}",
            style = MaterialTheme.typography.labelSmall, color = C.muted,
        )
        if (a.result.stress) {
            Spacer(Modifier.height(8.dp))
            Pill("Stressphase: Trendfaktoren gedämpft", C.warn)
        }
    }
    RadarCard(a, vm)
    SectionCard("Woraus sich der Score ergibt", "Balken = Beitrag je Faktor von −1 bis +1") {
        a.result.parts.forEach { FactorRow(it) }
    }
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
    ChartCard("TSI (kurzfristiges Momentum) mit Signallinie", times, legend = listOf("TSI" to C.text, "Signal" to C.signal)) {
        TsiChart(tsi, sig, s, { sel = it }, Modifier.fillMaxWidth().height(160.dp))
    }
    SectionCard("So entsteht der Score") {
        Bullet("Jeder Faktor wird auf −1 bis +1 abgebildet und mit den Stellschrauben gewichtet. Der Score ist der gewichtete Mittelwert × 100.")
        Bullet("Ab +15 positiv, ab +40 stark positiv; entsprechend negativ. Der Pfeil zeigt bei +100 senkrecht nach oben, bei −100 nach unten.")
        Bullet("Marktfilter: Liegt der Vergleichsindex unter seiner 200-Tage-Linie oder ist der VIX hoch, werden Trendfaktoren gedämpft (Daniel & Moskowitz 2016).")
        Bullet("Der Score beschreibt belegte, aber schwache Zusammenhänge. Er ist keine Prognose und keine Anlageberatung.")
    }
}

// ------------------------------------------------------------------ Eckdaten & Termine

@Composable
private fun FactsTab(a: Analysis) {
    val f = a.fundamentals
    val cal = a.calendar
    val now = System.currentTimeMillis() / 1000

    SectionCard("Termine") {
        val next = cal?.nextEarnings(now)
        if (next != null && cal != null) {
            InfoLine("Nächste Quartalszahlen", Fmt.day(next))
            Text(Fmt.inDays(next) + if (cal.earningsEstimate) " · von Yahoo geschätzt" else " · bestätigt laut Yahoo",
                style = MaterialTheme.typography.labelSmall, color = C.muted)
        } else {
            val w = f?.lastPeriod?.let { Schedule.estimate(it) }
            if (w != null) {
                InfoLine("Nächste Quartalszahlen", "ca. ${Fmt.localDate(w.from)} – ${Fmt.localDate(w.to)}")
                Text("Schätzung: Quartal endet am ${Fmt.localDate(w.periodEnd)}, Zahlen erscheinen meist 3–8 Wochen danach. " +
                    "Yahoo liefert für diesen Wert keinen Termin.", style = MaterialTheme.typography.labelSmall, color = C.muted)
            } else {
                Text("Kein Termin verfügbar.", style = MaterialTheme.typography.bodySmall, color = C.muted)
            }
        }
        cal?.exDividend?.let { InfoLine(if (it >= now - 86_400) "Nächster Ex-Dividenden-Tag" else "Letzter Ex-Dividenden-Tag", Fmt.day(it)) }
        cal?.dividendDate?.let { InfoLine("Dividenden-Zahltag", Fmt.day(it)) }
        a.lastDividend?.let { (t, v) -> InfoLine("Letzte Ausschüttung", "${Fmt.num(v, 2)} ${Fmt.cur(a.currency)} am ${Fmt.date(t)}") }
        f?.lastPeriod?.takeIf { it.isNotBlank() }?.let { lp ->
            InfoLine("Zuletzt berichtetes Quartal", "zum " + runCatching { Fmt.localDate(java.time.LocalDate.parse(lp)) }.getOrDefault(lp))
        }
    }

    val v = a.valuation
    SectionCard("Bewertung", v?.let { if (it.sectorRelative) "Vergleich mit Branchen-Richtwert (${it.sectorDe})" else "Vergleich mit Markt-Richtwert (KGV ${Fmt.num(Sectors.MARKET_PE, 0)})" }) {
        if (f == null || v == null) {
            Text("Keine Gewinndaten verfügbar.", style = MaterialTheme.typography.bodySmall, color = C.muted)
        } else {
            val cur = Fmt.cur(a.currency)
            InfoLine("Gewinn je Aktie (12 Monate)", if (f.eps.isNaN()) "–" else Fmt.num(f.eps, 2) + " " + cur)
            InfoLine("KGV (12 Monate)", if (f.eps.isNaN() || f.eps <= 0) "–" else Fmt.ratio(a.price / f.eps))
            if (!f.epsNorm.isNaN()) {
                InfoLine("Ø Gewinn je Aktie (${f.epsYears} Geschäftsjahre)", Fmt.num(f.epsNorm, 2) + " " + cur)
                InfoLine("KGV auf Ø-Gewinn", if (f.epsNorm <= 0) "–" else Fmt.ratio(a.price / f.epsNorm))
            }
            InfoLine("Richtwert-KGV", v.refPe?.let { Fmt.num(it, 0) } ?: "nicht sinnvoll für ${v.sectorDe}")
            InfoLine("Im Score verwendet", (if (v.normalized) "Ø-Gewinn" else "Gewinn 12 Monate") + " · KGV " + Fmt.ratio(v.pe))
            Spacer(Modifier.height(6.dp))
            Text("Richtwerte sind grobe, gerundete Näherungen an langfristige Branchendurchschnitte, keine exakten Marktdaten.",
                style = MaterialTheme.typography.labelSmall, color = C.muted)
        }
    }

    SectionCard("Eckdaten", f?.let { "Quelle: ${it.source.ifBlank { "Yahoo Finance" }} · Stand ${it.asOf}" }) {
        val rc = f?.currency?.ifBlank { a.currency } ?: a.currency
        InfoLine("Marktkapitalisierung", Fmt.big(a.marketCap, a.currency))
        if (f != null) {
            InfoLine("Umsatz (12 Monate)", Fmt.big(f.revenue, rc))
            InfoLine("Nettogewinn (12 Monate)", Fmt.big(f.netIncome, rc))
            InfoLine("Bruttomarge", if (f.revenue > 0) Fmt.pctPlain(f.grossProfit / f.revenue) else "–")
            InfoLine("Nettomarge", if (f.revenue > 0) Fmt.pctPlain(f.netIncome / f.revenue) else "–")
            InfoLine("Bruttoprofitabilität (GP/A)", Fmt.ratio(f.gpa, 2))
            InfoLine("Eigenkapital", Fmt.big(f.equity, rc))
            InfoLine("Kurs-Buchwert-Verhältnis", Fmt.ratio(a.priceToBook))
        }
        InfoLine("Dividende (12 Monate)", if (a.dividendTtm > 0) "${Fmt.num(a.dividendTtm, 2)} ${Fmt.cur(a.currency)} · Rendite ${Fmt.pctPlain(a.dividendYield, 2)}" else "keine")
        InfoLine("52-Wochen-Hoch / -Tief", "${Fmt.num(a.high52)} / ${Fmt.num(a.low52)}")
        InfoLine("Seit Jahresbeginn", Fmt.frac(a.perfYtd))
        InfoLine("1 Jahr", Fmt.frac(a.perf1y))
        a.profile?.industry?.takeIf { it.isNotBlank() }?.let { InfoLine("Branche", it) }
    }
}

// ------------------------------------------------------------------ KI-News-Radar

@Composable
private fun RadarCard(a: Analysis, vm: MainViewModel) {
    val key = a.data.symbol
    val st = vm.radar[key] ?: RadarState()
    val r = st.result
    val rec = r?.rec
    val uri = LocalUriHandler.current
    val now = System.currentTimeMillis() / 1000
    fun openHeadline(n: Int) { r?.headlines?.getOrNull(n - 1)?.let { runCatching { uri.openUri(it.link) } } }
    SectionCard("KI-Einschätzung", "Claude wertet Schlagzeilen, Kennzahlen, Termine und Score aus") {
        if (vm.apiKeyHint == null) {
            Text("Dafür wird ein eigener Anthropic-API-Schlüssel benötigt: Stellschrauben → KI-Einschätzung. " +
                "Die Kosten laufen über dein Anthropic-Konto.", style = MaterialTheme.typography.bodySmall, color = C.muted)
        }
        if (rec != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionTile("Neueinstieg", RadarUi.newLabel(rec.newPosition), RadarUi.actionColor(rec.newPosition), Modifier.weight(1f))
                ActionTile("Im Depot", RadarUi.heldLabel(rec.existingPosition), RadarUi.actionColor(rec.existingPosition), Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
        }
        if (r != null) {
            Text(r.summary, style = MaterialTheme.typography.bodyMedium)
            if (rec != null && rec.reasons.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text("Begründung", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                rec.reasons.forEach { re ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = re.headline > 0) { openHeadline(re.headline) }
                            .padding(vertical = 5.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(RadarUi.dirArrow(re.direction), color = RadarUi.dirColor(re.direction), modifier = Modifier.width(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text((de.tsi.app.core.NewsRadar.bases[re.basis] ?: re.basis) + if (re.headline > 0) " · Schlagzeile [${re.headline}]" else "",
                                style = MaterialTheme.typography.labelSmall, color = if (re.headline > 0) C.accent else C.muted)
                            Text(re.text, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (rec != null && rec.counterpoints.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("Dagegen spricht", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                rec.counterpoints.forEach { Bullet(it) }
            }
            if (rec != null && rec.watch.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text("Beobachten", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(rec.watch, style = MaterialTheme.typography.bodySmall)
            }
            if (rec == null) {
                Text("Ältere Auswertung ohne Handlungseinschätzung. Bitte neu einschätzen.", style = MaterialTheme.typography.labelSmall, color = C.warn)
            }

            Spacer(Modifier.height(12.dp))
            val tv = r.toneValue
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Nachrichten " + (RadarUi.toneLabel[r.tone] ?: r.tone), RadarUi.toneColor(tv))
                Pill("Risiko " + r.risk, RadarUi.riskColor(r.risk))
            }
            if (r.events.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                r.events.forEach { e ->
                    val h = r.headlines.getOrNull(e.headline - 1)
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = h != null) { openHeadline(e.headline) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(RadarUi.dirArrow(e.direction), color = RadarUi.dirColor(e.direction), modifier = Modifier.width(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text((de.tsi.app.core.NewsRadar.categories[e.category] ?: e.category) + " · Gewicht " + e.severity,
                                style = MaterialTheme.typography.labelSmall, color = C.muted)
                            Text(e.note, style = MaterialTheme.typography.bodySmall)
                            h?.let { Text("[${e.headline}] ${it.title}", style = MaterialTheme.typography.labelSmall, color = C.accent, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            val cost = r.costUsd
            Text(
                listOf(
                    de.tsi.app.core.NewsRadar.models[r.model] ?: r.model,
                    Fmt.since(r.createdAt),
                    "${r.headlines.size} Schlagzeilen",
                    "Sicherheit ${r.confidence}",
                    if (cost.isNaN()) "" else "≈ ${Fmt.num(cost, 3)} $",
                ).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall, color = C.muted,
            )
            if (!r.isFresh(now)) Text("Älter als 24 Stunden – Kurse und Nachrichten haben sich womöglich geändert.", style = MaterialTheme.typography.labelSmall, color = C.warn)
        }
        st.error?.let {
            Spacer(Modifier.height(6.dp))
            Text("⚠ $it", color = C.down, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(10.dp))
        if (st.loading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Claude wertet Schlagzeilen und Kennzahlen aus …", style = MaterialTheme.typography.bodySmall, color = C.muted)
            }
        } else {
            Button(onClick = { vm.analyzeNews(key, a.name) }, enabled = vm.apiKeyHint != null, modifier = Modifier.fillMaxWidth()) {
                Text(if (r == null) "Mit KI einschätzen" else "Neu einschätzen")
            }
        }
        Text(
            "KI-Einschätzung auf Basis der App-Daten, keine Anlageberatung. Sie kennt weder dein Depot noch deine Ziele oder Steuern. " +
                "Schlagzeilen und Kennzahlen sagen Kurse laut Forschung nur schwach voraus. Gesendet werden Kennzahlen, Schlagzeilen und Firmenname an Anthropic.",
            style = MaterialTheme.typography.labelSmall, color = C.muted, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun ActionTile(title: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.14f)).padding(12.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = C.muted)
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = color)
    }
}

// ------------------------------------------------------------------ Nachrichten

@Composable
private fun NewsTab(a: Analysis, vm: MainViewModel) {
    val key = a.data.symbol
    LaunchedEffect(key) { vm.loadNews(key, a.name) }
    if (!vm.settings.newsOn) {
        SectionCard { Text("Nachrichten sind in den Stellschrauben ausgeschaltet.", color = C.muted) }
        return
    }
    val st = vm.news[key] ?: NewsState(loading = true)
    val uri = LocalUriHandler.current
    Text("Die KI-Einschätzung zu diesen Schlagzeilen findest du im Reiter „Analyse“; dort öffnet ein Tipp auf eine Begründung die zugehörige Meldung.",
        style = MaterialTheme.typography.labelSmall, color = C.muted)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Schlagzeilen", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (st.loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        else IconButton(onClick = { vm.loadNews(key, a.name, force = true) }) { Icon(Icons.Filled.Refresh, "Neu laden") }
    }
    st.error?.let { Text("⚠ $it", color = C.down, style = MaterialTheme.typography.bodySmall) }
    if (!st.loading && st.items.isEmpty() && st.error == null) Text("Keine aktuellen Schlagzeilen gefunden.", color = C.muted)
    st.items.forEach { n ->
        Card(
            colors = CardDefaults.cardColors(containerColor = C.card), shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { runCatching { uri.openUri(n.link) } },
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(n.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(listOf(n.publisher, Fmt.since(n.time)).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall, color = C.muted, modifier = Modifier.weight(1f))
                    Text(if (n.source == "Google News") "DE" else "EN", style = MaterialTheme.typography.labelSmall, color = C.accent,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(C.accent.copy(alpha = 0.12f)).padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }
    }
    Text("Quellen: Google News (deutsch), Yahoo Finance (englisch). Antippen öffnet den Artikel beim Herausgeber. " +
        "Schlagzeilen sind nicht redaktionell geprüft und kein Kaufsignal.", style = MaterialTheme.typography.labelSmall, color = C.muted)
}

@Composable
fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = C.muted, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ChartCard(
    title: String,
    times: LongArray,
    legend: List<Pair<String, Color>> = emptyList(),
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
