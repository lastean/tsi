package de.tsi.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.tsi.app.core.BacktestResult
import kotlin.math.abs
import kotlin.math.max

@Composable
fun BacktestScreen(vm: MainViewModel, modifier: Modifier) {
    val r = vm.backtest
    val s = vm.settings
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionCard("Hätte der Score funktioniert?") {
                Text(
                    "An jedem Stichtag wird der Score nur aus damals bekannten Kursen berechnet und mit der Überrendite " +
                        "gegenüber dem Vergleichsindex in den folgenden ${s.horizonMonths} Monat(en) verglichen.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (r != null) {
                    Spacer(Modifier.height(6.dp))
                    Text("${r.stocks} Aktien · ${r.periods} Stichtage · ${r.obs} Beobachtungen · ${Fmt.month(r.start)} bis ${Fmt.month(r.end)}",
                        style = MaterialTheme.typography.labelMedium, color = C.muted)
                }
                if (vm.backtestBusy) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
        if (r == null) {
            item {
                SectionCard {
                    Text(
                        if (vm.backtestBusy || vm.refreshing) "Berechne …"
                        else "Zu wenig Daten: Es braucht mindestens eine Aktie mit mehr als 13 Monaten Kurshistorie und Daten des Vergleichsindex.",
                        color = C.muted,
                    )
                }
            }
            return@LazyColumn
        }
        item { Verdict(r) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KpiTile("Informationskoeffizient", Fmt.num(r.meanIc, 2), "t-Wert ${Fmt.num(r.icT, 1)} · ${r.icSeries.size} Stichtage",
                    color = signColor(r.meanIc), modifier = Modifier.weight(1f))
                KpiTile("Trefferquote", if (r.hitRate.isNaN()) "–" else Fmt.num(r.hitRate * 100, 0) + " %",
                    "Richtung richtig · n = ${r.hitN}", color = signColor(r.hitRate - 0.5), modifier = Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KpiTile("Top- minus Flop-Drittel", Fmt.frac(r.spreadMean), "je Periode · ${Fmt.frac(r.spreadAnn)} p. a.",
                    color = signColor(r.spreadMean), modifier = Modifier.weight(1f))
                KpiTile("Nur TSI zum Vergleich", Fmt.num(r.tsiMeanIc, 2), "IC des TSI allein · t ${Fmt.num(r.tsiIcT, 1)}",
                    color = signColor(r.tsiMeanIc), modifier = Modifier.weight(1f))
            }
        }
        item {
            SectionCard("Überrendite nach Score-Drittel", "Ø je ${r.horizonMonths}-Monats-Periode ggü. Index") {
                TercileBars(r.terciles)
                Spacer(Modifier.height(8.dp))
                InfoLine("Positiver Score (n = ${r.nPos})", Fmt.frac(r.avgPos, 2))
                InfoLine("Negativer Score (n = ${r.nNeg})", Fmt.frac(r.avgNeg, 2))
            }
        }
        if (r.spreadSeries.size >= 2) item {
            val cum = DoubleArray(r.spreadSeries.size).also { a ->
                var sum = 0.0
                r.spreadSeries.forEachIndexed { i, p -> sum += p.second; a[i] = sum * 100 }
            }
            ChartCard("Kumulierte Top-minus-Flop-Differenz (%-Pkt.)", r.spreadSeries.map { it.first }.toLongArray()) {
                LineChart(cum, signColor(cum.last()), Modifier.fillMaxWidth().height(140.dp), hLine = 0.0, fill = false)
            }
        }
        if (r.icSeries.isNotEmpty()) item {
            ChartCard("IC je Stichtag", r.icSeries.map { it.first }.toLongArray()) {
                BarChart(r.icSeries.map { it.second }.toDoubleArray(), Modifier.fillMaxWidth().height(110.dp))
            }
        }
        item {
            SectionCard("Wie ist das zu lesen?") {
                Bullet("Informationskoeffizient (IC): Rangkorrelation zwischen Score und späterer Überrendite je Stichtag. 0 = kein Zusammenhang; in der Fachliteratur gelten schon 0,02–0,05 als nützlich.")
                Bullet("t-Wert: Ab |t| ≥ 2 gilt ein Effekt üblicherweise als statistisch auffällig, bei vielen getesteten Varianten sollte er eher über 3 liegen (Harvey, Liu & Zhu 2016).")
                Bullet("Trefferquote: Anteil der Fälle mit Score ≥ +15 oder ≤ −15, in denen die Richtung der Überrendite stimmte. 50 % entspricht Zufall.")
            }
        }
        item {
            SectionCard("Grenzen dieses Backtests", container = C.warn.copy(alpha = 0.08f)) {
                Bullet("Survivorship-Bias: Getestet wird deine heutige Liste. Aktien, die du heute hältst, sind oft die Gewinner von gestern, das schönt die Ergebnisse.")
                Bullet("Kleine Stichprobe: wenige Aktien und Stichtage. Die Ergebnisse schwanken stark, wenn du Aktien hinzufügst oder entfernst.")
                Bullet("Ohne Transaktionskosten, Steuern und Dividenden; Fundamentaldaten (SEC) fließen nicht ein, weil keine historischen Stände vorliegen.")
                Bullet("Wer die Stellschrauben so lange dreht, bis der Backtest gut aussieht, optimiert auf Zufall (Overfitting).")
            }
        }
    }
}

