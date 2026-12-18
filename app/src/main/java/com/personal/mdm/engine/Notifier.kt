package com.personal.mdm.engine

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.personal.mdm.R
import com.personal.mdm.data.DownloadItem
import com.personal.mdm.data.Fmt
import com.personal.mdm.data.Status
import com.personal.mdm.ui.MainActivity

object Notifier {
    const val CH_PROGRESS = "progress"
    const val CH_DONE = "done"
    const val SERVICE_ID = 1

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_PROGRESS, "Downloading", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Progress of running downloads"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_DONE, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A download completed or failed"
            }
        )
    }

    private fun canPost(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun progress(ctx: Context, items: List<DownloadItem>): Notification {
        val running = items.filter { it.status == Status.RUNNING }
        val queued = items.count { it.status == Status.QUEUED }
        val b = Notification.Builder(ctx, CH_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(ctx))
            .setCategory(Notification.CATEGORY_PROGRESS)
        val pauseAll = PendingIntent.getService(
            ctx, 1, Intent(ctx, DownloadService::class.java).setAction(DownloadService.ACTION_PAUSE_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        b.addAction(Notification.Action.Builder(null, "Pause all", pauseAll).build())
        if (running.isEmpty()) {
            val waiting = Engine.holdReason() ?: "Waiting"
            return b.setContentTitle("$waiting · $queued queued").setProgress(0, 0, true).build()
        }
        val speed = running.sumOf { it.speed }
        val done = running.sumOf { it.done }
        val total = running.sumOf { if (it.total > 0) it.total else 0 }
        val title = if (running.size == 1) running[0].fileName else "Downloading ${running.size} files"
        val known = running.all { it.total > 0 }
        var text = "${Fmt.bytes(done)}${if (known) " / " + Fmt.bytes(total) else ""} · ${Fmt.speed(speed)}"
        if (known && speed > 0) text += " · " + Fmt.eta((total - done) / speed) + " left"
        if (queued > 0) text += " · $queued queued"
        b.setContentTitle(title).setContentText(text)
        if (known && total > 0) b.setProgress(1000, (done * 1000 / total).toInt(), false) else b.setProgress(0, 0, true)
        return b.build()
    }

    fun done(ctx: Context, item: DownloadItem) {
        if (!canPost(ctx)) return
        val open = Storage.openIntent(item)?.let {
            PendingIntent.getActivity(ctx, item.id.toInt(), it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        } ?: openApp(ctx)
        val n = Notification.Builder(ctx, CH_DONE)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle("Download complete")
            .setContentText("${item.fileName} · ${Fmt.bytes(item.total)}")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(1000 + item.id.toInt(), n)
    }

    fun failed(ctx: Context, item: DownloadItem) {
        if (!canPost(ctx)) return
        val n = Notification.Builder(ctx, CH_DONE)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle("Download failed: ${item.fileName}")
            .setContentText(item.error ?: "")
            .setStyle(Notification.BigTextStyle().bigText(item.error ?: ""))
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(1000 + item.id.toInt(), n)
    }

    fun cancel(ctx: Context, id: Long) {
        ctx.getSystemService(NotificationManager::class.java).cancel(1000 + id.toInt())
    }
}
