package de.tsi.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.tsi.app.core.Benchmarks
import de.tsi.app.core.Factor
import de.tsi.app.core.Horizon
import de.tsi.app.core.Lookback
import de.tsi.app.core.Part
import de.tsi.app.core.Region
import de.tsi.app.core.Report
import de.tsi.app.core.Discovery
import de.tsi.app.core.Universe
import de.tsi.app.core.UEntry

@Composable
fun PotentialScreen(vm: MainViewModel, onOpen: (String) -> Unit, modifier: Modifier) {
    LaunchedEffect(Unit) { vm.openPotential() }
    val region = vm.potRegion
    val view = vm.potentialView()
    var shown by rememberSaveable(region, vm.potHorizon, vm.potSegment, vm.potSort) { mutableIntStateOf(30) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "filter") { FilterCard(vm) }
        item(key = "status") { StatusCard(vm) }
        if (view != null) {
            if (view.rows.isEmpty()) item(key = "empty") {
                SectionCard {
                    Text(
                        if (vm.potSort == PotSort.REPORTS) {
                            if (vm.reportStates[region]?.loading == true) "Berichte werden geladen …"
                            else "In den Berichten der letzten 14 Tage wurde keine Aktie dieser Auswahl gefunden."
                        } else "Keine Werte in dieser Auswahl.",
                        color = C.muted,
                    )
                }
            }
            val withF = view.withFundamentals
            itemsIndexed(view.rows.take(shown), key = { _, r -> r.c.symbol }) { i, row ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (withF > 0 && i == 0) GroupLabel("Vorauswahl mit Qualität und Bewertung")
                    if (withF > 0 && i == withF) GroupLabel("Ohne Fundamentaldaten (nur Kursfaktoren)")
                    PotCard(
                        vm = vm, rank = i + 1, row = row, horizon = vm.potHorizon, expanded = open == row.c.symbol,
                        loaded = vm.entries.find { it.symbol == row.c.symbol }?.analysis != null,
                        onToggle = { open = if (open == row.c.symbol) null else row.c.symbol },
                        onAdd = { vm.add(row.c.symbol, row.e.name) },
                        onOpen = { onOpen(row.c.symbol) },
                    )
                }
            }
            if (view.rows.size > shown) item(key = "more") {
                OutlinedButton(onClick = { shown += 30 }, modifier = Modifier.fillMaxWidth()) {
                    Text("Weitere ${minOf(30, view.rows.size - shown)} anzeigen (${view.rows.size - shown} übrig)")
                }
            }
            if (view.pinned.isNotEmpty()) item(key = "pinned") { PinnedCard(view.pinned) }
        }
        item(key = "method") { MethodCard(region, vm.potHorizon) }
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = C.muted, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp))
}

@Composable
private fun ChipRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun FilterCard(vm: MainViewModel) {
    val region = vm.potRegion
    SectionCard {
        ChipRow {
            Region.entries.forEach { r ->
                FilterChip(selected = r == region, onClick = { vm.selectPotRegion(r) }, label = { Text(r.label) })
            }
        }
        ChipRow {
            Horizon.entries.forEach { h ->
                FilterChip(selected = h == vm.potHorizon, onClick = { vm.selectPotHorizon(h) }, label = { Text(h.label) })
            }
        }
        val segs = Universe.segments(region)
        if (segs.size > 1) ChipRow {
            FilterChip(selected = vm.potSegment == null, onClick = { vm.selectPotSegment(null) }, label = { Text("Alle") })
            segs.forEach { sgm ->
                FilterChip(selected = vm.potSegment == sgm, onClick = { vm.selectPotSegment(sgm) }, label = { Text(sgm) })
            }
        }
        val rep = vm.reportStates[region]
        ChipRow {
            PotSort.entries.forEach { s ->
                val n = if (s == PotSort.REPORTS) rep?.mentions?.size else null
                FilterChip(selected = s == vm.potSort, onClick = { vm.selectPotSort(s) },
                    label = { Text(s.label + (n?.let { " ($it)" } ?: "")) })
            }
        }
        Text("${vm.potHorizon.span}: ${vm.potHorizon.explain}", style = MaterialTheme.typography.labelSmall, color = C.muted)
    }
}

