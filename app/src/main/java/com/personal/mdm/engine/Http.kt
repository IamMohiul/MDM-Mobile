package com.personal.mdm.engine

import android.webkit.CookieManager
import com.personal.mdm.data.Names
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Request context sent with every connection: same browser identity the link was found with. */
data class ReqHeaders(val userAgent: String?, val referer: String?, val cookie: String?)

class HttpError(val code: Int) : IOException("Server answered HTTP $code") {
    /** 4xx (except timeouts/rate limits) will not fix itself by retrying. */
    val permanent: Boolean get() = code in 400..499 && code != 408 && code != 429
}

class RangeIgnored : IOException("Server ignored the byte range")

data class ProbeResult(
    val finalUrl: String,
    val total: Long,
    val resumable: Boolean,
    val mime: String?,
    val fileName: String,
    val isPage: Boolean,
)

object Http {
    /** Sent when a server refuses browser user agents (e.g. some file mirrors). */
    const val MANAGER_UA = "AndroidDownloadManager/14 (Linux; U; Android 14) MDM/1.0"

    @Volatile
    var defaultUserAgent: String =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private fun cookiesFor(url: String, extra: String?): String? {
        val live = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
        return when {
            live.isNullOrBlank() -> extra?.takeIf { it.isNotBlank() }
            extra.isNullOrBlank() -> live
            else -> {
                // Live cookies win; captured ones fill in names the cookie jar no longer has.
                val names = live.split(';').map { it.substringBefore('=').trim() }.toSet()
                val missing = extra.split(';').map { it.trim() }.filter { it.isNotEmpty() && it.substringBefore('=').trim() !in names }
                (listOf(live) + missing).joinToString("; ")
            }
        }
    }

    /** Opens a GET, following redirects by hand (also https→http and cross-host) and keeping cookies set on the way. */
    fun connect(url: String, h: ReqHeaders, range: String?): Pair<HttpURLConnection, String> {
        var current = url
        for (i in 0 until 12) {
            val c = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", h.userAgent ?: defaultUserAgent)
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Accept-Language", Locale.getDefault().toLanguageTag() + ",en;q=0.8")
                h.referer?.takeIf { it.startsWith("http") }?.let { setRequestProperty("Referer", it) }
                cookiesFor(current, h.cookie)?.let { setRequestProperty("Cookie", it) }
                range?.let { setRequestProperty("Range", it) }
            }
            val code = c.responseCode
            c.headerFields["Set-Cookie"]?.forEach { v ->
                runCatching { CookieManager.getInstance().setCookie(current, v) }
            }
            if (code in 300..399 && code != 304) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrBlank()) throw IOException("Redirect without a target")
                current = URL(URL(current), loc).toString()
                continue
            }
            return c to current
        }
        throw IOException("Too many redirects")
    }

    /** Looks at what a link really is: file or web page, size, name, and whether it can be split/resumed. */
    fun probe(url: String, h: ReqHeaders): ProbeResult {
        val (c, finalUrl) = connect(url, h, "bytes=0-")
        try {
            val code = c.responseCode
            if (code >= 400) throw HttpError(code)
            val mime = c.contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
            val cd = c.getHeaderField("Content-Disposition")
            val attachment = cd?.contains("attachment", true) == true || Names.fromDisposition(cd) != null
            val resumable = code == 206
            val total = if (resumable) {
                c.getHeaderField("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: -1
            } else c.contentLengthLong
            val isPage = !attachment && (mime == "text/html" || mime == "application/xhtml+xml")
            return ProbeResult(finalUrl, total, resumable && total > 0, mime, Names.guess(finalUrl, cd, mime), isPage)
        } finally {
            c.disconnect()
        }
    }
}
