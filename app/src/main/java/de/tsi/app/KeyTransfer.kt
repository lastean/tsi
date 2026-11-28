package de.tsi.app

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import de.tsi.app.core.ApiKeyQr
import kotlinx.coroutines.delay

fun Context.findActivity(): FragmentActivity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is FragmentActivity) return c
        c = c.baseContext
    }
    return null
}

/** Übertragung des API-Schlüssels zwischen Geräten per QR-Code. */
object KeyTransfer {
    /** Öffnet den Scanner der Google Play-Dienste (die App selbst braucht keine Kamera-Berechtigung). */
    fun scan(context: Context, onResult: (String?) -> Unit, onError: (String) -> Unit) {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .enableAutoZoom()
            .build()
        GmsBarcodeScanning.getClient(context, options).startScan()
            .addOnSuccessListener { onResult(it.rawValue) }
            .addOnFailureListener { onError("Scanner nicht verfügbar: ${it.message ?: it.javaClass.simpleName}") }
    }

    /** Verlangt Fingerabdruck, Gesicht, PIN, Muster oder Passwort des Geräts. */
    fun authenticate(activity: FragmentActivity, onSuccess: () -> Unit, onError: (String) -> Unit) {
        val allowed = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(activity).canAuthenticate(allowed) != BiometricManager.BIOMETRIC_SUCCESS) {
            onError("Zum Anzeigen bitte zuerst eine Bildschirmsperre (PIN, Muster oder Fingerabdruck) einrichten.")
            return
        }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val cancelled = errorCode == BiometricPrompt.ERROR_USER_CANCELED || errorCode == BiometricPrompt.ERROR_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON
                if (!cancelled) onError(errString.toString())
            }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("API-Schlüssel als QR-Code anzeigen")
                .setSubtitle("Zur Sicherheit bitte entsperren")
                .setAllowedAuthenticators(allowed)
                .build()
        )
    }
}

/** Zeigt den Schlüssel als QR-Code: offline erzeugt, Bildschirmfotos gesperrt, schließt nach 60 s. */
@Composable
fun KeyQrDialog(key: String, onClose: () -> Unit) {
    var left by remember { mutableIntStateOf(60) }
    LaunchedEffect(key) {
        while (left > 0) { delay(1000); left-- }
        onClose()
    }
    val matrix = remember(key) { ApiKeyQr.matrix(key) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(shape = RoundedCornerShape(20.dp), color = Color.White) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Mit dem neuen Gerät scannen", color = Color.Black, fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium)
                Text("Stellschrauben → KI-Einschätzung → QR-Code scannen", color = Color.DarkGray,
                    style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Canvas(Modifier.size(260.dp)) {
                    val n = matrix.size
                    val cell = size.minDimension / n
                    for (y in 0 until n) for (x in 0 until n) {
                        if (matrix[y][x]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(ApiKeyQr.mask(key), color = Color.DarkGray, style = MaterialTheme.typography.labelMedium)
                Text("Schließt automatisch in $left s · Bildschirmfotos gesperrt · niemandem zeigen",
                    color = Color.Gray, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                TextButton(onClick = onClose) { Text("Schließen") }
            }
        }
    }
}
