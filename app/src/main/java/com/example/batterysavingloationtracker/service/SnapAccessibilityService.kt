package com.example.batterysavingloationtracker.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.batterysavingloationtracker.core.UpdateEngine
import java.util.Locale

/**
 * The only permanently bound component. It does not process accessibility events; it is needed
 * to open Snapchat from the background, to tap the Map tab, and to get unlock/screen-on signals.
 */
class SnapAccessibilityService : AccessibilityService() {

    companion object {
        const val SNAP_PACKAGE = "com.snapchat.android"

        @Volatile
        var instance: SnapAccessibilityService? = null
            private set

        fun isEnabled(context: Context): Boolean {
            val cr = context.contentResolver
            val enabled = Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
            if (!enabled) return false
            val list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val expected = ComponentName(context.packageName, SnapAccessibilityService::class.java.name)
            return list.split(':').any { ComponentName.unflattenFromString(it.trim()) == expected }
        }
    }

    enum class MapAction(val description: String) {
        CLICKED_TAB("Registerkarte „Karte“ angetippt"),
        TAPPED_BOTTOM_LEFT("Registerkarte unten links angetippt"),
        NOT_FOUND("Karte-Schaltfläche nicht gefunden")
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_USER_PRESENT -> UpdateEngine.onUnlockSignal(applicationContext, fromScreenOn = false)
                Intent.ACTION_SCREEN_ON -> UpdateEngine.onUnlockSignal(applicationContext, fromScreenOn = true)
            }
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            // System broadcasts only, so no export flag is needed on Android 14+.
            registerReceiver(screenReceiver, filter)
            receiverRegistered = true
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally empty: no event processing while idle (battery saving).
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        if (instance === this) instance = null
        if (receiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: Throwable) {
            }
            receiverRegistered = false
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Snapchat automation (called by UpdateEngine while a run is active)
    // ---------------------------------------------------------------------------------------------

    fun launchSnapchat(): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(SNAP_PACKAGE) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun currentWindowPackage(): String? = try {
        rootInActiveWindow?.packageName?.toString()
    } catch (_: Throwable) {
        null
    }

    fun isSnapchatInForeground(): Boolean = currentWindowPackage() == SNAP_PACKAGE

