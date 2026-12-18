package com.personal.mdm.browser

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Blocks requests to ad and tracker domains in the MDM browser (download sites are full of them).
 * A small built-in list works at once; the full StevenBlack hosts list (~150k domains) is
 * downloaded in the background and refreshed weekly.
 */
object AdBlock {
    private const val LIST_URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
    private const val MAX_AGE = 7L * 24 * 60 * 60 * 1000

    private val BUILTIN = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
        "google-analytics.com", "googletagservices.com", "amazon-adsystem.com", "adnxs.com", "criteo.com",
        "criteo.net", "pubmatic.com", "rubiconproject.com", "openx.net", "taboola.com", "outbrain.com",
        "revcontent.com", "mgid.com", "popads.net", "popcash.net", "propellerads.com", "propellerclick.com",
        "adsterra.com", "adsterratools.com", "highperformanceformat.com", "profitablecpmrate.com",
        "profitablegatecpm.com", "effectiveratecpm.com", "exoclick.com", "exdynsrv.com", "juicyads.com",
        "trafficjunky.net", "onclickads.net", "onclckmn.com", "adcash.com", "hilltopads.net", "a-ads.com",
        "admaven.com", "clickadu.com", "monetag.com", "bidvertiser.com", "yllix.com", "adform.net",
        "scorecardresearch.com", "moatads.com", "2mdn.net", "serving-sys.com", "zedo.com", "adskeeper.com",
        "adskeeper.co.uk", "richads.com", "pushame.com", "galaksion.com", "trafficstars.com", "tsyndicate.com",
        "realsrv.com", "a-mo.net", "adspyglass.com", "clickaine.com", "dolohen.com", "ad-maven.com",
    )

    @Volatile
    private var hosts: Set<String> = BUILTIN
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var file: File

    val domainCount: Int get() = hosts.size

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "adhosts.txt")
        scope.launch {
            if (file.exists()) load()
            if (!file.exists() || System.currentTimeMillis() - file.lastModified() > MAX_AGE) update()
        }
    }

    private fun load() {
        runCatching {
            val set = HashSet<String>(BUILTIN.size + 200_000)
            set += BUILTIN
            file.forEachLine { line ->
                // "0.0.0.0 example.com" lines; comments and localhost entries are skipped.
                if (line.startsWith("0.0.0.0 ")) {
                    val d = line.substring(8).substringBefore('#').trim()
                    if (d.isNotEmpty() && d != "0.0.0.0") set += d.lowercase()
                }
            }
            hosts = set
        }
    }

    private fun update() {
        runCatching {
            val c = URL(LIST_URL).openConnection() as HttpURLConnection
            c.connectTimeout = 20_000
            c.readTimeout = 60_000
            try {
                if (c.responseCode != 200) return
                val tmp = File(file.parentFile, "adhosts.tmp")
                c.inputStream.use { inp -> tmp.outputStream().use { inp.copyTo(it) } }
                if (tmp.length() > 100_000) {
                    tmp.renameTo(file)
                    load()
                } else tmp.delete()
            } finally {
                c.disconnect()
            }
        }
    }

    /** True when the host or any parent domain (ads.example.com → example.com) is listed. */
    fun isBlocked(host: String?): Boolean {
        var h = host?.lowercase() ?: return false
        val set = hosts
        while (true) {
            if (h in set) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
            if (!h.contains('.')) return false
        }
    }
}