/** Kompakter Stand (Kurse, Marktfilter, Rückblick, Berichte); Einzelheiten zum Aufklappen. */
@Composable
private fun StatusCard(vm: MainViewModel) {
    val region = vm.potRegion
    val scan = vm.scans[region]
    val prog = vm.scanProgress[region]
    val err = vm.scanErrors[region]
    val rep = vm.reportStates[region]
    val s = vm.settings
    var more by rememberSaveable { mutableStateOf(false) }
    SectionCard(modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable { more = !more }) {
        if (prog != null) {
            Text("Lade Kurse von ${Universe.of(region).size} Nebenwerten … (${prog.first}/${prog.second})", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { if (prog.second == 0) 0f else prog.first.toFloat() / prog.second }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
        }
        if (err != null) {
            Text("⚠ $err", color = C.down, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = vm::refreshPotential) { Text("Erneut versuchen") }
        }
        if (scan != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${scan.candidates.size} von ${scan.requested} bewertet · Kurse ${Fmt.since(scan.createdAt)}",
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(if (more) "▲" else "Details ▼", style = MaterialTheme.typography.labelMedium, color = C.accent)
            }
            val below = scan.benchBelow.filterValues { it == true }.keys
            if (s.filterOn && below.isNotEmpty()) {
                Text("Marktfilter aktiv: ${below.joinToString { Benchmarks.name(it) }} unter der 200-Tage-Linie, Trendfaktoren gedämpft",
                    style = MaterialTheme.typography.labelMedium, color = C.warn)
            }
            val lb = scan.lookback[vm.potHorizon]
            if (lb != null) {
                Text("Rückblick: ${lb.verdict} (Rang-IC ${Fmt.signed(lb.meanIc, 2)}, t ${Fmt.signed(lb.t, 1)})",
                    style = MaterialTheme.typography.labelMedium, color = lookbackColor(lb))
            }
        }
        when {
            rep == null || rep.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Durchsuche aktuelle Berichte …", style = MaterialTheme.typography.labelMedium, color = C.muted)
            }
            rep.error != null && rep.mentions.isEmpty() -> Text("Berichte nicht abrufbar: ${rep.error}", style = MaterialTheme.typography.labelMedium, color = C.down)
            else -> Text("Berichte: ${rep.mentions.size} Werte in ${rep.headlines} Schlagzeilen (${de.tsi.app.core.Reports.DAYS} Tage) · ${Fmt.since(rep.fetchedAt)}",
                style = MaterialTheme.typography.labelMedium, color = C.muted)
        }
        if (vm.enriching == region) Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text("Lade Fundamentaldaten für die Vorauswahl …", style = MaterialTheme.typography.labelMedium, color = C.muted)
        }
        if (vm.potHorizon == Horizon.LONG && !s.useSec) {
            Text("Fundamentaldaten sind in den Stellschrauben ausgeschaltet: langfristig zählen nur Kursfaktoren.",
                style = MaterialTheme.typography.labelSmall, color = C.warn)
        }
        vm.potNote?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = C.warn) }
        if (more && scan != null) {
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = C.grid)
            Spacer(Modifier.height(8.dp))
            Text("Universum: ${region.universe} (Stand ${Universe.STAND})", style = MaterialTheme.typography.labelMedium, color = C.muted)
            if (scan.skipped > 0) Text("${scan.skipped} Werte ohne aktuelle Kurse oder mit weniger als 6 Monaten Historie übersprungen.",
                style = MaterialTheme.typography.labelSmall, color = C.muted)
            scan.benchBelow.forEach { (b, bl) ->
                val perf = scan.bench6m[b]
                Text("${Benchmarks.name(b)}: " + (perf?.let { Fmt.frac(it) + " in 6 Monaten, " } ?: "") +
                    when (bl) { true -> "unter der 200-Tage-Linie"; false -> "über der 200-Tage-Linie"; null -> "Trend unbekannt" },
                    style = MaterialTheme.typography.labelMedium, color = if (bl == true) C.warn else C.muted)
            }
            Spacer(Modifier.height(6.dp))
            LookbackLine(scan.lookback[vm.potHorizon], vm.potHorizon)
        }
    }
}

