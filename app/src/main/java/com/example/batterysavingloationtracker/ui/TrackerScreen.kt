package com.example.batterysavingloationtracker.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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

private val INTERVALS = listOf(30, 60, 120, 180, 360, 720, 1440)

private fun shortIntervalLabel(minutes: Int): String = when {
    minutes < 60 -> "$minutes Min"
    minutes == 60 -> "1 Std"
    minutes % 60 == 0 -> "${minutes / 60} Std"
    else -> "$minutes Min"
}

@Composable
fun TrackerScreen(resumeTick: Int) {
    val context = LocalContext.current
    val state by TrackerRepository.state.collectAsState()
    var localTick by remember { mutableIntStateOf(0) }

    // Re-evaluate setup checks only when returning from system settings or after a permission dialog.
    val setup = remember(resumeTick, localTick) { SetupChecker.check(context) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { localTick++ }

    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 10.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Header()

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
private fun Header() {
    Column(
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            "SNAPCHAT · SNAP MAP",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            "Standort-Update",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            "Batteriesparend: Der Standort ist nur während des kurzen Updates an. Zwischen den Terminen schläft die App.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AutomationCard(state: TrackerUiState, onToggle: (Boolean) -> Unit) {
    val context = LocalContext.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("Automatik", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (state.enabled) {
                            "Aktiv – alle ${UpdateEngine.intervalLabel(state.intervalMinutes)}"
                        } else {
                            "Aus"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (state.enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Switch(checked = state.enabled, onCheckedChange = onToggle)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Intervall", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    INTERVALS.forEach { minutes ->
                        FilterChip(
                            selected = state.intervalMinutes == minutes,
                            onClick = { UpdateEngine.setInterval(context, minutes) },
                            label = { Text(shortIntervalLabel(minutes)) },
                            shape = RoundedCornerShape(12.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                    }
                }
                Text(
                    "Längere Intervalle sparen mehr Akku. 30 Minuten oder 1 Stunde sind gute Standardwerte.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { UpdateEngine.runNow(context) },
                    enabled = !state.running && !state.pendingUnlock,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Jetzt aktualisieren")
                }
                AnimatedVisibility(
                    visible = state.pendingUnlock || state.running,
                    enter = fadeIn() + expandHorizontally(),
                    exit = fadeOut() + shrinkHorizontally()
                ) {
                    OutlinedButton(
                        onClick = { UpdateEngine.cancelCurrent(context) },
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Abbrechen")
                    }
                }
            }
        }
    }
}

@Composable
private fun resultColor(result: String, fallback: Color): Color = when (result) {
    "success" -> MaterialTheme.colorScheme.primary
    "warning" -> MaterialTheme.colorScheme.tertiary
    "error" -> MaterialTheme.colorScheme.error
    else -> fallback
}

@Composable
private fun StatusCard(state: TrackerUiState) {
    val targetAccent = if (state.running) {
        MaterialTheme.colorScheme.primary
    } else {
        resultColor(state.lastResult, MaterialTheme.colorScheme.outline)
    }
    val accent by animateColorAsState(targetValue = targetAccent, label = "statusAccent")

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Status",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                if (state.running || state.pendingUnlock) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = accent
                    )
                }
            }

            Row(verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .padding(top = 7.dp)
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = state.lastStatus,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }

            if (state.enabled && !state.pendingUnlock && !state.running && state.nextRunAt > 0L) {
                InfoRow(
                    label = "Nächstes Update",
                    value = "ca. ${UpdateEngine.formatDateTime(state.nextRunAt)}",
                    valueColor = MaterialTheme.colorScheme.primary
                )
            }
            if (state.lastRunAt > 0L) {
                val label = when (state.lastResult) {
                    "success" -> "Erledigt"
                    "warning" -> "Mit Hinweis"
                    "error" -> "Fehler"
                    else -> "Ausgeführt"
                }
                InfoRow(
                    label = "Letzter Lauf",
                    value = "${UpdateEngine.formatDateTime(state.lastRunAt)} – $label",
                    valueColor = resultColor(state.lastResult, MaterialTheme.colorScheme.onSurfaceVariant)
                )
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, valueColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = valueColor
        )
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
    val requiredReady = setup.accessibility && setup.secureSettings && setup.notifications &&
        setup.snapchatInstalled && setup.snapchatLocation
    val allReady = requiredReady && setup.batteryUnrestricted && setup.exactAlarms

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Einrichtung",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                val (badgeText, badgeContainer, badgeContent) = when {
                    allReady -> Triple(
                        "Alles bereit",
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    requiredReady -> Triple(
                        "Fast bereit",
                        MaterialTheme.colorScheme.secondaryContainer,
                        MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    else -> Triple(
                        "Handlung nötig",
                        MaterialTheme.colorScheme.errorContainer,
                        MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                Surface(shape = RoundedCornerShape(50), color = badgeContainer) {
                    Text(
                        text = badgeText,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeContent
                    )
                }
            }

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
                Column(
                    modifier = Modifier.padding(start = 34.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(12.dp),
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
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (commandCopied) "Kopiert ✓" else "Befehl kopieren")
                    }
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
        Box(
            modifier = Modifier
                .padding(top = 1.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(
                    if (ok) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (ok) "✓" else "✗",
                color = if (ok) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(actionLabel, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun LogCard(state: TrackerUiState) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(state.logs.isNotEmpty()) }
    var copied by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Protokoll",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                    Text(
                        text = state.logs.size.toString(),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Ausblenden" else "Anzeigen")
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
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(12.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            state.logs.asReversed().forEach { line ->
                                Text(
                                    line,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(
                                    ClipData.newPlainText("Update-Protokoll", state.logs.joinToString("\n"))
                                )
                                copied = true
                            },
                            shape = RoundedCornerShape(12.dp)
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
