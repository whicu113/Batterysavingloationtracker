package com.example.batterysavingloationtracker.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.batterysavingloationtracker.receivers.UpdateAlarmReceiver
import com.example.batterysavingloationtracker.receivers.WatchdogReceiver

/**
 * One-shot alarms instead of a permanent foreground service. That keeps the app in deep sleep
 * between updates and uses no CPU time while idle.
 *
 * Next to the regular update alarm and the short unlock retry alarm there is an hourly watchdog:
 * an independent alarm chain that re-arms the regular alarm if it got lost and fires an overdue
 * update. So the automation keeps trying even if the system dropped the normal alarm.
 */
object UpdateScheduler {
    private const val REQ_REGULAR = 1001
    private const val REQ_RETRY = 1002
    private const val REQ_WATCHDOG = 1003
    const val ACTION_UPDATE_ALARM = "com.example.batterysavingloationtracker.action.UPDATE_ALARM"
    const val ACTION_WATCHDOG_ALARM = "com.example.batterysavingloationtracker.action.WATCHDOG_ALARM"
    const val RETRY_INTERVAL_MS = 15 * 60 * 1000L
    const val WATCHDOG_INTERVAL_MS = 60 * 60 * 1000L

    private fun updateIntent(context: Context, requestCode: Int): PendingIntent {
        val intent = Intent(context, UpdateAlarmReceiver::class.java).setAction(ACTION_UPDATE_ALARM)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun watchdogIntent(context: Context): PendingIntent {
        val intent = Intent(context, WatchdogReceiver::class.java).setAction(ACTION_WATCHDOG_ALARM)
        return PendingIntent.getBroadcast(
            context,
            REQ_WATCHDOG,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Exact when the user allowed "Alarme & Erinnerungen", otherwise inexact but still allowed in Doze.
     * Every regular plan also re-arms the hourly watchdog, so the safety net can never be forgotten.
     */
    fun scheduleRegular(context: Context, triggerAtMillis: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = updateIntent(context, REQ_REGULAR)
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
        scheduleWatchdog(context, System.currentTimeMillis() + WATCHDOG_INTERVAL_MS)
    }

    /** Inexact fallback alarm while waiting for unlock or for retry after setup changes. */
    fun scheduleRetry(context: Context, triggerAtMillis: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val trigger = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 1000L)
        am.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            trigger,
            updateIntent(context, REQ_RETRY)
        )
    }

    /** Inexact hourly safety alarm. It is re-armed by the app every time it fires. */
    fun scheduleWatchdog(context: Context, triggerAtMillis: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val trigger = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 1000L)
        am.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            trigger,
            watchdogIntent(context)
        )
    }

    fun cancelRegular(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(updateIntent(context, REQ_REGULAR))
    }

    fun cancelRetry(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(updateIntent(context, REQ_RETRY))
    }

    fun cancelWatchdog(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(watchdogIntent(context))
    }

    fun cancelAll(context: Context) {
        cancelRegular(context)
        cancelRetry(context)
        cancelWatchdog(context)
    }
}
