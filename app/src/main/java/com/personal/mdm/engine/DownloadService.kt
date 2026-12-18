package com.personal.mdm.engine

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import com.personal.mdm.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the process alive with a progress notification while anything is downloading or queued. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watching = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            Notifier.SERVICE_ID,
            Notifier.progress(this, Store.items.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        running = true
        if (intent?.action == ACTION_PAUSE_ALL) Engine.pauseAll()
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MDM:download").apply { acquire(6 * 60 * 60 * 1000L) }
        }
        if (!watching) {
            watching = true
            scope.launch {
                val nm = getSystemService(NotificationManager::class.java)
                while (true) {
                    val items = Store.items.value
                    val running = items.any { it.status == com.personal.mdm.data.Status.RUNNING }
                    if (items.none { it.active } || (!running && Engine.holdReason() != null)) {
                        stopSelf()
                        break
                    }
                    nm.notify(Notifier.SERVICE_ID, Notifier.progress(this@DownloadService, items))
                    delay(1000)
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 caps data-sync services at 6 hours a day; pause instead of being killed. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Engine.pauseAll()
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        runCatching { wakeLock?.release() }
        super.onDestroy()
    }

    companion object {
        const val ACTION_PAUSE_ALL = "com.personal.mdm.PAUSE_ALL"

        @Volatile
        var running = false
            private set

        fun sync(ctx: Context) {
            if (running) return
            if (Store.items.value.none { it.status == com.personal.mdm.data.Status.RUNNING }) return
            // Allowed while the app is on screen; from the background Android may refuse, and the
            // downloads then simply wait until MDM is opened again.
            runCatching { ctx.startForegroundService(Intent(ctx, DownloadService::class.java)) }
        }
    }
}
