package com.example.batterysavingloationtracker

import android.app.Application
import com.example.batterysavingloationtracker.core.Notifications
import com.example.batterysavingloationtracker.core.UpdateEngine
import com.example.batterysavingloationtracker.data.TrackerRepository

class TrackerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        TrackerRepository.init(this)
        Notifications.createChannels(this)
        UpdateEngine.init(this)
    }
}
