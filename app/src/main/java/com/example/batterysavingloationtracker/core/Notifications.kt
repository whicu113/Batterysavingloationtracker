package com.example.batterysavingloationtracker.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.batterysavingloationtracker.MainActivity
import com.example.batterysavingloationtracker.R
import com.example.batterysavingloationtracker.receivers.LocationActionReceiver
import com.example.batterysavingloationtracker.receivers.PostponeReceiver

object Notifications {
    const val CHANNEL_WARNING = "update_warning"
    const val CHANNEL_STATUS = "update_status"
    private const val ID_WARNING = 10
    private const val ID_WAITING = 11
    private const val ID_ERROR = 12
    private const val ID_LOCATION_ON = 13
    const val ACTION_POSTPONE = "com.example.batterysavingloationtracker.action.POSTPONE"
    const val ACTION_TURN_LOCATION_OFF = "com.example.batterysavingloationtracker.action.TURN_LOCATION_OFF"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        val warning = NotificationChannel(
            CHANNEL_WARNING,
            "Vorwarnung Standort-Update",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Kurze Vorwarnung vor jedem Update. Enthält die Option, das Update um 5 Minuten zu verschieben."
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val status = NotificationChannel(
            CHANNEL_STATUS,
            "Update-Status",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Wartet auf Entsperrung, Fehler und Hinweise."
        }
        nm.createNotificationChannel(warning)
        nm.createNotificationChannel(status)
    }

    private fun contentIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun notify(context: Context, id: Int, notification: Notification) {
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Notification permission revoked - the setup check prevents silent runs.
        }
    }

    private fun cancel(context: Context, id: Int) {
        try {
            NotificationManagerCompat.from(context).cancel(id)
        } catch (_: Throwable) {
        }
    }

    /** Heads-up warning with "5 Min. später" action, shown for the countdown before each run. */
    fun showWarning(context: Context) {
        val postpone = PendingIntent.getBroadcast(
            context,
            2001,
            Intent(context, PostponeReceiver::class.java).setAction(ACTION_POSTPONE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = "Das Handy schaltet den Standort kurz ein und öffnet Snapchat. Tippe auf „5 Min. später“, um das Update zu verschieben."
        val notification = NotificationCompat.Builder(context, CHANNEL_WARNING)
            .setSmallIcon(R.drawable.ic_stat_pin)
            .setContentTitle("Standort-Update startet gleich")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentIntent(context))
            .addAction(0, "5 Min. später", postpone)
            .build()
        notify(context, ID_WARNING, notification)
    }

    fun cancelWarning(context: Context) = cancel(context, ID_WARNING)

    /** Silent notification while the phone is locked and the update is waiting for unlock. */
    fun showWaiting(context: Context) {
        val text = "Das Handy ist gesperrt. Das Update startet kurz nach dem Entsperren."
        val notification = NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_stat_pin)
            .setContentTitle("Update wartet auf Entsperrung")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(contentIntent(context))
            .build()
        notify(context, ID_WAITING, notification)
    }

    fun cancelWaiting(context: Context) = cancel(context, ID_WAITING)

    /** Clears an old error hint once a new update attempt starts. */
    fun cancelError(context: Context) = cancel(context, ID_ERROR)

    fun notifyError(context: Context, message: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_stat_pin)
            .setContentTitle("Standort-Update nicht ausgeführt")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setAutoCancel(true)
            .setContentIntent(contentIntent(context))
            .build()
        notify(context, ID_ERROR, notification)
    }

    /** Shown when location could not be turned off again. One tap retries turning it off. */
    fun notifyLocationLeftOn(context: Context) {
        val turnOff = PendingIntent.getBroadcast(
            context,
            2002,
            Intent(context, LocationActionReceiver::class.java).setAction(ACTION_TURN_LOCATION_OFF),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = "Das automatische Ausschalten hat nicht geklappt. Tippe auf „Standort ausschalten“."
        val notification = NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_stat_pin)
            .setContentTitle("Standort ist noch eingeschaltet")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setAutoCancel(true)
            .setContentIntent(contentIntent(context))
            .addAction(0, "Standort ausschalten", turnOff)
            .build()
        notify(context, ID_LOCATION_ON, notification)
    }

    fun cancelLocationLeftOn(context: Context) = cancel(context, ID_LOCATION_ON)

    /** Cancels transient notifications (warning, waiting). Error and location hints stay visible. */
    fun cancelTransient(context: Context) {
        cancelWarning(context)
        cancelWaiting(context)
    }
}
