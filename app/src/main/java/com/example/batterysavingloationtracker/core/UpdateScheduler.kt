package com.example.batterysavingloationtracker.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.batterysavingloationtracker.receivers.UpdateAlarmReceiver

/**
 * One-shot alarms instead of a permanent foreground service. That keeps the app in deep sleep
 * between updates and uses no CPU time while idle.
 */
object UpdateScheduler {
    private const val REQ_REGULAR = 1001
    private const val REQ_RETRY = 1002
    const val ACTION_UPDATE_ALARM = "com.example.batterysavingloationtracker.action.UPDATE_ALARM"
    const val RETRY_INTERVAL_MS = 15 * 60 * 1000L

    private fun pendingIntent(context: Context, requestCode: Int): PendingIntent {
        val intent = Intent(context, UpdateAlarmReceiver::class.java).setAction(ACTION_UPDATE_ALARM)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Exact when the user allowed "Alarme & Erinnerungen", otherwise inexact but still allowed in Doze. */
    fun scheduleRegular(context: Context, triggerAtMillis: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pendingIntent(context, REQ_REGULAR)
        val trigger = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 1000L)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
        }
    }

    /** Inexact fallback alarm while waiting for unlock or for retry after setup changes. */
    fun scheduleRetry(context: Context, triggerAtMillis: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val trigger = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 1000L)
        am.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            trigger,
            pendingIntent(context, REQ_RETRY)
        )
    }

    fun cancelRegular(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pendingIntent(context, REQ_REGULAR))
    }

    fun cancelRetry(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pendingIntent(context, REQ_RETRY))
    }

    fun cancelAll(context: Context) {
        cancelRegular(context)
        cancelRetry(context)
    }
}