private fun signColor(v: Double) = when {
    v.isNaN() -> C.muted
    v > 0 -> C.up
    v < 0 -> C.down
    else -> C.muted
}

@Composable
private fun Verdict(r: BacktestResult) {
    val (title, text, color) = when {
        r.icSeries.size < 12 -> Triple(
            "Zu wenig Daten für ein Urteil",
            "Nur ${r.icSeries.size} auswertbare Stichtage (mind. 4 Aktien je Stichtag nötig). Mehr Aktien oder 10 Jahre Historie helfen.",
            C.muted,
        )
        r.icT >= 2 -> Triple(
            "Positiver Zusammenhang",
            "In dieser Stichprobe lagen Aktien mit hohem Score im Mittel vorn (t = ${Fmt.num(r.icT, 1)}). Wegen Survivorship-Bias und kleiner Stichprobe ist das ein Hinweis, kein Beweis.",
            C.up,
        )
        r.icT <= -2 -> Triple(
            "Negativer Zusammenhang",
            "In dieser Stichprobe lag der Score systematisch daneben (t = ${Fmt.num(r.icT, 1)}). Für diese Liste und diesen Zeitraum war er kein guter Wegweiser.",
            C.down,
        )
        else -> Triple(
            "Kein belastbarer Zusammenhang",
            "|t| = ${Fmt.num(abs(r.icT), 1)} < 2: Das Ergebnis ist mit Zufall vereinbar. Das ist bei wenigen Aktien und Jahren der Normalfall.",
            C.warn,
        )
    }
    SectionCard(container = color.copy(alpha = 0.10f)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color)
        Spacer(Modifier.height(4.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
        if (!r.tsiMeanIc.isNaN() && !r.meanIc.isNaN()) {
            Spacer(Modifier.height(6.dp))
            Text(
                if (r.meanIc > r.tsiMeanIc) "Der Mehrfaktor-Score schnitt besser ab als der TSI allein (IC ${Fmt.num(r.meanIc, 2)} vs. ${Fmt.num(r.tsiMeanIc, 2)})."
                else "Der TSI allein schnitt nicht schlechter ab als der Mehrfaktor-Score (IC ${Fmt.num(r.tsiMeanIc, 2)} vs. ${Fmt.num(r.meanIc, 2)}).",
                style = MaterialTheme.typography.labelMedium, color = C.muted,
            )
        }
    }
}

@Composable
private fun TercileBars(t: DoubleArray) {
    val labels = listOf("Unteres Drittel", "Mittleres Drittel", "Oberes Drittel")
    val bound = max(t.filter { !it.isNaN() }.maxOfOrNull { abs(it) } ?: 0.0, 0.005)
    Row(Modifier.fillMaxWidth().height(130.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        t.forEachIndexed { i, v ->
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(Fmt.frac(v), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = signColor(v))
                Canvas(Modifier.weight(1f).fillMaxWidth(0.55f)) {
                    val mid = size.height / 2
                    drawLine(C.grid, Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
                    if (v.isNaN()) return@Canvas
                    val hgt = (v / bound * (mid - 2.dp.toPx())).toFloat()
                    drawRoundRect(
                        signColor(v), topLeft = Offset(0f, if (hgt >= 0) mid - hgt else mid),
                        size = Size(size.width, abs(hgt).coerceAtLeast(1f)), cornerRadius = CornerRadius(4.dp.toPx()),
                    )
                }
                Text(labels[i], style = MaterialTheme.typography.labelSmall, color = C.muted, textAlign = TextAlign.Center)
            }
        }
    }
}
