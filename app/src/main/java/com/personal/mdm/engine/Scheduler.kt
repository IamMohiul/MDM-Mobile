package com.personal.mdm.engine

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.personal.mdm.data.Settings
import com.personal.mdm.data.Status
import com.personal.mdm.data.Store
import java.util.Calendar
import java.util.Locale

/**
 * Scheduler (like ADM's): downloads only run between the start and stop time.
 * An alarm wakes MDM at each boundary; the engine itself decides what runs ([Engine.holdReason]).
 */
object Scheduler {
    fun inWindow(s: Settings, now: Calendar = Calendar.getInstance()): Boolean {
        val m = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        return if (s.startMinute <= s.stopMinute) m >= s.startMinute && m < s.stopMinute
        else m >= s.startMinute || m < s.stopMinute // e.g. 23:00 → 07:00
    }

    fun fmt(minute: Int): String = String.format(Locale.US, "%02d:%02d", minute / 60, minute % 60)

    /** Sets the alarm for the next start or stop time (or cancels it when the scheduler is off). */
    fun reschedule(ctx: Context) {
        val s = Store.settings.value
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pending(ctx, ACTION_TICK)
        am.cancel(pi)
        if (!s.scheduleOn) return
        val next = listOf(s.startMinute, s.stopMinute).minOf { nextAt(it) }
        setAlarm(ctx, next, pi)
    }

    /** Wakes MDM shortly after the phone restarts, to resume downloads that were running. */
    fun resumeSoon(ctx: Context) {
        if (Store.items.value.none { it.status == Status.QUEUED }) return
        setAlarm(ctx, System.currentTimeMillis() + 10_000, pending(ctx, ACTION_RESUME))
    }

    private fun setAlarm(ctx: Context, at: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        runCatching {
            if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun nextAt(minute: Int): Long {
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minute / 60)
            set(Calendar.MINUTE, minute % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= System.currentTimeMillis() + 1000) c.add(Calendar.DAY_OF_MONTH, 1)
        return c.timeInMillis
    }

    private fun pending(ctx: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
        ctx, action.hashCode(), Intent(ctx, AlarmReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    const val ACTION_TICK = "com.personal.mdm.SCHEDULE_TICK"
    const val ACTION_RESUME = "com.personal.mdm.RESUME"
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Engine.schedule()
        if (intent.action == Scheduler.ACTION_TICK) Scheduler.reschedule(ctx)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Scheduler.reschedule(ctx)
        // Android doesn't allow starting a download service straight from boot; an alarm a moment later may.
        Scheduler.resumeSoon(ctx)
    }
}

/** Global speed limit shared by all downloads (token bucket). */
object RateLimiter {
    private var tokens = 0.0
    private var last = System.nanoTime()

    /** Returns how long to wait (ms) before using [n] more bytes. */
    @Synchronized
    fun reserve(n: Int): Long {
        val limit = Store.settings.value.speedLimit
        if (limit <= 0) {
            tokens = 0.0
            last = System.nanoTime()
            return 0
        }
        val now = System.nanoTime()
        tokens = minOf(limit.toDouble(), tokens + (now - last) / 1e9 * limit)
        last = now
        tokens -= n
        return if (tokens < 0) (-tokens * 1000 / limit).toLong() else 0
    }
}
