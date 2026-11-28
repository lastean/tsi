package de.tsi.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.tsi.app.core.Benchmarks
import de.tsi.app.core.Factor
import de.tsi.app.core.Sectors
import de.tsi.app.core.Settings
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(vm: MainViewModel, modifier: Modifier) {
    val s = vm.settings
    fun upd(f: (Settings) -> Settings) = vm.updateSettings(f(vm.settings))
    var confirmReset by remember { mutableStateOf(false) }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionCard("Faktor-Gewichte", "0 = aus · 1 = normal · 2 = doppelt. Änderungen wirken sofort.") {
                Factor.entries.forEach { f ->
                    WeightRow(f, s.weight(f)) { w -> upd { it.withWeight(f, w) } }
                }
            }
        }
        item {
            SectionCard("Bewertung (KGV)", "Wie der Faktor „Bewertung“ rechnet") {
                SwitchRow("Gewinn normalisieren (für Zykliker)", "Ø Gewinn der letzten bis zu 4 Geschäftsjahre statt 12 Monate. Entschärft Zyklik-Fallen, lässt aber Wachstumswerte und Firmen mit Einmaleffekten teurer erscheinen.",
                    s.normalizeEps) { v -> upd { it.copy(normalizeEps = v) } }
                SwitchRow("Mit Branche vergleichen", "KGV gegen Branchen-Richtwert statt pauschal gegen KGV 20",
                    s.sectorRelative) { v -> upd { it.copy(sectorRelative = v) } }
                Spacer(Modifier.height(6.dp))
                Text("Richtwert-KGV je Branche (grobe, gerundete Näherungen an langfristige Durchschnitte):",
                    style = MaterialTheme.typography.labelSmall, color = C.muted)
                Text(Sectors.table.values.joinToString(" · ") { "${it.de} ${it.refPe?.let { pe -> Fmt.num(pe, 0) } ?: "–"}" },
                    style = MaterialTheme.typography.labelSmall, color = C.muted)
            }
        }
        item {
            SectionCard("Marktfilter", "Dämpft Trendfaktoren in Stressphasen") {
                SwitchRow("Marktfilter aktiv", "Index unter 200-Tage-Linie oder VIX über Schwelle", s.filterOn) { v -> upd { it.copy(filterOn = v) } }
                SliderRow("Dämpfung der Trendfaktoren", "× " + Fmt.num(s.damp, 2), s.damp.toFloat(), 0f..1f, 19, s.filterOn) { v ->
                    upd { it.copy(damp = (v * 20).roundToInt() / 20.0) }
                }
                SliderRow("VIX-Schwelle", Fmt.num(s.vixThreshold, 0), s.vixThreshold.toFloat(), 15f..45f, 29, s.filterOn) { v ->
                    upd { it.copy(vixThreshold = v.roundToInt().toDouble()) }
                }
            }
        }
        item {
            SectionCard("TSI-Parameter", "Standard nach Blau: 25 / 13 / 7") {
                SliderRow("Lange Glättung", "${s.tsiLong}", s.tsiLong.toFloat(), 10f..40f, 29) { v -> upd { it.copy(tsiLong = v.roundToInt()) } }
                SliderRow("Kurze Glättung", "${s.tsiShort}", s.tsiShort.toFloat(), 5f..25f, 19) { v -> upd { it.copy(tsiShort = v.roundToInt()) } }
                SliderRow("Signallinie", "${s.tsiSignal}", s.tsiSignal.toFloat(), 3f..15f, 11) { v -> upd { it.copy(tsiSignal = v.roundToInt()) } }
            }
        }
        item {
            SectionCard("Backtest & Historie") {
                ChipRow("Prognosehorizont", listOf(1, 3, 6).map { it to "$it M" }, s.horizonMonths) { v -> upd { it.copy(horizonMonths = v) } }
                Spacer(Modifier.height(8.dp))
                ChipRow("Kurshistorie laden", listOf(5, 10).map { it to "$it Jahre" }, s.historyYears) { v -> upd { it.copy(historyYears = v) } }
                Text("10 Jahre ergeben einen aussagekräftigeren Backtest, laden aber etwa doppelt so viele Daten.",
                    style = MaterialTheme.typography.labelSmall, color = C.muted)
            }
        }
        item {
            SectionCard("Vergleichsindex", "Für relative Stärke, Marktfilter und Backtest") {
                ChipRow(null, Benchmarks.choices.map { it to if (it == Benchmarks.AUTO) "Automatisch" else Benchmarks.name(it) }, s.benchmark) { v ->
                    upd { it.copy(benchmark = v) }
                }
                Text("Automatisch: deutsche Aktien → DAX, Euroraum → Euro Stoxx 50, USA und Sonstige → S&P 500.",
                    style = MaterialTheme.typography.labelSmall, color = C.muted)
            }
        }
        item {
            SectionCard("Datenquellen") {
                SwitchRow("Fundamentaldaten (Qualität, Bewertung)", "Yahoo Finance; für US-Aktien optional SEC EDGAR", s.useSec) { v -> upd { it.copy(useSec = v) } }
                ContactField(s.secContact, s.useSec) { c -> upd { it.copy(secContact = c) } }
                Spacer(Modifier.height(4.dp))
                SwitchRow("Nachrichten", "Schlagzeilen von Google News (deutsch) und Yahoo (englisch). Dabei wird der Firmenname an diese Dienste gesendet.",
                    s.newsOn) { v -> upd { it.copy(newsOn = v) } }
                SwitchRow("Termine", "Quartalszahlen und Dividendentermine von Yahoo; sonst geschätzte Zeitfenster",
                    s.calendarOn) { v -> upd { it.copy(calendarOn = v) } }
                SwitchRow("Makrodaten (VIX, Zinsstruktur)", "CBOE, US-Finanzministerium, FRED, Yahoo", s.useFred) { v -> upd { it.copy(useFred = v) } }
                Text("Kurse: Yahoo Finance (inoffizielle Schnittstelle, mehrere Abrufwege). VIX und Zinsstruktur haben Ersatzquellen, die automatisch greifen.", style = MaterialTheme.typography.labelSmall, color = C.muted)
            }
        }
        item {
            SectionCard("KI-Einschätzung", "Claude (Anthropic) wertet Schlagzeilen, Kennzahlen und Termine aus") {
                ApiKeyField(vm)
                Spacer(Modifier.height(8.dp))
                ChipRow("Modell", de.tsi.app.core.NewsRadar.models.entries.map { it.key to it.value + if (it.key == de.tsi.app.core.NewsRadar.MODEL_OPUS) " (Standard)" else "" },
                    s.radarModel) { v -> upd { it.copy(radarModel = v) } }
                Text("Claude Opus 5.5: genauer, grob 2–5 Cent je Aktie. Claude Haiku 5.5: rund 40-mal günstiger, bei feinen Abwägungen schwächer. " +
                    "Listenpreise 11/2026, ohne Gewähr.", style = MaterialTheme.typography.labelSmall, color = C.muted)
                Spacer(Modifier.height(6.dp))
                Text("Gesendet werden Schlagzeilen, Kennzahlen, Termine und der Firmenname, keine persönlichen Daten. " +
                    "In den Score fließt nur die Nachrichtenlage ein, und nur wenn du oben das Gewicht „Nachrichtenlage“ über 0 stellst.",
                    style = MaterialTheme.typography.labelSmall, color = C.muted)
            }
        }
        item {
            OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.fillMaxWidth()) { Text("Alle Stellschrauben zurücksetzen") }
        }
        item {
            Text("TSI Trends 1.6 · Score und Backtest dienen der Information und sind keine Anlageberatung.",
                style = MaterialTheme.typography.labelSmall, color = C.muted)
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Zurücksetzen?") },
            text = { Text("Alle Gewichte und Parameter auf die Standardwerte setzen?") },
            confirmButton = { TextButton(onClick = { vm.resetSettings(); confirmReset = false }) { Text("Zurücksetzen") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Abbrechen") } },
            containerColor = C.cardHi,
        )
    }
}

