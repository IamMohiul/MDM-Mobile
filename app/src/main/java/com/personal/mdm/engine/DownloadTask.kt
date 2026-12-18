package com.personal.mdm.engine

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.personal.mdm.data.DownloadItem
import com.personal.mdm.data.Seg
import com.personal.mdm.data.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Downloads one file. Same idea as the PC engine: the file is split into ranges fetched in parallel,
 * and a connection that finishes early takes half of the biggest range still left, so speed holds to the end.
 */
class DownloadTask(private val ctx: Context, private val id: Long) {
    private class Range(var start: Long, var end: Long, var pos: Long, var busy: Boolean = false) {
        val left: Long get() = end - pos + 1
    }

    private val ranges = mutableListOf<Range>()
    private val downloaded = AtomicLong()
    private val activeWorkers = AtomicInteger()
    private var total = -1L
    private lateinit var channel: FileChannel
    private var pfd: ParcelFileDescriptor? = null
    private val samples = ArrayDeque<Pair<Long, Long>>()

    suspend fun run() {
        val item = Store.get(id) ?: return
        val headers = ReqHeaders(item.userAgent, item.pageUrl, item.cookie)
        val p = Http.probe(item.url, headers)
        if (p.isPage) throw IOException("The link now opens a web page. Use \"Refresh link\" to catch the new download link.")

        total = p.total
        val sameFile = item.total <= 0 || p.total <= 0 || p.total == item.total || item.done == 0L
        if (!sameFile) throw IOException("The file on the server changed size (${item.total} → ${p.total}). Use \"Restart\".")
        val canResume = p.resumable && item.resumable && item.segments.isNotEmpty() && item.uri != null

        var uri = item.uri?.let(Uri::parse)
        var resume = canResume
        if (uri == null || !Storage.exists(ctx, uri)) {
            val created = Storage.create(ctx, item.fileName, item.category)
            uri = created.uri
            resume = false
            Store.update(id) { it.copy(uri = created.uri.toString(), fileName = created.name, dir = created.dir) }
        }
        pfd = try {
            ctx.contentResolver.openFileDescriptor(uri, if (resume) "rw" else "rwt")
        } catch (e: FileNotFoundException) {
            throw IOException("Could not open the file for writing")
        } ?: throw IOException("Could not open the file for writing")
        channel = FileOutputStream(pfd!!.fileDescriptor).channel

        Store.update(id) { it.copy(total = p.total, resumable = p.resumable, mime = p.mime ?: it.mime) }

        try {
            if (p.resumable && total > 0) {
                if (resume) item.segments.forEach { ranges += Range(it.start, it.end, it.pos) }
                else split(item.threads)
                try {
                    multi(p.finalUrl, headers, item.threads)
                } catch (e: RangeIgnored) {
                    Store.update(id) { it.copy(resumable = false) }
                    channel.truncate(0)
                    single(p.finalUrl, headers)
                }
            } else {
                channel.truncate(0)
                single(p.finalUrl, headers)
            }
            channel.force(false)
        } finally {
            report(final = true)
            runCatching { channel.close() }
            runCatching { pfd?.close() }
        }
        Storage.finish(ctx, uri)
    }

    private fun split(threads: Int) {
        ranges.clear()
        val n = if (total < 2L * 1024 * 1024) 1 else threads.coerceIn(1, 32)
        val size = total / n
        for (i in 0 until n) {
            val s = i * size
            val e = if (i == n - 1) total - 1 else (i + 1) * size - 1
            ranges += Range(s, e, s)
        }
    }

    /**
     * Connections are opened one at a time, each only after the previous one got data (like IDM/ADM).
     * Some servers ban an IP that opens many connections at once; others stop answering extra ones.
     * When a new connection is refused, MDM carries on with the ones that work and tries to add more later.
     */
    private suspend fun multi(url: String, h: ReqHeaders, threads: Int) = coroutineScope {
        downloaded.set(ranges.sumOf { it.pos - it.start })
        val ticker = launch { while (true) { delay(500); report(false) } }
        val workers = java.util.Collections.synchronizedList(mutableListOf<kotlinx.coroutines.Job>())
        val n = threads.coerceIn(1, 32)
        var refused = 0
        val ramp = launch {
            while (activeWorkers.get() < n || workers.isEmpty()) {
                if (workers.isNotEmpty() && synchronized(ranges) { ranges.none { it.pos <= it.end && (!it.busy || it.left >= MIN_SPLIT * 2) } }) break
                val connected = CompletableDeferred<Boolean>()
                val primary = workers.isEmpty()
                workers += launch(Dispatchers.IO) { worker(url, h, primary, connected) }
                val ok = withTimeoutOrNull(RAMP_WAIT) { connected.await() }
                if (ok == true) {
                    delay(RAMP_GAP)
                } else {
                    // The server didn't take one more connection: wait, then try again a few times.
                    if (++refused >= RAMP_TRIES) break
                    delay(10_000L * refused)
                }
            }
        }
        // Workers can be added while others finish: done when none is running and the ramp has
        // nothing left to add (or the file is complete).
        while (true) {
            val running = synchronized(workers) { workers.filter { it.isActive } }
            if (running.isEmpty()) {
                val workLeft = synchronized(ranges) { ranges.any { it.pos <= it.end } }
                if (!workLeft || !ramp.isActive) break
                delay(200)
                continue
            }
            running.joinAll()
        }
        ramp.cancel()
        ticker.cancel()
        if (ranges.any { it.pos <= it.end }) throw IOException("Connection lost before the file was complete")
    }

