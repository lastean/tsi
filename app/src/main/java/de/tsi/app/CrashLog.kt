package de.tsi.app

import android.app.Application
import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Schreibt unerwartete Abstürze in eine Datei, damit sie beim nächsten Start angezeigt werden können. */
object CrashLog {
    private fun file(c: Context) = File(c.filesDir, "crash.txt")

    fun install(app: Application) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { file(app).writeText(report(app, e)) }
            previous?.uncaughtException(thread, e)
        }
    }

    fun report(c: Context, e: Throwable): String = buildString {
        val version = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() ?: "?"
        appendLine("TSI Trends $version")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Zeit: " + SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.GERMANY).format(Date()))
        appendLine()
        append(e.stackTraceToString().take(15_000))
    }

    fun read(c: Context): String? = runCatching { file(c).takeIf { it.exists() }?.readText() }.getOrNull()

    fun clear(c: Context) {
        runCatching { file(c).delete() }
    }

    /** Setzt Zwischenspeicher und Stellschrauben zurück (die Watchlist bleibt erhalten). */
    fun resetData(c: Context) {
        c.getSharedPreferences("tsi_cache", Context.MODE_PRIVATE).edit().clear().apply()
        c.getSharedPreferences("tsi", Context.MODE_PRIVATE).edit().remove("settings").apply()
        runCatching { c.cacheDir.listFiles()?.forEach { it.delete() } }
    }
}

class TsiApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