@Composable
private fun WeightRow(f: Factor, w: Double, onChange: (Double) -> Unit) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(f.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(f.short, style = MaterialTheme.typography.labelSmall, color = C.muted)
            }
            Text(if (w == 0.0) "aus" else Fmt.num(w, 2), style = MaterialTheme.typography.labelLarge,
                color = if (w == 0.0) C.muted else C.accent, fontWeight = FontWeight.Bold)
        }
        Slider(value = w.toFloat(), onValueChange = { onChange((it * 4).roundToInt() / 4.0) }, valueRange = 0f..2f, steps = 7)
        Text(f.explain, style = MaterialTheme.typography.labelSmall, color = C.muted)
    }
}

@Composable
private fun SliderRow(
    title: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, steps: Int,
    enabled: Boolean = true, onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), color = if (enabled) C.text else C.muted)
            Text(value, style = MaterialTheme.typography.labelLarge, color = if (enabled) C.accent else C.muted, fontWeight = FontWeight.Bold)
        }
        Slider(value = v, onValueChange = onChange, valueRange = range, steps = steps, enabled = enabled)
    }
}

@Composable
private fun SwitchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = C.muted)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun <T> ChipRow(title: String?, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    if (title != null) Text(title, style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (v, label) -> FilterChip(selected = v == selected, onClick = { onSelect(v) }, label = { Text(label) }) }
    }
}

