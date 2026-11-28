package de.tsi.app.core

import java.net.URLEncoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

data class NewsItem(val title: String, val publisher: String, val link: String, val time: Long, val source: String)

/** Google News RSS (deutschsprachige Schlagzeilen, ohne Schlüssel). */
object GoogleNews {
    private val itemRe = Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL)

    const val LOCALE_DE = "hl=de&gl=DE&ceid=DE:de"

    fun search(query: String, locale: String = LOCALE_DE): List<NewsItem> {
        val q = URLEncoder.encode(query, "UTF-8")
        val body = Net.get("https://news.google.com/rss/search?q=$q&$locale",
            mapOf("User-Agent" to Net.APP_UA, "Accept" to "application/rss+xml,application/xml,*/*"))
        return parseRss(body)
    }

    private fun tag(s: String, name: String): String? =
        Regex("<$name(?:\\s[^>]*)?>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL).find(s)?.groupValues?.get(1)
            ?.let { unescape(it.trim().removePrefix("<![CDATA[").removeSuffix("]]>")).trim() }

    fun unescape(s: String): String {
        var r = s.replace(Regex("&#x([0-9a-fA-F]+);")) { m -> m.groupValues[1].toInt(16).toChar().toString() }
        r = r.replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toInt().toChar().toString() }
        return r.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'").replace("&nbsp;", " ").replace("&amp;", "&")
    }

    fun parseRss(body: String): List<NewsItem> = itemRe.findAll(body).mapNotNull { m ->
        val it = m.groupValues[1]
        var title = tag(it, "title") ?: return@mapNotNull null
        val link = tag(it, "link") ?: return@mapNotNull null
        val publisher = tag(it, "source") ?: ""
        if (publisher.isNotBlank() && title.endsWith(" - $publisher")) title = title.removeSuffix(" - $publisher").trim()
        val time = tag(it, "pubDate")?.let { d ->
            runCatching { ZonedDateTime.parse(d, DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond() }.getOrNull()
        } ?: 0L
        NewsItem(title, publisher, link, time, "Google News")
    }.toList()
}

object News {
    private val suffixes = listOf(
        Regex("\\s*\\(.*\\)$"), Regex(",?\\s+Inc\\.?$", RegexOption.IGNORE_CASE), Regex("\\s+Corporation$", RegexOption.IGNORE_CASE),
        Regex("\\s+Corp\\.?$", RegexOption.IGNORE_CASE), Regex("\\s+Aktiengesellschaft$", RegexOption.IGNORE_CASE),
        Regex("\\s+&\\s*Co\\.?\\s*KGaA$", RegexOption.IGNORE_CASE), Regex("\\s+KGaA$", RegexOption.IGNORE_CASE),
        Regex("\\s+AG$"), Regex("\\s+SE$"), Regex("\\s+N\\.?V\\.?$"), Regex("\\s+plc$", RegexOption.IGNORE_CASE),
        Regex("\\s+S\\.A\\.?$"), Regex(",?\\s+Ltd\\.?$", RegexOption.IGNORE_CASE), Regex("\\s+Holdings?$", RegexOption.IGNORE_CASE),
        Regex("\\s+Group$", RegexOption.IGNORE_CASE), Regex("\\s+Co\\.?$", RegexOption.IGNORE_CASE),
        Regex("\\s+Class [A-C]$", RegexOption.IGNORE_CASE),
    )

    /** „Siemens Aktiengesellschaft“ → „Siemens“, „Alphabet Inc.“ → „Alphabet“. */
    fun queryName(name: String): String {
        var n = name.trim()
        while (true) {
            val before = n
            for (r in suffixes) n = n.replace(r, "").trim()
            if (n == before) break
        }
        return n.ifBlank { name }
    }

    private fun key(title: String) = title.lowercase().filter { it.isLetterOrDigit() }.take(60)

    /** Schlagzeilen aus Google News (deutsch) und Yahoo (englisch), zusammengeführt und nach Zeit sortiert. */
    fun forStock(symbol: String, name: String): List<NewsItem> {
        val errs = ArrayList<String>()
        val all = ArrayList<NewsItem>()
        try { all += GoogleNews.search("${queryName(name)} Aktie") } catch (e: Exception) { errs += "Google News: ${e.message}" }
        try { all += Yahoo.news(symbol) } catch (e: Exception) { errs += "Yahoo: ${e.message}" }
        if (all.isEmpty() && errs.isNotEmpty()) throw java.io.IOException(errs.joinToString(" · "))
        return all.distinctBy { key(it.title) }.sortedByDescending { it.time }.take(25)
    }
}
