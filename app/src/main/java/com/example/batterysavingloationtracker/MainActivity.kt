package com.example.batterysavingloationtracker

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.batterysavingloationtracker.core.SetupChecker
import com.example.batterysavingloationtracker.core.UpdateEngine
import com.example.batterysavingloationtracker.data.TrackerRepository
import com.example.batterysavingloationtracker.data.TrackerUiState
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
    }
}

private val INTERVALS = listOf(30, 60, 120, 180, 360, 720, 1440)

@Composable
fun TrackerScreen(resumeTick: Int) {
    val context = LocalContext.current
    val state by TrackerRepository.state.collectAsState()
    var localTick by remember { mutableIntStateOf(0) }

    // Re-evaluate setup checks when returning from system settings or after a permission dialog.
    val setup = run {
        @Suppress("UNUSED_VARIABLE")
        val trigger = resumeTick + localTick
        SetupChecker.check(context)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { localTick++ }

    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Snapchat Standort-Update", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Batteriesparend: Der Standort ist nur während des kurzen Updates an. Zwischen den Terminen schläft die App.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            AutomationCard(
                state = state,
                onToggle = { checked ->
                    UpdateEngine.setEnabled(context, checked)
                    if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            )

            StatusCard(state)

            SetupCard(
                setup = setup,
                context = context,
                onRequestNotifications = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        launchSafely(
                            context,
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        )
                    }
                },
                onCopied = { localTick++ }
            )

            LogCard(state)
        }
    }
}