@Composable
private fun ApiKeyField(vm: MainViewModel) {
    var text by remember { mutableStateOf("") }
    var scanned by remember { mutableStateOf<String?>(null) }
    var qrKey by remember { mutableStateOf<String?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var showIphoneGuide by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val hint = vm.apiKeyHint
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(if (hint == null) "Kein API-Schlüssel gespeichert" else "Schlüssel gespeichert (verschlüsselt, endet auf …$hint)",
            style = MaterialTheme.typography.bodyMedium, color = if (hint == null) C.muted else C.up)
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = {
            msg = null
            KeyTransfer.scan(ctx, { raw ->
                val k = de.tsi.app.core.ApiKeyQr.extract(raw)
                if (k == null) msg = "Im QR-Code wurde kein gültiger Anthropic-Schlüssel (sk-ant-…) gefunden." else scanned = k
            }, { msg = it })
        }, modifier = Modifier.fillMaxWidth()) { Text("QR-Code scannen") }
        TextButton(onClick = { showIphoneGuide = !showIphoneGuide }) {
            Text(if (showIphoneGuide) "Anleitung ausblenden" else "Anleitung: QR-Code sicher auf dem iPhone erstellen")
        }
        if (showIphoneGuide) IphoneGuide()
        if (hint != null) {
            OutlinedButton(onClick = {
                msg = null
                val act = ctx.findActivity()
                if (act == null) msg = "Anzeige nicht möglich."
                else KeyTransfer.authenticate(act, { qrKey = vm.revealApiKey() ?: run { msg = "Schlüssel nicht lesbar."; null } }, { msg = it })
            }, modifier = Modifier.fillMaxWidth()) { Text("Als QR-Code für ein weiteres Gerät anzeigen") }
        }
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = text, onValueChange = { text = it.trim() }, singleLine = true,
            label = { Text("Anthropic-API-Schlüssel") },
            placeholder = { Text("sk-ant-…") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.saveApiKey(text); text = ""; msg = "Schlüssel gespeichert." }, enabled = text.length >= 10) { Text("Schlüssel speichern") }
            if (hint != null) TextButton(onClick = { vm.clearApiKey(); msg = "Schlüssel gelöscht." }) { Text("Löschen", color = C.down) }
        }
        msg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = C.warn) }
        Text("Einen Schlüssel erstellst du unter console.anthropic.com. Er wird im Android-Keystore verschlüsselt und nur an api.anthropic.com gesendet.",
            style = MaterialTheme.typography.labelSmall, color = C.muted)
        Text("QR-Code am PC nur offline erzeugen, z. B. „qrencode -t ansiutf8 'sk-ant-…'“ (Linux/macOS). " +
            "Keine Online-QR-Generatoren oder QR-Apps verwenden: Sie bekämen deinen Schlüssel zu sehen.",
            style = MaterialTheme.typography.labelSmall, color = C.muted)
    }
    scanned?.let { k ->
        AlertDialog(
            onDismissRequest = { scanned = null },
            title = { Text("Schlüssel übernehmen?") },
            text = { Text("Gefunden: ${de.tsi.app.core.ApiKeyQr.mask(k)}" + if (hint != null) "\nDer bisherige Schlüssel (…$hint) wird ersetzt." else "") },
            confirmButton = { TextButton(onClick = { vm.saveApiKey(k); scanned = null; msg = "Schlüssel aus dem QR-Code gespeichert." }) { Text("Übernehmen") } },
            dismissButton = { TextButton(onClick = { scanned = null }) { Text("Abbrechen") } },
            containerColor = C.cardHi,
        )
    }
    qrKey?.let { KeyQrDialog(it) { qrKey = null } }
}

