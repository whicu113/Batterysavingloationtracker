package com.example.batterysavingloationtracker.core

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import com.example.batterysavingloationtracker.data.TrackerRepository
import com.example.batterysavingloationtracker.service.SnapAccessibilityService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Runs the complete battery-saving cycle:
 * unlock check -> 8 s heads-up warning (postpone +5 min) -> briefly enable location ->
 * open Snapchat -> open Snap Map -> wait for a fresh fix -> close Snapchat -> restore location -> schedule next run.
 */
object UpdateEngine {
    private const val COUNTDOWN_SECONDS = 8
    private const val MAP_DWELL_SECONDS = 15
    private const val SNAP_APPEAR_TIMEOUT_MS = 15000L
    private const val POSTPONE_DELAY_MS = 5 * 60 * 1000L
    private const val STALE_LOCATION_MS = 10 * 60 * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var runJob: Job? = null
    private var unlockCheckJob: Job? = null
    private var postponeInProgress = false

    sealed class RunOutcome {
        data object Success : RunOutcome()
        data class Warning(val message: String) : RunOutcome()
        data class Error(val message: String) : RunOutcome()
    }

    /** Called once from TrackerApp.onCreate. Cleans up location if a previous run was killed mid-way. */
    fun init(context: Context) {
        val app = context.applicationContext
        TrackerRepository.init(app)
        scope.launch(Dispatchers.IO) {
            recoverLeftoverLocation(app)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // UI controls
    // ---------------------------------------------------------------------------------------------

    fun setEnabled(context: Context, enabled: Boolean) {
        val app = context.applicationContext
        val st = TrackerRepository.state.value
        if (st.enabled == enabled) return
        TrackerRepository.setEnabled(enabled)
        if (enabled) {
            TrackerRepository.addLog("Automatik eingeschaltet (Intervall: ${intervalLabel(st.intervalMinutes)})")
            if (!TrackerRepository.state.value.pendingUnlock) {
                scheduleNextRegular(app)
                TrackerRepository.setStatus("Automatik eingeschaltet")
            } else {
                armWatchdog(app)
            }
        } else {
            scope.launch {
                postponeInProgress = false
                Notifications.cancelTransient(app)
                unlockCheckJob?.cancel()
                UpdateScheduler.cancelRetry(app)
                TrackerRepository.setPendingUnlock(false)
                val job = runJob
                if (job?.isActive == true) job.cancelAndJoin()
                UpdateScheduler.cancelAll(app)
                TrackerRepository.setNextRunAt(0L)
                TrackerRepository.setStatus("Automatik ausgeschaltet")
                TrackerRepository.addLog("Automatik ausgeschaltet")
            }
        }
    }

    fun setInterval(context: Context, minutes: Int) {
        val app = context.applicationContext
        val st = TrackerRepository.state.value
        if (st.intervalMinutes == minutes) return
        TrackerRepository.setInterval(minutes)
        TrackerRepository.addLog("Intervall geändert: ${intervalLabel(minutes)}")
        if (st.enabled && !st.pendingUnlock && runJob?.isActive != true) {
            scheduleNextRegular(app)
        }
    }

    /** Manual start ("Jetzt aktualisieren"). Works also while automation is off. */
    fun runNow(context: Context) {
        val app = context.applicationContext
        if (runJob?.isActive == true) return
        if (TrackerRepository.state.value.pendingUnlock) {
            TrackerRepository.addLog("Manueller Start ignoriert – Update wartet bereits auf Entsperrung")
            return
        }
        TrackerRepository.addLog("Manueller Start")
        startFromTrigger(app)
    }

    /** Cancels a waiting/running update and schedules the next regular run. */
    fun cancelCurrent(context: Context) {
        val app = context.applicationContext
        Notifications.cancelTransient(app)
        unlockCheckJob?.cancel()
        UpdateScheduler.cancelRetry(app)
        TrackerRepository.setPendingUnlock(false)
        val job = runJob
        scope.launch {
            postponeInProgress = false
            if (job?.isActive == true) job.cancelAndJoin()
            Notifications.cancelTransient(app)
            val st = TrackerRepository.state.value
            if (st.enabled) {
                scheduleNextRegular(app)
                TrackerRepository.setStatus("Abgebrochen – nächstes Update: ${formatDateTime(TrackerRepository.state.value.nextRunAt)}")
            } else {
                TrackerRepository.setNextRunAt(0L)
                UpdateScheduler.cancelAll(app)
                TrackerRepository.setStatus("Abgebrochen")
            }
            TrackerRepository.addLog("Aktueller Lauf abgebrochen")
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Triggers
    // ---------------------------------------------------------------------------------------------

    /** Called by UpdateAlarmReceiver (regular alarm and the 15-minute unlock check). */
    fun onAlarm(context: Context) {
        val app = context.applicationContext
        if (runJob?.isActive == true) return
        val st = TrackerRepository.state.value
        if (!st.enabled && !st.pendingUnlock) return
        if (st.pendingUnlock) {
            val problem = SetupChecker.blockingProblem(app)
            if (problem != null) {
                handleBlockingProblem(app, problem)
                return
            }
            if (isDeviceReady(app)) {
                beginRun(app)
            } else {
                UpdateScheduler.scheduleRetry(app, System.currentTimeMillis() + UpdateScheduler.RETRY_INTERVAL_MS)
            }
            return
        }
        startFromTrigger(app)
    }

    /** Called when the screen turns on or the user unlocks the phone (from SnapAccessibilityService). */
    fun onUnlockSignal(context: Context, fromScreenOn: Boolean) {
        val app = context.applicationContext
        if (!TrackerRepository.state.value.pendingUnlock) return
        if (runJob?.isActive == true) return
        unlockCheckJob?.cancel()
        unlockCheckJob = scope.launch {
            delay(if (fromScreenOn) 1200L else 500L)
            if (!TrackerRepository.state.value.pendingUnlock) return@launch
            if (runJob?.isActive == true) return@launch
            if (!isDeviceReady(app)) return@launch
            val problem = SetupChecker.blockingProblem(app)
            if (problem != null) {
                handleBlockingProblem(app, problem)
                return@launch
            }
            beginRun(app)
        }
    }

    /**
     * Makes sure an active automation really has a running alarm plan. Called on app resume, when the
     * accessibility service connects and on screen-on/unlock. Re-arms a future run, lets an overdue
     * update start shortly and keeps the hourly watchdog alive.
     */
    fun ensureSchedule(context: Context) {
        val app = context.applicationContext
        val st = TrackerRepository.state.value
        if (st.pendingUnlock) {
            if (runJob?.isActive != true && isDeviceReady(app)) {
                onAlarm(app)
            } else {
                UpdateScheduler.scheduleRetry(app, System.currentTimeMillis() + UpdateScheduler.RETRY_INTERVAL_MS)
                armWatchdog(app)
            }
            return
        }
        if (!st.enabled) return
        if (runJob?.isActive == true) {
            armWatchdog(app)
            return
        }
        repairPlan(app, startOverdueNow = false)
    }

    /** Called by WatchdogReceiver every hour while automation is on. */
    fun onWatchdog(context: Context) {
        val app = context.applicationContext
        val st = TrackerRepository.state.value
        if (runJob?.isActive == true) {
            armWatchdog(app)
            return
        }
        if (st.pendingUnlock) {
            if (isDeviceReady(app)) {
                onAlarm(app)
            } else {
                UpdateScheduler.scheduleRetry(app, System.currentTimeMillis() + UpdateScheduler.RETRY_INTERVAL_MS)
            }
            armWatchdog(app)
            return
        }
        if (!st.enabled) return
        repairPlan(app, startOverdueNow = true)
        armWatchdog(app)
    }

    /**
     * Re-arms the next regular run (which also re-arms the watchdog), or handles an overdue run:
     * the watchdog starts it right away, ensureSchedule lets it start a few seconds later.
     */
    private fun repairPlan(context: Context, startOverdueNow: Boolean) {
        val now = System.currentTimeMillis()
        val next = TrackerRepository.state.value.nextRunAt
        if (next > now) {
            UpdateScheduler.scheduleRegular(context, next)
        } else if (startOverdueNow) {
            TrackerRepository.addLog("Stündlicher Weckruf: Update ist fällig")
            startFromTrigger(context)
        } else {
            val soon = now + 5000L
            TrackerRepository.setNextRunAt(soon)
            UpdateScheduler.scheduleRegular(context, soon)
            TrackerRepository.addLog("Update war überfällig – Start in wenigen Sekunden")
        }
    }

    /** Keeps the hourly safety alarm armed while waiting for unlock or during a running update. */
    private fun armWatchdog(context: Context) {
        if (!TrackerRepository.state.value.enabled) return
        UpdateScheduler.scheduleWatchdog(context, System.currentTimeMillis() + UpdateScheduler.WATCHDOG_INTERVAL_MS)
    }

    /** Called when the user taps "5 Min. später" in the warning notification. */
    fun postpone(context: Context) {
        val app = context.applicationContext
        val job = runJob
        if (job?.isActive != true || !TrackerRepository.state.value.running) {
            TrackerRepository.addLog("„5 Min. später“ ignoriert – kein Update aktiv")
            Notifications.cancelWarning(app)
            return
        }
        postponeInProgress = true
        Notifications.cancelWarning(app)
        TrackerRepository.addLog("Update um 5 Minuten verschoben")
        scope.launch {
            job.cancelAndJoin()
            postponeInProgress = false
            val st = TrackerRepository.state.value
            if (st.pendingUnlock) return@launch
            if (st.enabled) {
                val next = System.currentTimeMillis() + POSTPONE_DELAY_MS
                TrackerRepository.setNextRunAt(next)
                UpdateScheduler.scheduleRegular(app, next)
                TrackerRepository.setStatus("Um 5 Minuten verschoben – neuer Termin: ${formatDateTime(next)}")
            } else {
                TrackerRepository.setNextRunAt(0L)
                UpdateScheduler.cancelAll(app)
                TrackerRepository.setStatus("Verschoben – Automatik ist aus, bitte manuell starten")
            }
        }
    }

    /** Reschedules after reboot or app update. */
    fun onBootOrPackageReplaced(context: Context) {
        val app = context.applicationContext
        val st = TrackerRepository.state.value
        if (st.pendingUnlock) {
            TrackerRepository.addLog("Neustart/App-Update – wartendes Update wird fortgesetzt")
            UpdateScheduler.scheduleRetry(app, System.currentTimeMillis() + UpdateScheduler.RETRY_INTERVAL_MS)
            armWatchdog(app)
            return
        }
        if (!st.enabled) return
        TrackerRepository.addLog("Neustart/App-Update – Zeitplan wird wiederhergestellt")
        val now = System.currentTimeMillis()
        val next = if (st.nextRunAt > now + 2000L) st.nextRunAt else now + 5000L
        TrackerRepository.setNextRunAt(next)
        UpdateScheduler.scheduleRegular(app, next)
    }

    /** Action of the "Standort ist noch eingeschaltet" notification. */
    fun turnLocationOffFromNotification(context: Context) {
        val app = context.applicationContext
        scope.launch(Dispatchers.IO) {
            val ok = LocationController.setEnabled(app, false, 2500L)
            if (ok) {
                TrackerRepository.clearLocationTouched()
                Notifications.cancelLocationLeftOn(app)
                TrackerRepository.addLog("Standort über Benachrichtigung ausgeschaltet")
            } else {
                TrackerRepository.addLog("Standort konnte über Benachrichtigung nicht ausgeschaltet werden")
                Notifications.notifyLocationLeftOn(app)
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Flow
    // ---------------------------------------------------------------------------------------------

    private fun startFromTrigger(context: Context) {
        if (runJob?.isActive == true) return
        val problem = SetupChecker.blockingProblem(context)
        if (problem != null) {
            handleBlockingProblem(context, problem)
            return
        }
        if (!isDeviceReady(context)) {
            enterWaitingForUnlock(context, log = true)
            return
        }
        beginRun(context)
    }

    private fun handleBlockingProblem(context: Context, problem: String) {
        TrackerRepository.addLog("Update nicht möglich: $problem")
        Notifications.cancelTransient(context)
        UpdateScheduler.cancelRetry(context)
        TrackerRepository.setPendingUnlock(false)
        TrackerRepository.setLastRun(System.currentTimeMillis(), "error")
        TrackerRepository.setStatus("Nicht ausgeführt: $problem")
        Notifications.notifyError(context, problem)
        if (TrackerRepository.state.value.enabled) {
            scheduleNextRegular(context)
        } else {
            TrackerRepository.setNextRunAt(0L)
            UpdateScheduler.cancelAll(context)
        }
    }

    private fun isDeviceReady(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        return pm.isInteractive && !km.isKeyguardLocked && !km.isDeviceLocked
    }

    private fun enterWaitingForUnlock(context: Context, log: Boolean) {
        val wasPending = TrackerRepository.state.value.pendingUnlock
        TrackerRepository.setPendingUnlock(true)
        TrackerRepository.setStatus("Wartet auf Entsperrung – das Update startet kurz danach")
        Notifications.cancelWarning(context)
        Notifications.cancelError(context)
        Notifications.showWaiting(context)
        UpdateScheduler.scheduleRetry(context, System.currentTimeMillis() + UpdateScheduler.RETRY_INTERVAL_MS)
        armWatchdog(context)
        if (log && !wasPending) TrackerRepository.addLog("Gerät gesperrt – warte auf Entsperrung")
    }

    private fun beginRun(context: Context) {
        if (runJob?.isActive == true) return
        TrackerRepository.setPendingUnlock(false)
        UpdateScheduler.cancelRetry(context)
        Notifications.cancelWaiting(context)
        Notifications.cancelError(context)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            runFlow(context)
        }
        runJob = job
        job.start()
    }

    private suspend fun runFlow(context: Context) {
        try {
            TrackerRepository.setRunning(true)
            TrackerRepository.setStatus("Vorwarnung – Update startet in $COUNTDOWN_SECONDS s")
            Notifications.showWarning(context)
            TrackerRepository.addLog("Vorwarnung angezeigt ($COUNTDOWN_SECONDS s, „5 Min. später“ möglich)")

            var lockedDuringCountdown = false
            for (i in 1..COUNTDOWN_SECONDS) {
                delay(1000L)
                if (!isDeviceReady(context)) {
                    lockedDuringCountdown = true
                    break
                }
            }
            Notifications.cancelWarning(context)
            if (lockedDuringCountdown) {
                TrackerRepository.addLog("Gerät während der Vorwarnung gesperrt – warte auf Entsperrung")
                enterWaitingForUnlock(context, log = false)
                return
            }

            TrackerRepository.setStatus("Update läuft: Standort kurz an, Snapchat öffnen, Karte aufrufen …")
            TrackerRepository.addLog("Update startet")
            val outcome = executeUpdate(context)
            applyOutcome(context, outcome)
        } catch (ce: CancellationException) {
            TrackerRepository.addLog("Lauf abgebrochen")
            throw ce
        } catch (t: Throwable) {
            val msg = t.message ?: t.javaClass.simpleName
            TrackerRepository.addLog("Unerwarteter Fehler: ${t.javaClass.simpleName}: $msg")
            applyOutcome(context, RunOutcome.Error("Unerwarteter Fehler: $msg"))
        } finally {
            Notifications.cancelWarning(context)
            cleanupLocation(context)
            TrackerRepository.setRunning(false)
            val st = TrackerRepository.state.value
            if (st.pendingUnlock) {
                Notifications.showWaiting(context)
            } else {
                Notifications.cancelWaiting(context)
                if (st.enabled && !postponeInProgress) {
                    scheduleNextRegular(context)
                } else if (!st.enabled && !postponeInProgress) {
                    TrackerRepository.setNextRunAt(0L)
                    UpdateScheduler.cancelAll(context)
                }
            }
            runJob = null
        }
    }

    private fun applyOutcome(context: Context, outcome: RunOutcome) {
        val now = System.currentTimeMillis()
        when (outcome) {
            is RunOutcome.Success -> {
                TrackerRepository.setLastRun(now, "success")
                TrackerRepository.setStatus("Erledigt: Standort in Snapchat aktualisiert")
                TrackerRepository.addLog("Update abgeschlossen")
            }
            is RunOutcome.Warning -> {
                TrackerRepository.setLastRun(now, "warning")
                TrackerRepository.setStatus("Erledigt mit Hinweis: ${outcome.message}")
                TrackerRepository.addLog("Update mit Hinweis beendet: ${outcome.message}")
            }
            is RunOutcome.Error -> {
                TrackerRepository.setLastRun(now, "error")
                TrackerRepository.setStatus("Nicht ausgeführt: ${outcome.message}")
                TrackerRepository.addLog("Update fehlgeschlagen: ${outcome.message}")
                Notifications.notifyError(context, outcome.message)
            }
        }
    }

    private suspend fun executeUpdate(context: Context): RunOutcome {
        var service: SnapAccessibilityService? = null
        var snapTouched = false
        var locationWasOff = false
        var locationOk = true
        var result: RunOutcome = RunOutcome.Error("Unbekannter Fehler")
        try {
            service = awaitService()
            if (service == null) {
                result = RunOutcome.Error("Bedienungshilfe ist nicht verbunden. Bitte in den Einstellungen aktivieren.")
            } else {
                if (!LocationController.isEnabled(context)) {
                    locationWasOff = true
                    TrackerRepository.markLocationTouched(System.currentTimeMillis())
                    TrackerRepository.addLog("Schalte Standort ein …")
                    if (LocationController.setEnabled(context, true, 2500L)) {
                        TrackerRepository.addLog("Standort ist an")
                    } else {
                        locationOk = false
                        TrackerRepository.addLog("Standort konnte nicht eingeschaltet werden")
                        result = RunOutcome.Error("Standort konnte nicht eingeschaltet werden (WRITE_SECURE_SETTINGS fehlt?)")
                    }
                } else {
                    TrackerRepository.addLog("Standort ist bereits an (bleibt an)")
                }

                if (locationOk) {
                    result = automateSnapchat(context, service) { snapTouched = true }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            TrackerRepository.addLog("Fehler: ${t.javaClass.simpleName}: ${t.message}")
            result = RunOutcome.Error("Fehler: ${t.message ?: t.javaClass.simpleName}")
        } finally {
            try {
                val snapWasForeground = try {
                    service?.isSnapchatInForeground() == true
                } catch (_: Throwable) {
                    false
                }
                if (service != null && (snapTouched || snapWasForeground)) {
                    service.closeSnapchat()
                    TrackerRepository.addLog("Snapchat geschlossen")
                }
            } catch (t: Throwable) {
                TrackerRepository.addLog("Snapchat schließen fehlgeschlagen: ${t.message}")
            }
            if (locationWasOff) {
                if (LocationController.setEnabled(context, false, 2500L)) {
                    TrackerRepository.clearLocationTouched()
                    TrackerRepository.addLog("Standort ausgeschaltet")
                } else {
                    TrackerRepository.addLog("WARNUNG: Standort konnte nicht ausgeschaltet werden")
                    Notifications.notifyLocationLeftOn(context)
                    result = when (result) {
                        is RunOutcome.Success -> RunOutcome.Warning("Standort konnte nicht ausgeschaltet werden")
                        is RunOutcome.Warning -> RunOutcome.Warning(result.message + "; Standort blieb an")
                        is RunOutcome.Error -> RunOutcome.Error(result.message + " (Standort blieb an!)")
                    }
                }
            }
        }
        return result
    }

    /**
     * Launches Snapchat, opens Snap Map, waits for Snapchat to request and send a fresh location,
     * and reports the result. Closing Snapchat and restoring location happen in executeUpdate's finally.
     */
    private suspend fun automateSnapchat(
        context: Context,
        service: SnapAccessibilityService,
        onSnapTouched: () -> Unit
    ): RunOutcome {
        TrackerRepository.addLog("Öffne Snapchat …")
        if (!service.launchSnapchat()) {
            return RunOutcome.Error("Snapchat konnte nicht gestartet werden.")
        }
        val appeared = awaitCondition(SNAP_APPEAR_TIMEOUT_MS) { service.isSnapchatInForeground() }
        if (!appeared) {
            val pkg = service.currentWindowPackage() ?: "?"
            TrackerRepository.addLog("Snapchat nicht sichtbar (aktiv: $pkg; Texte: ${service.visibleTextsPreview()})")
            return RunOutcome.Error("Snapchat wurde nicht sichtbar. Evtl. blockiert ein Dialog oder der Sperrbildschirm.")
        }
        onSnapTouched()
        TrackerRepository.addLog("Snapchat ist im Vordergrund")
        delay(1800L)

        if (!service.isSnapchatInForeground()) {
            val pkg = service.currentWindowPackage() ?: "?"
            TrackerRepository.addLog("Fenster im Vordergrund: $pkg; Texte: ${service.visibleTextsPreview()}")
            return RunOutcome.Error("Snapchat wird von einem Dialog blockiert (z. B. Standort-Berechtigung).")
        }

        var onMap = service.isMapStronglyVisible()
        if (onMap) {
            TrackerRepository.addLog("Snap Map ist bereits geöffnet")
        } else {
            repeat(2) {
                if (service.tryDismissPopup()) {
                    TrackerRepository.addLog("Popup in Snapchat geschlossen")
                    delay(700L)
                }
            }
            if (!service.isSnapchatInForeground()) {
                val pkg = service.currentWindowPackage() ?: "?"
                TrackerRepository.addLog("Fenster im Vordergrund: $pkg; Texte: ${service.visibleTextsPreview()}")
                return RunOutcome.Error("Snapchat wird von einem Dialog blockiert.")
            }
            if (!service.hasMainTabBar()) {
                TrackerRepository.addLog("Kein Tab-Balken sichtbar (z. B. Chat offen) – gehe zurück")
                service.pressBack()
                delay(900L)
                if (!service.hasMainTabBar()) {
                    service.pressBack()
                    delay(900L)
                }
            }
            var action = service.openMapTab()
            TrackerRepository.addLog("Karte öffnen: ${action.description}")
            delay(2500L)
            if (service.tryDismissPopup()) {
                TrackerRepository.addLog("Hinweis/Tutorial in Snap Map geschlossen")
                delay(900L)
            }
            onMap = service.isMapVisible()
            if (!onMap && service.isSnapchatInForeground()) {
                if (service.tryDismissPopup()) delay(800L)
                if (action == SnapAccessibilityService.MapAction.NOT_FOUND) {
                    TrackerRepository.addLog("Karte-Schaltfläche fehlt – gehe zurück und versuche es erneut")
                    service.pressBack()
                    delay(900L)
                    action = service.openMapTab()
                    TrackerRepository.addLog("Karte öffnen (nach Zurück): ${action.description}")
                    delay(2500L)
                    onMap = service.isMapVisible()
                }
                if (!onMap) {
                    TrackerRepository.addLog("Snap Map noch nicht erkannt – versuche 2× nach rechts wischen")
                    service.swipeRightTwice()
                    delay(2200L)
                    onMap = service.isMapVisible()
                }
                if (!onMap) {
                    val action2 = service.openMapTab()
                    TrackerRepository.addLog("Karte öffnen (2. Versuch): ${action2.description}")
                    delay(2500L)
                    onMap = service.isMapVisible()
                }
            }
            if (onMap) {
                TrackerRepository.addLog("Snap Map ist geöffnet")
            } else {
                TrackerRepository.addLog("Snap Map nicht sicher erkannt. Sichtbar: ${service.visibleTextsPreview()}")
            }
        }

        TrackerRepository.addLog("Warte $MAP_DWELL_SECONDS s auf Standortabruf …")
        delay(MAP_DWELL_SECONDS * 1000L)
        if (!service.isSnapchatInForeground()) {
            TrackerRepository.addLog("Hinweis: Snapchat war während der Wartezeit nicht im Vordergrund (${service.currentWindowPackage() ?: "?"})")
        }
        return if (onMap) {
            RunOutcome.Success
        } else {
            RunOutcome.Warning("Snap Map nicht sicher erkannt – Protokoll prüfen")
        }
    }

    private suspend fun awaitService(): SnapAccessibilityService? {
        repeat(40) {
            SnapAccessibilityService.instance?.let { return it }
            delay(100L)
        }
        return null
    }

    private suspend fun awaitCondition(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            delay(250L)
        }
        return condition()
    }

    private fun cleanupLocation(context: Context) {
        if (!TrackerRepository.isLocationTouched()) return
        if (!LocationController.isEnabled(context)) {
            TrackerRepository.clearLocationTouched()
            return
        }
        if (LocationController.setEnabled(context, false, 2500L)) {
            TrackerRepository.clearLocationTouched()
            TrackerRepository.addLog("Standort wieder ausgeschaltet")
        } else {
            TrackerRepository.addLog("WARNUNG: Standort konnte nicht ausgeschaltet werden")
            Notifications.notifyLocationLeftOn(context)
        }
    }

    private fun recoverLeftoverLocation(context: Context) {
        if (TrackerRepository.state.value.running) return
        val touchedAt = TrackerRepository.locationTouchedAt()
        if (touchedAt <= 0L) return
        if (System.currentTimeMillis() - touchedAt > STALE_LOCATION_MS) {
            TrackerRepository.clearLocationTouched()
            return
        }
        if (LocationController.isEnabled(context)) {
            val ok = LocationController.setEnabled(context, false, 2500L)
            if (ok) {
                TrackerRepository.clearLocationTouched()
                TrackerRepository.addLog("Standort nach unterbrochenem Lauf ausgeschaltet")
            } else {
                TrackerRepository.addLog("WARNUNG: Standort ließ sich nach unterbrochenem Lauf nicht ausschalten")
                Notifications.notifyLocationLeftOn(context)
            }
        } else {
            TrackerRepository.clearLocationTouched()
        }
    }

    private fun scheduleNextRegular(context: Context) {
        val intervalMs = TrackerRepository.state.value.intervalMinutes * 60_000L
        val next = System.currentTimeMillis() + intervalMs
        TrackerRepository.setNextRunAt(next)
        UpdateScheduler.scheduleRegular(context, next)
    }

    fun intervalLabel(minutes: Int): String = when {
        minutes < 60 -> "$minutes Minuten"
        minutes == 60 -> "1 Stunde"
        minutes % 60 == 0 -> "${minutes / 60} Stunden"
        else -> "$minutes Minuten"
    }

    fun formatDateTime(millis: Long): String =
        SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY).format(Date(millis))
}