private fun lookbackColor(lb: Lookback) = when {
    lb.periods < 6 -> C.muted
    lb.t >= 2 && lb.meanIc > 0 -> C.up
    lb.t <= -2 && lb.meanIc < 0 -> C.down
    else -> C.muted
}

@Composable
private fun LookbackLine(lb: Lookback?, h: Horizon) {
    if (lb == null) {
        Text("Rückblick: mit den geladenen Kursen nicht berechenbar.", style = MaterialTheme.typography.labelMedium, color = C.muted)
        return
    }
    val col = lookbackColor(lb)
    Text("Rückblick ${h.label.lowercase()}es Profil (${Fmt.date(lb.start)}–${Fmt.date(lb.end)})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    Text(
        "${lb.periods} Stichtage, je ${lb.horizonDays} Handelstage voraus: Rang-IC ${Fmt.signed(lb.meanIc, 3)} (t ${Fmt.signed(lb.t, 1)}), " +
            "oberes minus unteres Fünftel ${Fmt.frac(lb.spread)} → ${lb.verdict}",
        style = MaterialTheme.typography.labelMedium, color = col,
    )
    Text(
        "Nur Kursfaktoren, heutige Indexmitglieder (Survivorship-Bias), kurze Historie. Ein Wert nahe 0 heißt: Die Rangfolge hätte zuletzt nicht geholfen.",
        style = MaterialTheme.typography.labelSmall, color = C.muted,
    )
}