    fun isMapVisible(): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != SNAP_PACKAGE) return false
        var marked = false
        for (node in collectNodes(root, 800)) {
            for (label in labelsOf(node)) {
                val lower = label.lowercase(Locale.ROOT)
                // A first-run tutorial on top of the map means the map is not usable yet.
                if (tutorialMarkers.any { lower.contains(it) }) return false
                if (markerMatches(lower)) marked = true
            }
        }
        return marked
    }

    private fun markerMatches(lowerLabel: String): Boolean {
        val lower = lowerLabel.trim()
        for (m in mapMarkers) {
            if (lower == m) return true
            if (lower.startsWith("$m ") || lower.startsWith("$m,") || lower.endsWith(" $m") || lower.contains(" $m ")) return true
            if (m.length >= 8 && lower.contains(m)) return true
        }
        return false
    }

    /**
     * Opens Snap Map: first taps the bottom "Map"/"Karte" tab (accessibility node, otherwise bottom-left
     * coordinates from the current Snapchat layout), the engine falls back to swiping when this fails.
     */
    fun openMapTab(): MapAction {
        val root = rootInActiveWindow
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        if (root != null && root.packageName?.toString() == SNAP_PACKAGE) {
            val candidates = ArrayList<Rect>()
            for (node in collectNodes(root, 900)) {
                if (node.packageName?.toString() != SNAP_PACKAGE) continue
                val labels = labelsOf(node).map { it.lowercase(Locale.ROOT).trim() }
                val isMap = labels.any { label ->
                    label in mapTabNames ||
                        label.startsWith("map,") || label.startsWith("map ") ||
                        label.startsWith("karte,") || label.startsWith("karte ") ||
                        label.startsWith("snap map")
                }
                if (!isMap) continue
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0 && r.exactCenterY() > h * 0.65f) {
                    candidates.add(r)
                }
            }
            val target = candidates.maxByOrNull { it.exactCenterY() }
            if (target != null && tap(target.exactCenterX(), target.exactCenterY())) {
                return MapAction.CLICKED_TAB
            }
        }
        return if (tap(w * 0.11f, h * 0.92f)) MapAction.TAPPED_BOTTOM_LEFT else MapAction.NOT_FOUND
    }

    /** Dismisses simple Snapchat popups/tutorials by tapping typical confirmation labels. */
    fun tryDismissPopup(): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != SNAP_PACKAGE) return false
        for (node in collectNodes(root, 900)) {
            if (node.packageName?.toString() != SNAP_PACKAGE) continue
            if (!node.isVisibleToUser) continue
            val labels = labelsOf(node).map { it.lowercase(Locale.ROOT).trim().trim('.', '!', ' ') }
            if (labels.none { it in dismissLabels }) continue
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() <= 0 || rect.height() <= 0) continue
            if (tap(rect.exactCenterX(), rect.exactCenterY())) return true
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            var parent = node.parent
            var depth = 0
            while (parent != null && depth < 3) {
                if (parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                parent = parent.parent
                depth++
            }
        }
        return false
    }

    /** Snapchat support: from the camera screen, swipe right twice to open Snap Map. */
    fun swipeRightTwice() {
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        swipe(w * 0.15f, h * 0.55f, w * 0.85f, h * 0.55f)
        mainHandler.postDelayed({
            swipe(w * 0.15f, h * 0.55f, w * 0.85f, h * 0.55f)
        }, 420L)
    }

    /** Goes to home and removes Snapchat from the background, so it stops using location. */
    fun closeSnapchat() {
        try {
            performGlobalAction(GLOBAL_ACTION_HOME)
        } catch (_: Throwable) {
        }
        SystemClock.sleep(400L)
        try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            am.killBackgroundProcesses(SNAP_PACKAGE)
        } catch (_: Throwable) {
        }
    }

    /** Compact text dump of the current window, written to the log for debugging. */
    fun visibleTextsPreview(limit: Int = 14): String {
        val root = try {
            rootInActiveWindow
        } catch (_: Throwable) {
            null
        } ?: return "(kein Fenster)"
        val texts = LinkedHashSet<String>()
        for (node in collectNodes(root, 600)) {
            for (label in labelsOf(node)) {
                val short = label.replace('\n', ' ').take(48)
                if (short.isNotBlank()) texts.add(short)
                if (texts.size >= limit) break
            }
            if (texts.size >= limit) break
        }
        return if (texts.isEmpty()) "(keine Texte)" else texts.joinToString(" | ")
    }

    // ---------------------------------------------------------------------------------------------
    // Internals
    // ---------------------------------------------------------------------------------------------

    private val mapTabNames = setOf("map", "karte", "snap map", "snapmap", "snap-karte", "open map", "karte öffnen")

    private val mapMarkers = listOf(
        "ghost mode", "geistermodus",
        "snap map", "snapmap",
        "places", "orte",
        "popular with", "beliebt bei",
        "my bitmoji", "mein bitmoji",
        "see my location", "meinen standort",
        "arrival notifications", "ankunftsbenachrichtigungen",
        "heatmap", "nearby", "in der nähe"
    )

    private val tutorialMarkers = listOf(
        "explore the world", "entdecke die welt", "keep track of where you've been",
        "behalte den überblick, wo du warst", "behalte den überblick"
    )

    private val dismissLabels = setOf(
        "got it", "los geht's", "los gehts", "alles klar", "verstanden", "ok", "okay",
        "continue", "weiter", "close", "schließen", "dismiss", "not now", "nicht jetzt",
        "maybe later", "später", "skip", "überspringen", "no thanks", "nein danke", "done", "fertig"
    )

    private fun labelsOf(node: AccessibilityNodeInfo): List<String> {
        val out = ArrayList<String>(2)
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        return out
    }

    private fun collectNodes(root: AccessibilityNodeInfo, limit: Int): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>(64)
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        while (stack.isNotEmpty() && out.size < limit) {
            val node = stack.removeLast()
            out.add(node)
            val count = node.childCount
            for (i in 0 until count) {
                val child = try {
                    node.getChild(i)
                } catch (_: Throwable) {
                    null
                }
                if (child != null) stack.addLast(child)
            }
        }
        return out
    }

    private fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 1f, y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 70L))
            .build()
        return try {
            dispatchGesture(gesture, null, null)
        } catch (_: Throwable) {
            false
        }
    }

    private fun swipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 220L))
            .build()
        return try {
            dispatchGesture(gesture, null, null)
        } catch (_: Throwable) {
            false
        }
    }
}
