package com.example.batterysavingloationtracker.core

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.batterysavingloationtracker.service.SnapAccessibilityService

/**
 * Checks everything the automation needs. Used by the UI checklist and before every run.
 */
object SetupChecker {
    const val SNAP_PACKAGE = "com.snapchat.android"
    const val GRANT_COMMAND =
        "adb shell pm grant com.example.batterysavingloationtracker android.permission.WRITE_SECURE_SETTINGS"

    data class Status(
        val accessibility: Boolean,
        val secureSettings: Boolean,
        val notifications: Boolean,
        val snapchatInstalled: Boolean,
        val snapchatLocation: Boolean,
        val batteryUnrestricted: Boolean,
        val exactAlarms: Boolean
    )

    fun check(context: Context): Status = Status(
        accessibility = SnapAccessibilityService.isEnabled(context),
        secureSettings = LocationController.hasSecureSettingsPermission(context),
        notifications = areNotificationsEnabled(context),
        snapchatInstalled = isSnapchatInstalled(context),
        snapchatLocation = hasSnapchatLocationPermission(context),
        batteryUnrestricted = isIgnoringBatteryOptimizations(context),
        exactAlarms = canScheduleExactAlarms(context)
    )

    /** Returns a short German error text for the first missing requirement, or null when everything is ready. */
    fun blockingProblem(context: Context): String? {
        val s = check(context)
        return when {
            !s.snapchatInstalled -> "Snapchat ist nicht installiert."
            !s.accessibility -> "Bedienungshilfe ist nicht aktiv."
            !s.secureSettings -> "Standort-Recht fehlt (ADB-Befehl in der App)."
            !s.notifications -> "Benachrichtigungen sind nicht erlaubt. Die Vorwarnung ist nötig."
            !s.snapchatLocation -> "Snapchat hat keine Standort-Berechtigung (Beim Verwenden der App)."
            else -> null
        }
    }

    fun isSnapchatInstalled(context: Context): Boolean {
        val pm = context.packageManager
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(SNAP_PACKAGE, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(SNAP_PACKAGE, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun hasSnapchatLocationPermission(context: Context): Boolean {
        if (!isSnapchatInstalled(context)) return false
        val pm = context.packageManager
        val fine = pm.checkPermission(Manifest.permission.ACCESS_FINE_LOCATION, SNAP_PACKAGE) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = pm.checkPermission(Manifest.permission.ACCESS_COARSE_LOCATION, SNAP_PACKAGE) ==
            PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun areNotificationsEnabled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }
}