/** Kurzer Text zu einem Faktor für die Kartenzeile. */
private fun driver(p: Part, e: UEntry): String = when (p.factor) {
    Factor.MOM -> "Momentum ${Fmt.frac(p.raw, 0)} (12 M)"
    Factor.HIGH -> if (p.raw >= 0.995) "am 52-Wochen-Hoch" else "${Fmt.num((1 - p.raw) * 100, 0)} % unter Jahreshoch"
    Factor.TREND -> "${Fmt.frac(p.raw, 0)} zur 200-Tage-Linie"
    Factor.LOWVOL -> "Schwankung ${Fmt.num(p.raw * 100, 0)} % p. a."
    Factor.RS -> "${Fmt.signed(p.raw * 100, 0)} %-Pkt. ggü. ${Benchmarks.name(e.bench)}"
    Factor.TSI -> "TSI ${Fmt.signed(p.raw, 0)}"
    Factor.QUALITY -> "Bruttogewinn/Bilanz ${Fmt.num(p.raw, 2)}"
    Factor.VALUE -> if (p.raw >= 0) "günstiger als Branchen-Richtwert" else "teurer als Branchen-Richtwert"
    Factor.NEWS -> ""
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PotCard(
    vm: MainViewModel, rank: Int, row: PotRow, horizon: Horizon, expanded: Boolean, loaded: Boolean,
    onToggle: () -> Unit, onAdd: () -> Unit, onOpen: () -> Unit,
) {
    val c = row.c
    val e = row.e
    val r = row.r
    val m = row.m
    val acc = recColor(r.rec)
    val uri = LocalUriHandler.current
    Card(
        colors = CardDefaults.cardColors(containerColor = C.card), shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onToggle),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text("$rank", style = MaterialTheme.typography.titleMedium, color = C.muted, fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(30.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOf(e.index, e.branche.ifBlank { e.sectorDe }, c.symbol).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall, color = C.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ScoreDial(r.score, 44.dp)
                    Text(Fmt.score(r.score), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = acc)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(Fmt.price(c.price, e.region.currency), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PerfText("1 M", c.perf1m); PerfText("6 M", c.perf6m); PerfText("1 J", c.perf1y)
                    }
                }
                if (c.spark.size >= 2) Sparkline(c.spark, if (c.spark.last() >= c.spark.first()) C.up else C.down,
                    Modifier.width(92.dp).height(34.dp), baseline = c.spark.first())
            }
            val (pos, neg) = Discovery.drivers(r)
            if (pos.isNotEmpty()) Text("▲ " + pos.joinToString(" · ") { driver(it, e) }, style = MaterialTheme.typography.labelMedium,
                color = C.up, modifier = Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (neg != null) Text("▼ " + driver(neg, e), style = MaterialTheme.typography.labelMedium, color = C.down, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (row.inWatch) Pill("In der Watchlist", C.up)
                if (m != null) {
                    val an = if (m.analyst > 0) " · ${m.analyst}× Analyst" + (if (m.up + m.down > 0) " ${m.up}↑ ${m.down}↓" else "") else ""
                    Pill("${m.count} ${if (m.count == 1) "Bericht" else "Berichte"}$an", C.accent)
                }
                if (!c.maxDay.isNaN() && c.maxDay >= 0.10) Pill("Kurssprung ${Fmt.frac(c.maxDay, 0)} an einem Tag", C.warn)
                if (!c.vol.isNaN() && c.vol >= 0.60) Pill("Schwankung ${Fmt.num(c.vol * 100, 0)} % p. a.", C.warn)
                if (c.shortHistory) Pill("Kurshistorie < 1 Jahr", C.muted)
                if (horizon == Horizon.LONG && !(c.fundamentals && c.hasFundamentals)) Pill("nur Kursdaten", C.muted, dot = false)
                if (horizon == Horizon.LONG && !c.pe.isNaN()) Pill("KGV ${Fmt.num(c.pe, 1)}", C.muted, dot = false)
            }
            if (expanded) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = C.grid)
                Spacer(Modifier.height(6.dp))
                Text("Faktoren (${horizon.label})", style = MaterialTheme.typography.labelLarge, color = C.muted)
                r.parts.filter { it.weight > 0 }.forEach { p ->
                    FactorRow(p)
                }
                Text("Vergleichsindex: ${Benchmarks.name(e.bench)} · Gewichte: " +
                    r.parts.filter { it.weight > 0 }.joinToString(", ") { "${it.factor.label.substringBefore(" (")} ${Fmt.num(it.weight, 2)}" },
                    style = MaterialTheme.typography.labelSmall, color = C.muted)
                if (m != null && m.reports.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("Berichte (${de.tsi.app.core.Reports.DAYS} Tage)", style = MaterialTheme.typography.labelLarge, color = C.muted)
                    m.reports.sortedByDescending { it.time }.take(6).forEach { rp -> ReportLine(rp) { runCatching { uri.openUri(rp.link) } } }
                    Text("Zuordnung per Namensabgleich; Fehltreffer sind möglich. ↑/↓ = grob erkannte Richtung einer Analystenstimme.",
                        style = MaterialTheme.typography.labelSmall, color = C.muted)
                }
                Spacer(Modifier.height(8.dp))
                IdsRow(vm, c.symbol, e.name)
                Spacer(Modifier.height(6.dp))
                if (!row.inWatch) {
                    Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) { Text("Zur Watchlist hinzufügen") }
                    Text("Dort gibt es die volle Analyse mit deinen Stellschrauben, Eckdaten, News und KI-Einschätzung.",
                        style = MaterialTheme.typography.labelSmall, color = C.muted, modifier = Modifier.padding(top = 4.dp))
                } else {
                    OutlinedButton(onClick = onOpen, enabled = loaded, modifier = Modifier.fillMaxWidth()) {
                        Text(if (loaded) "Analyse öffnen" else "Wird in der Watchlist geladen …")
                    }
                }
            }
        }
    }
}

@Composable
private fun PerfText(label: String, v: Double) {
    Text("$label ${Fmt.frac(v)}", style = MaterialTheme.typography.labelMedium,
        color = if (v.isNaN()) C.muted else if (v >= 0) C.up else C.down)
}