/** Offline-Erstellung des QR-Codes mit der Apple-App „Kurzbefehle“ (Schlüssel wird nicht im Kurzbefehl gespeichert). */
@Composable
private fun IphoneGuide() {
    Card(colors = CardDefaults.cardColors(containerColor = C.cardHi), modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Einmalig: Kurzbefehl anlegen", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text("1. App „Kurzbefehle“ öffnen → ＋\n2. Aktion „Zwischenablage abrufen“ hinzufügen\n3. Aktion „QR-Code generieren“ hinzufügen\n4. Aktion „Schnellansicht“ hinzufügen\n5. Namen vergeben, z. B. „Schlüssel-QR“ → Fertig",
                style = MaterialTheme.typography.bodySmall)
            Text("Übertragen", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text("1. Schlüssel auf console.anthropic.com anlegen und „Copy“ tippen\n2. Kurzbefehl starten, „Einfügen erlauben“\n3. Hier auf „QR-Code scannen“ tippen und das iPhone scannen\n4. Schnellansicht schließen und auf dem iPhone ein harmloses Wort kopieren, damit der Schlüssel aus der Zwischenablage verschwindet",
                style = MaterialTheme.typography.bodySmall)
            Text("Sicherheit: Der Schlüssel wird nicht im Kurzbefehl gespeichert und nicht über das Internet verarbeitet. " +
                "Kein Bildschirmfoto machen (Fotos/iCloud). Ist ein Mac mit derselben Apple-ID in der Nähe, kann die universelle Zwischenablage den Schlüssel kurz dorthin übertragen.",
                style = MaterialTheme.typography.labelSmall, color = C.muted)
        }
    }
}

@Composable
private fun ContactField(current: String, enabled: Boolean, onSave: (String) -> Unit) {
    var text by remember(current) { mutableStateOf(current) }
    Column(Modifier.padding(vertical = 4.dp)) {
        OutlinedTextField(
            value = text, onValueChange = { text = it }, enabled = enabled, singleLine = true,
            label = { Text("Kontakt-E-Mail für die SEC (optional)") },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Nur nötig, wenn Yahoo für eine US-Aktie keine Fundamentaldaten liefert: Die SEC lehnt Anfragen ohne Kontaktadresse ab (HTTP 403). Die Adresse geht ausschließlich an sec.gov und bleibt auf diesem Gerät.",
                style = MaterialTheme.typography.labelSmall, color = C.muted, modifier = Modifier.weight(1f))
            TextButton(onClick = { onSave(text.trim()) }, enabled = enabled && text.trim() != current) { Text("Speichern") }
        }
    }
}