    private fun take(): Range? = synchronized(ranges) {
        ranges.firstOrNull { !it.busy && it.pos <= it.end }?.let { it.busy = true; return it }
        val big = ranges.filter { it.busy }.maxByOrNull { it.left } ?: return null
        if (big.left < MIN_SPLIT * 2) return null
        val mid = big.pos + big.left / 2
        val r = Range(mid, big.end, mid, busy = true)
        big.end = mid - 1
        ranges += r
        r
    }

    private suspend fun worker(url: String, h: ReqHeaders, primary: Boolean, connected: CompletableDeferred<Boolean>) {
        var failures = 0
        activeWorkers.incrementAndGet()
        try {
            while (true) {
                val r = take() ?: break
                try {
                    fetch(r, url, h) { connected.complete(true) }
                    failures = 0
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RangeIgnored) {
                    throw e
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    synchronized(ranges) { r.busy = false }
                    failures++
                    val others = activeWorkers.get() > 1
                    // An extra connection that never got through: the server doesn't want more. Run with fewer.
                    if (!primary && !connected.isCompleted && others) {
                        connected.complete(false)
                        break
                    }
                    if (e is HttpError && others && (e.code == 403 || e.code == 429 || e.code == 503)) break
                    if (e is HttpError && e.permanent && !others) throw e
                    if (failures > (if (others) 2 else MAX_RETRIES)) { if (others) break else throw e }
                    delay(min(1000L shl failures, 15_000L))
                }
            }
        } finally {
            connected.complete(false)
            activeWorkers.decrementAndGet()
        }
    }

    private suspend fun fetch(r: Range, url: String, h: ReqHeaders, onConnected: () -> Unit) {
        val from = synchronized(ranges) { r.pos }
        val to = synchronized(ranges) { r.end }
        if (from > to) return
        val (conn, _) = Http.connect(url, h, "bytes=$from-$to")
        val handle = currentCoroutineContext().job.invokeOnCompletion { conn.disconnect() }
        try {
            val code = conn.responseCode
            if (code == 200) throw RangeIgnored()
            if (code != 206) throw HttpError(code)
            val cr = conn.getHeaderField("Content-Range")
            val crStart = cr?.substringAfter("bytes", "")?.trim()?.substringBefore('-')?.toLongOrNull()
            if (crStart != null && crStart != from) throw RangeIgnored()
            onConnected()
            val input = conn.inputStream
            val buf = ByteArray(BUF)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buf)
                if (n < 0) break
                var len: Int
                var at: Long
                synchronized(ranges) {
                    len = min(n.toLong(), r.end - r.pos + 1).toInt()
                    at = r.pos
                }
                if (len <= 0) break
                writeFully(buf, len, at)
                synchronized(ranges) { r.pos += len }
                downloaded.addAndGet(len.toLong())
                RateLimiter.reserve(len).takeIf { it > 0 }?.let { delay(it) }
                if (len < n) break
                if (synchronized(ranges) { r.pos > r.end }) break
            }
            if (synchronized(ranges) { r.pos <= r.end }) throw IOException("Connection closed early")
        } finally {
            handle.dispose()
            conn.disconnect()
            synchronized(ranges) { r.busy = false }
        }
    }

    /** One plain connection, for servers without range support (cannot resume). */
    private suspend fun single(url: String, h: ReqHeaders) = coroutineScope {
        ranges.clear()
        downloaded.set(0)
        val ticker = launch { while (true) { delay(500); report(false) } }
        val (conn, _) = Http.connect(url, h, null)
        val handle = currentCoroutineContext().job.invokeOnCompletion { conn.disconnect() }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw HttpError(code)
            if (conn.contentLengthLong > 0) total = conn.contentLengthLong
            val input = conn.inputStream
            val buf = ByteArray(BUF)
            var pos = 0L
            while (isActive) {
                val n = input.read(buf)
                if (n < 0) break
                writeFully(buf, n, pos)
                pos += n
                downloaded.set(pos)
                RateLimiter.reserve(n).takeIf { it > 0 }?.let { delay(it) }
            }
            ensureActive()
            if (total > 0 && pos < total) throw IOException("Connection lost before the file was complete")
            total = pos
        } finally {
            handle.dispose()
            conn.disconnect()
            ticker.cancel()
        }
    }

    private fun writeFully(buf: ByteArray, len: Int, at: Long) {
        val bb = ByteBuffer.wrap(buf, 0, len)
        var p = at
        while (bb.hasRemaining()) p += channel.write(bb, p)
    }

    private fun report(final: Boolean) {
        val now = System.currentTimeMillis()
        val d = downloaded.get()
        samples.addLast(now to d)
        while (samples.size > 1 && now - samples.first().first > 4000) samples.removeFirst()
        val first = samples.first()
        val speed = if (final || now == first.first) 0 else (d - first.second) * 1000 / (now - first.first)
        val segs = synchronized(ranges) { ranges.map { Seg(it.start, it.end, it.pos) } }
        Store.update(id) { it: DownloadItem ->
            it.copy(done = d, total = if (total > 0) total else it.total, speed = speed, segments = segs)
        }
    }

    companion object {
        private const val BUF = 64 * 1024
        private const val MIN_SPLIT = 512L * 1024
        private const val MAX_RETRIES = 6
        private const val RAMP_WAIT = 15_000L
        private const val RAMP_GAP = 200L
        private const val RAMP_TRIES = 3
    }
}