@Composable
private fun ReportLine(r: Report, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        val (sym, col) = when {
            r.analyst && r.dir > 0 -> "↑" to C.up
            r.analyst && r.dir < 0 -> "↓" to C.down
            r.analyst -> "•" to C.accent
            else -> "–" to C.muted
        }
        Text(sym, color = col, fontWeight = FontWeight.Bold, modifier = Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(r.title, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(listOf(r.publisher, Fmt.since(r.time)).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall, color = C.muted)
        }
    }
}

@Composable
private fun PinnedCard(list: List<PotRow>) {
    SectionCard(title = "Ausgeblendet: Kurs fast unbewegt", subtitle = "${list.size} Wert(e) mit weniger als 10 % Schwankung p. a.") {
        Text(
            "Bei Nebenwerten ist das fast immer ein laufendes Übernahme- oder Abfindungsangebot: Der Kurs klebt am Angebotspreis, " +
                "ein hoher Score wäre hier irreführend.",
            style = MaterialTheme.typography.bodySmall, color = C.muted,
        )
        Spacer(Modifier.height(6.dp))
        list.forEach { p ->
            Text("• ${p.e.name} (${p.c.symbol}): Schwankung ${Fmt.num(p.c.vol * 100, 1)} %, 1 J ${Fmt.frac(p.c.perf1y)}",
                style = MaterialTheme.typography.labelMedium, color = C.text)
        }
    }
}

@Composable
private fun MethodCard(region: Region, h: Horizon) {
    var open by rememberSaveable { mutableStateOf(false) }
    SectionCard {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Text("So entsteht die Liste – und ihre Grenzen", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(if (open) "▲" else "▼", color = C.muted)
        }
        if (open) {
            Spacer(Modifier.height(8.dp))
            Bullet("Universum: ${region.universe} (${Universe.of(region).size} Werte, Zusammensetzung Stand ${Universe.STAND}). Keine DAX- bzw. S&P-500-Werte. Kurse von Yahoo Finance (2 Jahre, täglich).")
            Bullet("Score: dieselben Faktoren wie in der Watchlist, aber feste Gewichte je Horizont. ${h.label}: ${h.explain} Vergleich jeweils mit dem eigenen Index (MDAX, SDAX bzw. S&P SmallCap 600).")
            Bullet("Langfristig werden für die 30 besten Werte nach Kursfaktoren Fundamentaldaten (Qualität, KGV ggü. Branche) nachgeladen; die übrigen Werte sind nur nach Kursen bewertet.")
            Bullet("Berichte: breite Google-News-Suchen der letzten ${de.tsi.app.core.Reports.DAYS} Tage (Nebenwerte, Analystenkommentare, Indexberichte), den Aktien per Namensabgleich zugeordnet. Automatisch erzeugte Fülltexte werden aussortiert, mehrdeutige Namen nur mit eindeutigem Zusatz gezählt.")
            Bullet("Viele Berichte bedeuten Aufmerksamkeit, nicht Rendite: Aufmerksamkeitsgetriebene Käufe drehen oft wieder (Barber & Odean 2008). Kursziel- und Einstufungsänderungen von Analysten sind aussagekräftiger (Womack 1996), werden aber rasch eingepreist.")
            Bullet("Momentum wirkt bei kleinen, wenig beachteten Werten stärker (Hong, Lim & Stein 2000), kann aber abrupt einbrechen (Daniel & Moskowitz 2016). Werte mit extremen Tagesgewinnen schnitten im Mittel schlechter ab (Bali, Cakici & Whitelaw 2011), daher der Hinweis „Kurssprung“.")
            Bullet("Nebenwerte schwanken stärker und sind weniger liquide (größere Geld-Brief-Spannen); Positionsgrößen entsprechend klein halten.")
            Bullet("Der Rückblick ist kein Beweis: nur rund ein Jahr, nur Kursfaktoren, heutige Indexmitglieder (Survivorship-Bias).")
            Bullet("Keine Anlageberatung. Ein hoher Score ist eine Rangfolge nach historischen Mustern, keine Kursprognose.")
        }
    }
}
