package de.tsi.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/**
 * Sprung zu Trade Republic. Trade Republic veröffentlicht keine Deeplinks für einzelne Aktien; daher:
 * 1. Instrument-Adresse der Web-App gezielt an die Trade-Republic-App geben (öffnet die Aktie, falls die App sie kennt),
 * 2. sonst die App starten (ISIN liegt in der Zwischenablage, in der Suche einfügen),
 * 3. ohne installierte App die Web-App im Browser öffnen (Anmeldung nötig).
 */
object TradeRepublic {
    const val PKG = "de.traderepublic.app"
    fun webUrl(isin: String) = "https://app.traderepublic.com/instrument/$isin"

    fun open(ctx: Context, isin: String) {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText("ISIN", isin))
        val direct = Intent(Intent.ACTION_VIEW, Uri.parse(webUrl(isin))).setPackage(PKG).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val msg = try {
            ctx.startActivity(direct)
            "Trade Republic geöffnet · ISIN $isin kopiert"
        } catch (e: ActivityNotFoundException) {
            val launch = ctx.packageManager.getLaunchIntentForPackage(PKG)
            if (launch != null) {
                ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "ISIN $isin kopiert – in Trade Republic in die Suche einfügen"
            } else try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webUrl(isin))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Trade Republic ist nicht installiert: Web-App im Browser geöffnet"
            } catch (e2: ActivityNotFoundException) {
                "Kein Browser gefunden · ISIN $isin kopiert"
            }
        }
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
    }

    fun copy(ctx: Context, label: String, value: String) {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(ctx, "$label $value kopiert", Toast.LENGTH_SHORT).show()
    }
}

/** ISIN/WKN (antippen = kopieren) und Knopf „In Trade Republic öffnen“. */
@Composable
fun IdsRow(vm: MainViewModel, symbol: String, name: String, modifier: Modifier = Modifier) {
    LaunchedEffect(symbol) { vm.loadIds(symbol, name) }
    val st = vm.ids[symbol]
    val ctx = LocalContext.current
    val ids = st?.ids
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            when {
                ids != null -> {
                    TextButton(onClick = { TradeRepublic.copy(ctx, "ISIN", ids.isin) }, contentPadding = PaddingValues(0.dp)) {
                        Text("ISIN ${ids.isin}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelLarge, color = C.text)
                    }
                    if (ids.wkn.isNotBlank()) Text("WKN ${ids.wkn}", fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelMedium, color = C.muted)
                }
                st == null || st.loading -> Text("ISIN/WKN werden gesucht …", style = MaterialTheme.typography.labelMedium, color = C.muted)
                st.error != null -> Text("ISIN nicht abrufbar: ${st.error}", style = MaterialTheme.typography.labelMedium, color = C.muted)
                else -> Text("Keine eindeutige ISIN gefunden", style = MaterialTheme.typography.labelMedium, color = C.muted)
            }
        }
        if (ids != null) {
            FilledTonalButton(onClick = { TradeRepublic.open(ctx, ids.isin) }) { Text("Trade Republic ↗") }
        }
    }
}
