package com.example.batterysavingloationtracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import com.example.batterysavingloationtracker.core.UpdateEngine
import com.example.batterysavingloationtracker.ui.TrackerScreen
import com.example.batterysavingloationtracker.ui.theme.BatterySavingLoationTrackerTheme

class MainActivity : ComponentActivity() {
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BatterySavingLoationTrackerTheme {
                TrackerScreen(resumeTick = resumeTick.intValue)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
        // Self-heal the alarm plan whenever the screen comes back (e.g. after a force stop).
        UpdateEngine.ensureSchedule(applicationContext)
    }
}
