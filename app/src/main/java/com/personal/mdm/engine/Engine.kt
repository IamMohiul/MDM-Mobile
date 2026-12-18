package com.personal.mdm.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.personal.mdm.data.DownloadItem
import com.personal.mdm.data.NewDownload
import com.personal.mdm.data.Status
import com.personal.mdm.data.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

/** Queue and scheduler: decides which downloads run, and starts/stops the background service. */
object Engine {
    private lateinit var app: Context
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<Long, Job>()

    fun init(ctx: Context) {
        app = ctx.applicationContext
        val cm = app.getSystemService(ConnectivityManager::class.java)
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                retryNetworkErrors()
                schedule()
            }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                schedule()
            }
        })
        // Charger plugged/unplugged and battery level, for "only while charging" and "pause below X%".
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (holdReason() != lastHold) schedule()
            }
        }, filter)
        Scheduler.reschedule(app)
    }

    @Volatile
    private var lastHold: String? = null

    /** Why downloads may not run right now (Wi-Fi only, charger, battery, scheduler), or null. */
    fun holdReason(): String? {
        if (!::app.isInitialized) return null
        val s = Store.settings.value
        if (s.wifiOnly) {
            val cm = app.getSystemService(ConnectivityManager::class.java)
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) return "Waiting for Wi-Fi"
        }
        if (s.onlyWhileCharging || s.minBattery > 0) {
            val b = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val plugged = (b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            if (s.onlyWhileCharging && !plugged) return "Waiting for charger"
            val level = app.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (s.minBattery > 0 && !plugged && level in 0..s.minBattery) return "Battery low ($level%)"
        }
        if (s.scheduleOn && !Scheduler.inWindow(s)) return "Scheduled for " + Scheduler.fmt(s.startMinute)
        return null
    }

    fun isRunning(id: Long) = jobs.containsKey(id)


    fun add(d: NewDownload, start: Boolean): Long {
        val id = Store.newId()
        Store.add(
            DownloadItem(
                id = id, url = d.url, pageUrl = d.pageUrl, userAgent = d.userAgent, cookie = d.cookie,
                fileName = d.fileName, mime = d.mime, category = d.category, total = d.total,
                resumable = d.resumable, threads = Store.settings.value.threads,
                status = if (start) Status.QUEUED else Status.PAUSED,
            )
        )
        if (start) schedule()
        return id
    }

    @Synchronized
    fun schedule() {
        if (!::app.isInitialized) return
        val hold = holdReason()
        lastHold = hold
        if (hold != null) {
            // Conditions no longer met: stop what runs, it continues by itself when they are met again.
            jobs.keys.forEach { id ->
                Store.update(id) { if (it.status == Status.RUNNING) it.copy(status = Status.QUEUED, speed = 0) else it }
                jobs[id]?.cancel()
            }
        } else {
            val max = Store.settings.value.maxParallel
            val free = max - jobs.size
            if (free > 0) {
                Store.items.value
                    .filter { it.status == Status.QUEUED && !jobs.containsKey(it.id) }
                    .sortedBy { it.createdAt }
                    .take(free)
                    .forEach { start(it.id) }
            }
        }
        DownloadService.sync(app)
    }

    private fun start(id: Long) {
        val old = jobs[id]
        Store.update(id) { it.copy(status = Status.RUNNING, error = null, speed = 0) }
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            old?.cancelAndJoin()
            try {
                DownloadTask(app, id).run()
                Store.update(id) {
                    it.copy(status = Status.DONE, speed = 0, done = if (it.total > 0) it.total else it.done,
                        finishedAt = System.currentTimeMillis(), segments = emptyList(), autoRetries = 0, error = null)
                }
                Store.get(id)?.let { Notifier.done(app, it) }
            } catch (e: CancellationException) {
                // Paused or deleted: the caller already set the status.
            } catch (e: Exception) {
                if (!currentCoroutineContext().isActive) return@launch
                val network = isNetworkError(e)
                Store.update(id) {
                    it.copy(status = Status.ERROR, speed = 0, error = message(e), retryable = network)
                }
                if (!network) Store.get(id)?.let { Notifier.failed(app, it) }
            } finally {
                jobs.remove(id, job)
                Store.writeNow()
                schedule()
            }
        }
        jobs[id] = job
        job.start()
    }

    fun pause(id: Long) {
        Store.update(id) { if (it.active) it.copy(status = Status.PAUSED, speed = 0) else it }
        jobs[id]?.cancel()
        schedule()
    }

    fun resume(id: Long) {
        Store.update(id) {
            if (it.status == Status.PAUSED || it.status == Status.ERROR) it.copy(status = Status.QUEUED, error = null, autoRetries = 0) else it
        }
        schedule()
    }

    fun pauseAll() = Store.items.value.filter { it.active }.forEach { pause(it.id) }

    fun resumeAll() = Store.items.value.filter { it.status == Status.PAUSED || it.status == Status.ERROR }.forEach { resume(it.id) }

    /** Starts again from zero (new file). */
    fun restart(id: Long) {
        val job = jobs[id]
        val wasDone = Store.get(id)?.status == Status.DONE
        Store.update(id) { it.copy(status = Status.PAUSED, speed = 0) }
        scope.launch {
            job?.cancelAndJoin()
            val item = Store.get(id) ?: return@launch
            // A finished file is kept; the new copy gets its own name.
            if (!wasDone) Storage.delete(app, item.uri)
            Store.update(id) {
                it.copy(uri = null, done = 0, segments = emptyList(), status = Status.QUEUED, error = null, finishedAt = 0, autoRetries = 0)
            }
            schedule()
        }
    }

    fun delete(id: Long, withFile: Boolean) {
        val job = jobs[id]
        val item = Store.get(id) ?: return
        Store.remove(id)
        scope.launch {
            job?.cancelAndJoin()
            // An unfinished file is always removed; a finished one only when asked.
            if (withFile || item.status != Status.DONE) Storage.delete(app, item.uri)
            Notifier.cancel(app, id)
            schedule()
        }
    }

    /**
     * Gives an expired download a fresh link (like IDM's "Refresh download address").
     * Returns null when accepted, or the reason it was refused.
     */
    fun refreshLink(id: Long, url: String, pageUrl: String?, userAgent: String?, cookie: String?): String? {
        val item = Store.get(id) ?: return "The download no longer exists"
        val p = try {
            Http.probe(url, ReqHeaders(userAgent, pageUrl, cookie))
        } catch (e: Exception) {
            return message(e)
        }
        if (p.isPage) return "That link opens a web page, not the file"
        if (item.total > 0 && p.total > 0 && p.total != item.total) {
            return "Different file: size is ${com.personal.mdm.data.Fmt.bytes(p.total)}, expected ${com.personal.mdm.data.Fmt.bytes(item.total)}"
        }
        val job = jobs[id]
        Store.update(id) {
            it.copy(url = url, pageUrl = pageUrl ?: it.pageUrl, userAgent = userAgent ?: it.userAgent, cookie = cookie ?: it.cookie,
                status = Status.PAUSED, error = null)
        }
        scope.launch {
            job?.cancelAndJoin()
            resume(id)
        }
        return null
    }

    private fun retryNetworkErrors() {
        Store.items.value.filter { it.status == Status.ERROR && it.retryable && it.autoRetries < 20 }.forEach { item ->
            Store.update(item.id) { it.copy(status = Status.QUEUED, autoRetries = it.autoRetries + 1) }
        }
    }

    private fun isNetworkError(e: Exception): Boolean = when (e) {
        is HttpError -> !e.permanent
        is UnknownHostException, is SocketTimeoutException -> true
        is java.io.IOException -> e.message?.let { m ->
            !m.contains("web page") && !m.contains("changed size") && !m.contains("Could not")
        } ?: true
        else -> false
    }

    fun message(e: Exception): String = when (e) {
        is UnknownHostException -> "No internet connection (cannot reach ${e.message})"
        is SocketTimeoutException -> "The server stopped responding"
        is java.net.ConnectException -> "Could not connect to the server"
        is javax.net.ssl.SSLException -> "Secure connection failed (${e.message})"
        is HttpError -> when (e.code) {
            403 -> "Access denied (HTTP 403). The link may have expired: use \"Refresh link\"."
            404 -> "File not found (HTTP 404). The link may have expired: use \"Refresh link\"."
            410 -> "The link has expired (HTTP 410). Use \"Refresh link\"."
            else -> e.message ?: "HTTP ${e.code}"
        }
        else -> e.message?.let { m ->
            if (m.contains("unexpected end of stream", true) || m.contains("connection reset", true))
                "The server closed the connection" else m
        } ?: e.javaClass.simpleName
    }
}