@Composable
private fun AutomationCard(state: TrackerUiState, onToggle: (Boolean) -> Unit) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Automatik", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (state.enabled) {
                            "Ein – Update alle ${UpdateEngine.intervalLabel(state.intervalMinutes)}"
                        } else {
                            "Aus"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Switch(checked = state.enabled, onCheckedChange = onToggle)
            }

            HorizontalDivider()

            Text("Intervall", style = MaterialTheme.typography.titleSmall)
            Box {
                OutlinedButton(onClick = { menuOpen = true }) {
                    Text("Alle ${UpdateEngine.intervalLabel(state.intervalMinutes)}  ▾")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    INTERVALS.forEach { minutes ->
                        DropdownMenuItem(
                            text = { Text(UpdateEngine.intervalLabel(minutes)) },
                            onClick = {
                                menuOpen = false
                                UpdateEngine.setInterval(context, minutes)
                            }
                        )
                    }
                }
            }
            Text(
                "Ein längeres Intervall spart mehr Akku. 30 Minuten oder 1 Stunde sind gute Standardwerte.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { UpdateEngine.runNow(context) },
                    enabled = !state.running && !state.pendingUnlock
                ) {
                    Text("Jetzt aktualisieren")
                }
                if (state.pendingUnlock || state.running) {
                    OutlinedButton(onClick = { UpdateEngine.cancelCurrent(context) }) {
                        Text("Abbrechen")
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(state: TrackerUiState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Status", style = MaterialTheme.typography.titleMedium)
            Text(state.lastStatus, style = MaterialTheme.typography.bodyLarge)
            if (state.enabled && !state.pendingUnlock && state.nextRunAt > 0L) {
                Text(
                    "Nächstes Update: ca. ${UpdateEngine.formatDateTime(state.nextRunAt)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (state.lastRunAt > 0L) {
                val label = when (state.lastResult) {
                    "success" -> "Erledigt"
                    "warning" -> "Mit Hinweis"
                    "error" -> "Fehler"
                    else -> "Ausgeführt"
                }
                val color = when (state.lastResult) {
                    "success" -> MaterialTheme.colorScheme.primary
                    "warning" -> MaterialTheme.colorScheme.tertiary
                    "error" -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Text(
                    "Letzter Lauf: ${UpdateEngine.formatDateTime(state.lastRunAt)} – $label",
                    style = MaterialTheme.typography.bodySmall,
                    color = color
                )
            }
        }
    }
}

@Composable
private fun SetupCard(
    setup: SetupChecker.Status,
    context: Context,
    onRequestNotifications: () -> Unit,
    onCopied: () -> Unit
) {
    var commandCopied by remember { mutableStateOf(false) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Einrichtung", style = MaterialTheme.typography.titleMedium)

            SetupRow(
                ok = setup.accessibility,
                title = "Bedienungshilfe",
                subtitle = if (setup.accessibility) {
                    "Aktiv – öffnet Snapchat und tippt auf die Karte."
                } else {
                    "Noch nicht aktiv. Wird benötigt, um Snapchat zu öffnen und die Karte aufzurufen."
                },
                actionLabel = if (setup.accessibility) null else "Aktivieren",
                onAction = { launchSafely(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            )

            SetupRow(
                ok = setup.secureSettings,
                title = "Standort-Recht (ADB)",
                subtitle = if (setup.secureSettings) {
                    "Erteilt – die App darf den Standort kurz ein- und ausschalten."
                } else {
                    "Einmalig mit ADB erteilen (USB-Debugging oder Wireless Debugging):"
                }
            )
            if (!setup.secureSettings) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectionContainer {
                        Text(
                            SetupChecker.GRANT_COMMAND,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                OutlinedButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("ADB-Befehl", SetupChecker.GRANT_COMMAND))
                        commandCopied = true
                        onCopied()
                    }
                ) {
                    Text(if (commandCopied) "Kopiert ✓" else "Befehl kopieren")
                }
            }

            SetupRow(
                ok = setup.notifications,
                title = "Benachrichtigungen",
                subtitle = if (setup.notifications) {
                    "Erlaubt – die Vorwarnung mit „5 Min. später“ kann erscheinen."
                } else {
                    "Nötig für die Vorwarnung. Ohne Benachrichtigungen wird kein Update ausgeführt."
                },
                actionLabel = if (setup.notifications) null else "Erlauben",
                onAction = onRequestNotifications
            )

            SetupRow(
                ok = setup.snapchatInstalled,
                title = "Snapchat",
                subtitle = if (setup.snapchatInstalled) {
                    "Installiert."
                } else {
                    "Snapchat ist nicht installiert."
                },
                actionLabel = if (setup.snapchatInstalled) null else "Installieren",
                onAction = { openSnapchatStore(context) }
            )

            if (setup.snapchatInstalled) {
                SetupRow(
                    ok = setup.snapchatLocation,
                    title = "Snapchat-Standortberechtigung",
                    subtitle = if (setup.snapchatLocation) {
                        "Erteilt. Am besten „Beim Verwenden der App“ und Snap Map einmal öffnen (Ghost Mode aus, falls Freunde dich sehen sollen)."
                    } else {
                        "Snapchat braucht „Beim Verwenden der App“. Danach Snap Map einmal öffnen."
                    },
                    actionLabel = if (setup.snapchatLocation) null else "Snapchat-Rechte",
                    onAction = {
                        launchSafely(
                            context,
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${SetupChecker.SNAP_PACKAGE}")
                            )
                        )
                    }
                )
            }

            SetupRow(
                ok = setup.batteryUnrestricted,
                title = "Akku-Optimierung",
                subtitle = if (setup.batteryUnrestricted) {
                    "Ausgenommen – Alarme werden nicht verzögert."
                } else {
                    "Empfohlen: App ausnehmen, damit Updates zuverlässig starten (besonders bei Samsung/Xiaomi)."
                },
                actionLabel = if (setup.batteryUnrestricted) null else "Öffnen",
                onAction = { openBatterySettings(context) }
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SetupRow(
                    ok = setup.exactAlarms,
                    title = "Exakte Alarme",
                    subtitle = if (setup.exactAlarms) {
                        "Erlaubt – Updates starten pünktlich."
                    } else {
                        "Optional: Ohne diese Option können Updates einige Minuten später starten."
                    },
                    actionLabel = if (setup.exactAlarms) null else "Erlauben",
                    onAction = {
                        launchSafely(
                            context,
                            Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun SetupRow(
    ok: Boolean,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
        Text(
            if (ok) "✓" else "✗",
            color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(end = 10.dp, top = 2.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun LogCard(state: TrackerUiState) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(state.logs.isNotEmpty()) }
    var copied by remember { mutableStateOf(false) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Protokoll",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Ausblenden" else "Anzeigen (${state.logs.size})")
                }
            }
            if (expanded) {
                if (state.logs.isEmpty()) {
                    Text(
                        "Noch keine Einträge.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(8.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            state.logs.asReversed().forEach { line ->
                                Text(
                                    line,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(
                                    ClipData.newPlainText("Update-Protokoll", state.logs.joinToString("\n"))
                                )
                                copied = true
                            }
                        ) {
                            Text(if (copied) "Kopiert ✓" else "Kopieren")
                        }
                        TextButton(onClick = { TrackerRepository.clearLogs() }) {
                            Text("Leeren")
                        }
                    }
                    Text(
                        "Das Protokoll hilft bei der Fehlersuche, falls Snap Map nicht erkannt wird.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private fun launchSafely(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Throwable) {
        // Some manufacturers block certain settings intents. Nothing else to do here.
    }
}

private fun openSnapchatStore(context: Context) {
    val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${SetupChecker.SNAP_PACKAGE}"))
    try {
        context.startActivity(market.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Throwable) {
        launchSafely(
            context,
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=${SetupChecker.SNAP_PACKAGE}")
            )
        )
    }
}

private fun openBatterySettings(context: Context) {
    val request = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}")
    )
    try {
        context.startActivity(request.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Throwable) {
        launchSafely(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
}
