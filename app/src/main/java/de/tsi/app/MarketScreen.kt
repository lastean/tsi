package de.tsi.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.tsi.app.core.BenchView
import de.tsi.app.core.MarketView

@Composable
fun MarketScreen(vm: MainViewModel, modifier: Modifier) {
    val m = vm.market
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (m == null) {
            item {
                Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Lade Marktdaten …", color = C.muted)
                }
            }
            return@LazyColumn
        }
        item { RegimeCard(m) }
        items(m.benches, key = { it.symbol }) { BenchCard(it, m) }
        item { VixCard(m) }
        item { CurveCard(m) }
        item {
            Text("Quellen: Yahoo Finance bzw. Stooq (Indizes); CBOE, ersatzweise FRED oder Yahoo (VIX); US-Finanzministerium, ersatzweise FRED oder Yahoo (Zinsstruktur).",
                style = MaterialTheme.typography.labelSmall, color = C.muted)
        }
    }
}

@Composable
private fun RegimeCard(m: MarketView) {
    val stressed = m.benches.filter { m.stressFor(it) }
    val color = if (stressed.isEmpty()) C.up else C.warn
    SectionCard(container = color.copy(alpha = 0.10f)) {
        Text(
            when {
                !m.filterOn -> "Marktfilter ausgeschaltet"
                stressed.isEmpty() -> "Normales Marktumfeld"
                else -> "Stressphase erkannt"
            },
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            when {
                !m.filterOn -> "Der Score berücksichtigt das Marktumfeld nicht. Einschalten unter Einstellungen → Marktfilter."
                stressed.isEmpty() -> "Alle Vergleichsindizes liegen über ihrer 200-Tage-Linie und der VIX ist unter ${Fmt.num(m.vixThreshold, 0)}. Trendfaktoren zählen voll."
                else -> "Betroffen: ${stressed.joinToString { it.name }}. Trendfaktoren dieser Aktien werden mit × ${Fmt.num(m.damp, 2)} gewichtet, " +
                    "weil Momentum in solchen Phasen besonders oft scheitert."
            },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun BenchCard(b: BenchView, m: MarketView) {
    val up = b.below == false
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(b.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(b.symbol, style = MaterialTheme.typography.labelSmall, color = C.muted)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.num(b.series.last(), 0), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(Fmt.frac(b.change1d, 2) + " heute", style = MaterialTheme.typography.labelSmall,
                    color = if (b.change1d >= 0) C.up else C.down)
            }
        }
        Spacer(Modifier.height(8.dp))
        LineChart(b.series.values, if (up) C.up else C.down, Modifier.fillMaxWidth().height(110.dp), overlay = b.sma)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(if (b.below == null) "Trend unbekannt" else if (up) "Über 200-Tage-Linie" else "Unter 200-Tage-Linie",
                if (b.below == null) C.muted else if (up) C.up else C.down)
            Text(Fmt.frac(b.vsSma) + " Abstand", style = MaterialTheme.typography.labelSmall, color = C.muted)
        }
        if (m.stressFor(b)) {
            Spacer(Modifier.height(6.dp))
            Text("Marktfilter aktiv für Aktien mit diesem Vergleichsindex", style = MaterialTheme.typography.labelSmall, color = C.warn)
        }
    }
}

@Composable
private fun VixCard(m: MarketView) {
    SectionCard("VIX – Volatilitätsindex", "Erwartete Schwankung des S&P 500 (30 Tage)") {
        val v = m.vix
        if (v == null || v.size < 2) {
            Text("Keine Daten: Makrodaten sind ausgeschaltet oder die Quelle ist nicht erreichbar.", style = MaterialTheme.typography.bodySmall, color = C.muted)
        } else {
        val now = m.vixNow
        val (label, col) = when {
            now < 15 -> "ruhig" to C.up
            now < 25 -> "normal" to C.accent
            now < 35 -> "erhöht" to C.warn
            else -> "Stress" to C.down
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Fmt.num(now, 1), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = col)
            Spacer(Modifier.width(10.dp))
            Pill(label, col)
            Spacer(Modifier.weight(1f))
            Text("Stand ${Fmt.date(v.times.last())}", style = MaterialTheme.typography.labelSmall, color = C.muted)
        }
        Spacer(Modifier.height(8.dp))
        LineChart(v.values, col, Modifier.fillMaxWidth().height(110.dp), hLine = m.vixThreshold, hLineColor = C.warn)
        Text("Gestrichelt: Schwelle des Marktfilters (${Fmt.num(m.vixThreshold, 0)})", style = MaterialTheme.typography.labelSmall, color = C.muted)
        }
    }
}

@Composable
private fun CurveCard(m: MarketView) {
    SectionCard("Zinsstruktur USA", "Rendite lang minus kurz laufender Staatsanleihen" + if (m.curveLabel.isNotBlank()) " · ${m.curveLabel}" else "") {
        val c = m.curve
        if (c == null || c.size < 2) {
            Text("Keine Daten: Makrodaten sind ausgeschaltet oder die Quelle ist nicht erreichbar.", style = MaterialTheme.typography.bodySmall, color = C.muted)
        } else {
        val now = m.curveNow
        val inverted = now < 0
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Fmt.signed(now, 2) + " %-Pkt.", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = if (inverted) C.down else C.up)
            Spacer(Modifier.width(10.dp))
            Pill(if (inverted) "invertiert" else "normal", if (inverted) C.down else C.up)
        }
        Spacer(Modifier.height(8.dp))
        LineChart(c.values, if (inverted) C.down else C.accent, Modifier.fillMaxWidth().height(100.dp), hLine = 0.0, fill = false)
        Spacer(Modifier.height(6.dp))
        Text(
            "Nur zur Information, fließt nicht in den Score ein: Eine inverse Zinskurve ging US-Rezessionen oft voraus, " +
                "aber mit langer und stark schwankender Verzögerung. Für Aktien-Timing ist sie kaum geeignet.",
            style = MaterialTheme.typography.labelSmall, color = C.muted,
        )
        }
    }
}
