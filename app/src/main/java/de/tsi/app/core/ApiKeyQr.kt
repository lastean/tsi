package de.tsi.app.core

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Übertragung des Anthropic-API-Schlüssels per QR-Code. Der Code enthält nur den reinen Schlüssel,
 * damit auch QR-Codes aus anderen (Offline-)Werkzeugen funktionieren.
 */
object ApiKeyQr {
    /** Anthropic-Schlüssel: „sk-ant-“ gefolgt von Base64url-Zeichen. */
    private val keyRegex = Regex("sk-ant-[A-Za-z0-9_-]{20,}")

    /** Findet einen Schlüssel im gescannten Text (auch mit Leerzeichen, Zeilenumbrüchen oder Präfix). */
    fun extract(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return keyRegex.find(raw.replace(Regex("\\s"), ""))?.value
    }

    fun mask(key: String): String = if (key.length <= 12) "…" else key.take(7) + "…" + key.takeLast(4)

    /** QR-Matrix (true = dunkles Modul) inklusive 2 Module Ruhezone. */
    fun matrix(text: String): Array<BooleanArray> {
        val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2)
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        return Array(m.height) { y -> BooleanArray(m.width) { x -> m.get(x, y) } }
    }
}
