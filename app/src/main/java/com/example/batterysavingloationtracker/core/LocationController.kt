package com.example.batterysavingloationtracker.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Turns the system location switch on/off using WRITE_SECURE_SETTINGS.
 * The same approach is used by FMD for Android: write Settings.Secure.LOCATION_MODE,
 * verify via LocationManager.isLocationEnabled and retry if needed.
 */
object LocationController {

    fun hasSecureSettingsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_SECURE_SETTINGS
        ) == PackageManager.PERMISSION_GRANTED

    fun isEnabled(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    /**
     * Synchronous on purpose: it is also used in cleanup/finally blocks where the coroutine may already be cancelled.
     * Takes ~100-300 ms in the normal case, up to timeoutMs when the system does not react.
     */
    @Suppress("DEPRECATION")
    fun setEnabled(context: Context, enabled: Boolean, timeoutMs: Long = 2500L): Boolean {
        if (isEnabled(context) == enabled) return true
        if (!hasSecureSettingsPermission(context)) return false
        val cr = context.contentResolver
        val value = if (enabled) {
            Settings.Secure.LOCATION_MODE_HIGH_ACCURACY
        } else {
            Settings.Secure.LOCATION_MODE_OFF
        }
        try {
            // FMD uses putString with the numeric value; some Android versions expect an int, so try both.
            Settings.Secure.putString(cr, Settings.Secure.LOCATION_MODE, value.toString())
        } catch (_: Throwable) {
            // fall through to the int variant
        }
        if (waitForState(context, enabled, timeoutMs)) return true
        try {
            Settings.Secure.putInt(cr, Settings.Secure.LOCATION_MODE, value)
        } catch (_: Throwable) {
            return false
        }
        return waitForState(context, enabled, 1500L)
    }

    private fun waitForState(context: Context, enabled: Boolean, timeoutMs: Long): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (isEnabled(context) == enabled) return true
            SystemClock.sleep(100L)
        }
        return isEnabled(context) == enabled
    }
}
