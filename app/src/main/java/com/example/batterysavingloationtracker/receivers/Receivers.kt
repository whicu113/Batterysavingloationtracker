package com.example.batterysavingloationtracker.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.batterysavingloationtracker.core.UpdateEngine
import com.example.batterysavingloationtracker.data.TrackerRepository

class UpdateAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        TrackerRepository.init(app)
        UpdateEngine.onAlarm(app)
    }
}

class PostponeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        TrackerRepository.init(app)
        UpdateEngine.postpone(app)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        TrackerRepository.init(app)
        UpdateEngine.onBootOrPackageReplaced(app)
    }
}

class LocationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        TrackerRepository.init(app)
        UpdateEngine.turnLocationOffFromNotification(app)
    }
}

/** Hourly safety alarm: re-arms the schedule or fires an overdue update. */
class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        TrackerRepository.init(app)
        UpdateEngine.onWatchdog(app)
    }
}
