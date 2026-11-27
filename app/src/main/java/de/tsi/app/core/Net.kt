package de.tsi.app.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class HttpException(val code: Int, message: String) : IOException(message)

class Response(val code: Int, val headers: Map<String?, List<String>>, val body: String) {
    fun header(name: String): List<String> =
        headers.entries.filter { it.key?.equals(name, ignoreCase = true) == true }.flatMap { it.value }
}

object Net {
    const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
    const val APP_UA = "TSI-Trends/1.2 (Android; private non-commercial use)"

    fun message(code: Int) = when (code) {
        404 -> "Nicht gefunden (HTTP 404)"
        403 -> "Zugriff verweigert (HTTP 403)"
        429 -> "Zu viele Anfragen (HTTP 429)"
        else -> "Serverfehler (HTTP $code)"
    }

    /** Rohanfrage; liefert auch Fehlerantworten zurück (für Cookie-Abläufe). */
    fun request(url: String, headers: Map<String, String>, followRedirects: Boolean = true, readTimeoutMs: Int = 25_000): Response {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = readTimeoutMs
        conn.instanceFollowRedirects = followRedirects
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return Response(code, conn.headerFields ?: emptyMap(), body)
        } finally {
            conn.disconnect()
        }
    }

    fun get(url: String, headers: Map<String, String>, readTimeoutMs: Int = 25_000): String {
        val r = request(url, headers, readTimeoutMs = readTimeoutMs)
        if (r.code !in 200..299) throw HttpException(r.code, message(r.code))
        return r.body
    }
}
