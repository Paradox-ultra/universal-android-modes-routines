@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.paradox.modesroutines.feature.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.paradox.modesroutines.*
import app.paradox.modesroutines.background.AlarmScheduler
import app.paradox.modesroutines.background.TriggerRegistry
import app.paradox.modesroutines.background.TriggerService
import app.paradox.modesroutines.core.automation.*
import app.paradox.modesroutines.core.common.*
import app.paradox.modesroutines.core.device.CapabilityDetector
import app.paradox.modesroutines.core.device.SecretStore
import app.paradox.modesroutines.core.permissions.PermissionCenter
import app.paradox.modesroutines.feature.discover.Backup
import app.paradox.modesroutines.feature.discover.ImportExport
import app.paradox.modesroutines.feature.routines.Choice
import app.paradox.modesroutines.feature.routines.Hint
import app.paradox.modesroutines.integrations.shizuku.ShizukuDetector
import app.paradox.modesroutines.ui.*
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
private fun screenColumn(pad: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.padding(pad).verticalScroll(rememberScrollState())
            .padding(horizontal = ScreenPadding).padding(bottom = LocalBottomBarSpace.current + 24.dp),
        content = content,
    )
}

@Composable
fun SettingsScreen(nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val theme by Graph.prefs.theme.collectAsStateWithLifecycle()
    val perms = rememberPermissionState()
    var alerts by remember { mutableStateOf(Graph.prefs.failureAlerts) }
    var pendingBackup by remember { mutableStateOf<Backup?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val cs = MaterialTheme.colorScheme
    val tokens = LocalTokens.current

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val json = ImportExport.exportBackup(Graph.repo.allRoutines(), Graph.repo.allModes())
            message = runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }; "Backup saved" }
                .getOrElse { "Backup failed: ${it.message}" }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val text = runCatching { ctx.contentResolver.openInputStream(uri)?.use { s ->
            val bytes = s.readBytes(); if (bytes.size > ImportExport.MAX_IMPORT_CHARS * 2) null else bytes.decodeToString() } }.getOrNull()
        ImportExport.parseBackup(text ?: "").fold({ pendingBackup = it }, { message = it.message ?: "Not a valid backup file" })
    }

    val missing = perms.count { !it.value }
    ScreenScaffold("Settings") { pad ->
        screenColumn(pad) {
            SectionHeader("Appearance")
            SoftCard(padding = PaddingValues(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Triple(ThemePref.SYSTEM, "System", Icons.Rounded.BrightnessAuto), Triple(ThemePref.LIGHT, "Light", Icons.Rounded.LightMode),
                        Triple(ThemePref.DARK, "Dark", Icons.Rounded.DarkMode)).forEach { (t, label, icon) ->
                        PillChip(theme == t, label, { Graph.prefs.setTheme(t) }, icon)
                    }
                }
            }
            SectionHeader("Automation")
            GroupCard(rows = listOf(
                { ListRow("Permission Center", if (missing == 0) "Everything granted" else "$missing not granted · asked only when needed",
                    Icons.Rounded.VerifiedUser, if (missing == 0) tokens.success else cs.primary, onClick = { nav.go(Route.Permissions) }) },
                { ListRow("History & diagnostics", "Every run, why it failed and how to fix it", Icons.Rounded.History, cs.primary, onClick = { nav.go(Route.History) }) },
                { ListRow("Battery & engine health", "How triggers are detected, background limits", Icons.Rounded.MonitorHeart, cs.primary, onClick = { nav.go(Route.Engine) }) },
                { ListRow("Device compatibility", "What this phone supports", Icons.Rounded.PhoneAndroid, cs.primary, onClick = { nav.go(Route.Capabilities) }) },
            ))
            Spacer(Modifier.height(12.dp))
            GroupCard(rows = listOf(
                { ListRow("Variables", "Values stored by routines", Icons.Rounded.DataObject, cs.primary, onClick = { nav.go(Route.Variables) }) },
                { ListRow("Secrets", "Encrypted tokens for web requests", Icons.Rounded.Key, cs.primary, onClick = { nav.go(Route.Secrets) }) },
                { ListRow("Advanced", "Shizuku, ADB and root status", Icons.Rounded.Terminal, cs.primary, onClick = { nav.go(Route.Advanced) }) },
                { ListRow("Failure alerts", "Notify when a routine fails in the background", Icons.Rounded.NotificationImportant, cs.primary, chevron = false,
                    trailing = { SoftSwitch(alerts, { alerts = it; Graph.prefs.failureAlerts = it }) }) },
            ))
            SectionHeader("Personalise")
            GroupCard(rows = listOf(
                { ListRow("Arrange dashboard", "Reorder or hide Home sections", Icons.Rounded.Dashboard, cs.primary, onClick = { nav.go(Route.Dashboard) }) },
            ))
            SectionHeader("Backup")
            SoftCard {
                Text("Modes and routines only — never secrets, history or notification content.", style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TonalButton("Export", { exportLauncher.launch("modes-routines-backup.json") }, Modifier.weight(1f), icon = Icons.Rounded.Upload)
                    TonalButton("Restore", { importLauncher.launch(arrayOf("application/json", "*/*")) }, Modifier.weight(1f), icon = Icons.Rounded.Download)
                }
            }
            SectionHeader("About")
            GroupCard(rows = listOf(
                { ListRow("Privacy", "Local-first: what's stored and what never leaves the phone", Icons.Rounded.Lock, cs.primary, onClick = { nav.go(Route.Privacy) }) },
            ))
            val pkg = remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }
            Spacer(Modifier.height(16.dp))
            Text("Modes & Routines ${pkg.versionName}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }

    pendingBackup?.let { b ->
        val http = b.routines.flatMap { (it.actions + it.elseActions).flattenActions() }.filterIsInstance<HttpAction>()
        AlertDialog(onDismissRequest = { pendingBackup = null }, shape = MaterialTheme.shapes.extraLarge,
            icon = { Icon(Icons.Rounded.Download, null) }, title = { Text("Restore backup?") },
            text = {
                Text("Adds ${b.modes.size} mode(s) and ${b.routines.size} routine(s). Existing items are kept. Restored routines start turned off." +
                    (if (http.isNotEmpty()) "\n\nContains ${http.size} web request(s): " + http.joinToString { it.url } else ""))
            },
            confirmButton = { TextButton(onClick = {
                pendingBackup = null
                scope.launch {
                    b.modes.forEach { Graph.repo.saveMode(ModeDef(0, it.name, it.description, it.icon, it.color, it.priority, true, it.config, false, null)) }
                    val local = Graph.repo.allModes()
                    b.routines.forEach { Graph.repo.saveRoutine(ImportExport.review(it, local).routine) }
                    TriggerRegistry.sync(Graph.app)
                    message = "Restored ${b.modes.size} modes and ${b.routines.size} routines"
                }
            }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { pendingBackup = null }) { Text("Cancel") } })
    }
    message?.let {
        AlertDialog(onDismissRequest = { message = null }, shape = MaterialTheme.shapes.extraLarge,
            confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } }, text = { Text(it) })
    }
}

@Composable
fun PermissionCenterScreen(nav: Nav) {
    val perms = rememberPermissionState()
    val request = rememberPermissionRequester()
    val ctx = LocalContext.current
    val routines by Graph.repo.routines.collectAsStateWithLifecycle(emptyList())
    val modes by Graph.repo.modes.collectAsStateWithLifecycle(emptyList())
    val tokens = LocalTokens.current
    ScreenScaffold("Permission Center", onBack = { nav.back() }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = listPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Hint("Nothing is requested at install. Grant access only for features you use; you can revoke it any time in Android settings.") }
            items(AppPermission.entries.filter { PermissionCenter.isApplicable(it) }) { p ->
                val granted = perms[p] == true
                val users = routines.filter { r -> r.enabled && p in r.requiredPermissions() }.map { it.name } +
                    modes.filter { m -> p in m.config.requiredPermissions() }.map { "${it.name} (mode)" }
                val tint = when { granted -> tokens.success; users.isNotEmpty() -> tokens.warning; else -> MaterialTheme.colorScheme.onSurfaceVariant }
                SoftCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(AppIcons.permission(p), tint, 44.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.title, style = MaterialTheme.typography.titleMedium)
                            Text(if (granted) "Allowed" else "Not allowed", style = MaterialTheme.typography.labelMedium, color = tint)
                        }
                        if (granted) TextButton(onClick = { runCatching { ctx.startActivity(PermissionCenter.settingsIntent(ctx, p)) } }) { Text("Manage") }
                        else PrimaryButton("Allow", { request(p) })
                    }
                    Spacer(Modifier.height(10.dp))
                    KeyValue("Why", p.why)
                    KeyValue("Used for", p.feature)
                    KeyValue("Data", p.dataAccessed)
                    KeyValue("Revoke", p.howToRevoke)
                    if (users.isNotEmpty()) KeyValue("Your automations", users.joinToString())
                    if (!granted && users.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        StatusPill("These automations will fail until this is allowed", tokens.warning)
                    }
                }
            }
        }
    }
}

@Composable
fun CapabilitiesScreen(nav: Nav) {
    val ctx = LocalContext.current
    val perms = rememberPermissionState()
    val info = remember { CapabilityDetector.deviceInfo() }
    val rows = remember(perms) { CapabilityDetector.actions(ctx) + CapabilityDetector.triggers(ctx) + CapabilityDetector.integrations(ctx) }
    val tokens = LocalTokens.current
    ScreenScaffold("Compatibility", onBack = { nav.back() }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = listPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                SoftCard {
                    KeyValue("Manufacturer", info.manufacturer); KeyValue("Model", info.model)
                    KeyValue("Android", "${info.androidVersion} (SDK ${info.sdk})")
                    KeyValue("Brightness range", "0–${Graph.settingsDevice.brightnessMax}")
                    KeyValue("Exact alarms", if (AlarmScheduler.canExact(ctx)) "Allowed" else "Not allowed (inexact fallback)")
                    Spacer(Modifier.height(6.dp))
                    Hint("Statuses come from live checks on this phone. \"Not verified\" means it hasn't been tested on this device model.")
                }
            }
            rows.groupBy { it.category }.forEach { (cat, list) ->
                item { SectionHeader(cat) }
                items(list) { r ->
                    val color = when (r.status) {
                        CapabilityStatus.SUPPORTED -> tokens.success
                        CapabilityStatus.SUPPORTED_WITH_PERMISSION -> if (r.missingPermissions.isEmpty()) tokens.success else tokens.warning
                        CapabilityStatus.RESTRICTED, CapabilityStatus.UNSUPPORTED -> tokens.danger
                        else -> tokens.neutral
                    }
                    SoftCard(padding = PaddingValues(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(r.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            StatusPill(r.status.label, color)
                        }
                        if (r.detail.isNotBlank()) { Spacer(Modifier.height(6.dp)); Hint(r.detail) }
                        if (r.missingPermissions.isNotEmpty()) Text("Needs ${r.missingPermissions.joinToString()}", style = MaterialTheme.typography.bodySmall, color = tokens.warning)
                    }
                }
            }
        }
    }
}

@Composable
private fun statusIcon(s: ExecStatus): ImageVector = when (s) {
    ExecStatus.SUCCESS -> Icons.Rounded.CheckCircle
    ExecStatus.FAILED -> Icons.Rounded.ErrorOutline
    ExecStatus.PARTIAL -> Icons.Rounded.WarningAmber
    ExecStatus.INTERRUPTED -> Icons.Rounded.PauseCircle
    ExecStatus.CANCELLED -> Icons.Rounded.Cancel
    ExecStatus.SKIPPED -> Icons.Rounded.RemoveCircleOutline
}

@Composable
fun HistoryScreen(nav: Nav) {
    val rows by remember { Graph.repo.recentExecutions(500) }.collectAsStateWithLifecycle(emptyList())
    var filter by remember { mutableStateOf("All") }
    var confirmClear by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shown = rows.filter {
        when (filter) {
            "Problems" -> it.report.status in setOf(ExecStatus.FAILED, ExecStatus.PARTIAL, ExecStatus.INTERRUPTED)
            "Skipped" -> it.report.status == ExecStatus.SKIPPED
            "Modes" -> it.report.routineId == null
            else -> true
        }
    }
    ScreenScaffold("History", onBack = { nav.back() }, actions = {
        IconButton(onClick = { confirmClear = true }) { Icon(Icons.Rounded.DeleteSweep, "Clear history") }
    }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = listPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Choice(listOf("All", "Problems", "Skipped", "Modes").map { it to it }, filter) { filter = it } }
            if (shown.isEmpty()) item { EmptyState(Icons.Rounded.History, "Nothing here", "Runs of your modes and routines will appear here.") }
            items(shown, key = { it.id }) { e ->
                val c = statusColor(e.report.status)
                SoftCard(onClick = { nav.go(Route.Execution(e.id)) }, padding = PaddingValues(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(statusIcon(e.report.status), c, 40.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.report.routineName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                            Text(e.report.trigger, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            e.report.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c, maxLines = 2) }
                        }
                        Text(relativeTime(e.report.startTime), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false }, shape = MaterialTheme.shapes.extraLarge,
        icon = { Icon(Icons.Rounded.DeleteSweep, null) }, title = { Text("Clear all history?") },
        text = { Text("Execution logs are deleted permanently. Your modes and routines are not affected.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; scope.launch { Graph.repo.clearHistory() } }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } })
}

/** P2-01: readable timeline of one execution — trigger, conditions, branch, each step, outcome. */
@Composable
fun ExecutionDetailScreen(nav: Nav, id: Long) {
    val row by remember(id) { Graph.repo.execution(id) }.collectAsStateWithLifecycle(null)
    var dev by remember { mutableStateOf(Graph.prefs.developerMode) }
    val tokens = LocalTokens.current
    val cs = MaterialTheme.colorScheme
    ScreenScaffold("Run details", onBack = { nav.back() }) { pad ->
        val r = row?.report ?: return@ScreenScaffold
        screenColumn(pad) {
            val c = statusColor(r.status)
            SoftCard(color = c.copy(alpha = if (tokens.isDark) 0.18f else 0.10f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(statusIcon(r.status), c, 52.dp, strong = true)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.routineName, style = MaterialTheme.typography.titleLarge)
                        Text(r.status.name.lowercase().replaceFirstChar { it.uppercase() } +
                            (if (r.interruptions > 0) " · resumed ${r.interruptions}×" else ""), color = c, style = MaterialTheme.typography.labelLarge)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(r.startTime))} · " +
                    "took ${"%.1f".format((r.endTime - r.startTime) / 1000.0)} s", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            SectionHeader("Timeline")
            val events = buildList {
                add(Triple(Icons.Rounded.Bolt, cs.primary, "Trigger" to r.trigger))
                r.conditionTrace.forEach { add(Triple(Icons.Rounded.FilterAlt, if (it.startsWith("✓")) tokens.success else tokens.danger, "Condition" to it)) }
                if (r.routineId != null && r.branch != "NONE") add(Triple(Icons.Rounded.AltRoute, cs.tertiary, "Branch" to if (r.branch == "THEN") "Conditions met → Then" else "Conditions not met → Else"))
                r.steps.forEach { s ->
                    val (ic, col) = when (s.status) {
                        StepStatus.SUCCESS -> Icons.Rounded.CheckCircle to tokens.success
                        StepStatus.FAILED -> Icons.Rounded.ErrorOutline to tokens.danger
                        StepStatus.SKIPPED -> Icons.Rounded.RemoveCircleOutline to tokens.neutral
                        StepStatus.INFO -> Icons.Rounded.Info to cs.onSurfaceVariant
                    }
                    val detail = s.message + (if (s.attempts > 1) " · ${s.attempts} attempts" else "") + (s.suggestedFix?.let { "\nFix: $it" } ?: "")
                    add(Triple(ic, col, s.action to detail))
                }
                add(Triple(statusIcon(r.status), c, "Outcome" to (r.error ?: r.status.name.lowercase().replaceFirstChar { it.uppercase() })))
            }
            val rail = cs.outlineVariant
            events.forEachIndexed { i, (icon, color, text) ->
                Row(Modifier.fillMaxWidth().drawBehind {
                    if (i < events.lastIndex) drawLine(rail, Offset(18.dp.toPx(), 40.dp.toPx()), Offset(18.dp.toPx(), size.height + 4.dp.toPx()), 2.dp.toPx())
                }.padding(bottom = 14.dp)) {
                    IconBadge(icon, color, 36.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f).padding(top = 2.dp)) {
                        Text(text.first, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(text.second, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            GroupCard(rows = listOf({
                ListRow("Developer diagnostics", "Show the raw (redacted) JSON", Icons.Rounded.Code, cs.primary, chevron = false,
                    trailing = { SoftSwitch(dev, { dev = it; Graph.prefs.developerMode = it }) })
            }))
            if (dev) {
                Spacer(Modifier.height(12.dp))
                SoftCard(color = cs.surfaceContainerHigh) {
                    Text(PrettyJson.encodeToString(ExecutionReport.serializer(), r), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun EngineHealthScreen(nav: Nav) {
    val ctx = LocalContext.current
    val perms = rememberPermissionState()
    val request = rememberPermissionRequester()
    var owners by remember { mutableStateOf<List<Pair<String, Trigger>>>(emptyList()) }
    LaunchedEffect(Unit) { owners = TriggerRegistry.owners() }
    val alarms = remember(owners) { AlarmScheduler.scheduled(ctx) }
    val inProgress by Graph.repo.activeRunCount.collectAsStateWithLifecycle(0)
    val tokens = LocalTokens.current
    val cs = MaterialTheme.colorScheme
    val battOk = perms[AppPermission.BATTERY_UNRESTRICTED] == true
    val needService = TriggerRegistry.listenerTriggerCount > 0
    val serviceRunning = TriggerService.isRunning(ctx)
    ScreenScaffold("Engine health", onBack = { nav.back() }) { pad ->
        screenColumn(pad) {
            GroupCard(rows = listOf(
                { ListRow("Listener service",
                    when { !needService -> "Not needed — no screen, charger, battery, headset or Wi-Fi triggers"
                        serviceRunning -> "Running for ${TriggerRegistry.listenerTriggerCount} trigger(s)"
                        else -> "Needed but not running" + (TriggerRegistry.serviceStartError?.let { " · $it" } ?: "") },
                    Icons.Rounded.Sensors, if (!needService || serviceRunning) tokens.success else tokens.danger, chevron = false) },
                { ListRow("Routines in progress", if (inProgress == 0) "None" else "$inProgress run(s) saved and resumable after a restart",
                    Icons.Rounded.PendingActions, cs.primary, chevron = false) },
                { ListRow("Scheduled alarms", "${alarms.size}" + (alarms.values.minOrNull()?.let {
                    " · next ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))}" } ?: ""),
                    Icons.Rounded.Alarm, cs.primary, chevron = false) },
                { ListRow("Exact timing", if (AlarmScheduler.canExact(ctx)) "Allowed" else "Not allowed — time triggers may be a few minutes late",
                    Icons.Rounded.Schedule, if (AlarmScheduler.canExact(ctx)) tokens.success else tokens.warning, chevron = false) },
                { ListRow("Battery", if (battOk) "Unrestricted" else "Optimised — your phone may delay or stop triggers", Icons.Rounded.BatteryChargingFull,
                    if (battOk) tokens.success else tokens.warning, onClick = if (battOk) null else ({ request(AppPermission.BATTERY_UNRESTRICTED) })) },
            ))
            SectionHeader("Your phone")
            SoftCard { Text(CapabilityDetector.oemGuidance(), style = MaterialTheme.typography.bodyMedium) }
            SectionHeader("How each trigger is detected")
            if (owners.isEmpty()) Hint("No triggers enabled — the app uses no background resources.")
            TriggerMechanism.entries.forEach { m ->
                val list = owners.filter { it.second.mechanism() == m }
                if (list.isNotEmpty()) SoftCard(Modifier.padding(vertical = 5.dp)) {
                    Text(m.label, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    list.forEach { (_, t) ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                            Icon(AppIcons.trigger(t), null, Modifier.size(18.dp), tint = cs.primary)
                            Spacer(Modifier.width(10.dp))
                            Text(t.describe(Graph.names), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            SectionHeader("Battery design")
            Hint("No polling. Time triggers use AlarmManager; Bluetooth and boot use system broadcasts; notifications use the system listener. " +
                "Screen, charger, battery level, headset and Wi-Fi events only reach a running component, so a small foreground service runs " +
                "only while such a trigger is enabled. Running routines are saved after every step and resumed by an alarm if Android stops the app. GPS is never used.")
        }
    }
}

@Composable
fun AdvancedScreen(nav: Nav) {
    val ctx = LocalContext.current
    val s = remember { ShizukuDetector.status(ctx) }
    val cs = MaterialTheme.colorScheme
    ScreenScaffold("Advanced", onBack = { nav.back() }) { pad ->
        screenColumn(pad) {
            Hint("Everything in this app works without Shizuku, ADB or root. Privileged commands are never run silently.")
            SectionHeader("Shizuku")
            SoftCard {
                KeyValue("Installed", if (s.installed) "Yes (${s.versionName})" else "No")
                KeyValue("Integration", "Detection only in this build")
                Spacer(Modifier.height(6.dp)); Hint(s.summary)
            }
            SectionHeader("Wireless debugging (ADB) guide")
            SoftCard {
                Text("Some settings (airplane mode, grayscale) need WRITE_SECURE_SETTINGS, which only ADB can grant. This build does not use it yet; for reference:",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                SoftCard(color = cs.surfaceContainerHigh, padding = PaddingValues(14.dp)) {
                    Text("1. About phone › tap Build number 7×\n2. Developer options › Wireless debugging › On\n" +
                        "3. adb pair <ip:port>, then adb connect <ip:port>\n4. adb shell pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS",
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            }
            SectionHeader("Root")
            SoftCard { Text("Root integration is not implemented. The app never calls su.") }
        }
    }
}

@Composable
fun SecretsScreen(nav: Nav) {
    var names by remember { mutableStateOf(Graph.secrets.names()) }
    var name by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    val cs = MaterialTheme.colorScheme
    ScreenScaffold("Secrets", onBack = { nav.back() }) { pad ->
        screenColumn(pad) {
            Hint("Encrypted with an Android Keystore key. Use in web requests as {{secret:name}} — only sent over https, masked in history, never exported.")
            Spacer(Modifier.height(12.dp))
            if (names.isEmpty()) EmptyState(Icons.Rounded.Key, "No secrets yet", "Add an API token below to use it in a web request.")
            else GroupCard(rows = names.map { n -> @Composable {
                ListRow("{{secret:$n}}", "Encrypted", Icons.Rounded.Key, cs.primary, chevron = false, trailing = {
                    IconButton(onClick = { Graph.secrets.delete(n); names = Graph.secrets.names() }) { Icon(Icons.Rounded.DeleteOutline, "Delete $n") }
                })
            } })
            SectionHeader("Add a secret")
            SoftTextField(name, { name = it.filter { c -> c.isLetterOrDigit() || c in "_-" } }, "Name")
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(value, { value = it }, label = { Text("Value") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = PasswordVisualTransformation(), shape = MaterialTheme.shapes.medium, colors = softFieldColors())
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Save secret", {
                Graph.secrets.put(name, value); name = ""; value = ""; names = Graph.secrets.names()
            }, enabled = name.isNotBlank() && value.isNotBlank(), icon = Icons.Rounded.Lock)
        }
    }
}

@Composable
fun VariablesScreen(nav: Nav) {
    val vars by Graph.repo.variables.collectAsStateWithLifecycle(emptyList())
    var secretNames by remember { mutableStateOf(Graph.secrets.secretVariableNames()) }
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    ScreenScaffold("Variables", onBack = { nav.back() }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = listPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (vars.isEmpty() && secretNames.isEmpty()) item {
                EmptyState(Icons.Rounded.DataObject, "No variables yet", "Use \"Set variable\" or \"Math on variable\" actions. Mark a variable secret to encrypt it.")
            }
            items(vars, key = { it.name }) { v ->
                SoftCard(padding = PaddingValues(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Rounded.DataObject, cs.primary, 38.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("{${v.name}}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                            Text(v.value.take(200), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                        IconButton(onClick = { scope.launch { Graph.repo.deleteVariable(v.name) } }) { Icon(Icons.Rounded.DeleteOutline, "Delete") }
                    }
                }
            }
            items(secretNames, key = { "secret-$it" }) { n ->
                SoftCard(padding = PaddingValues(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Rounded.Lock, LocalTokens.current.warning, 38.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("{$n}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                            Text("Secret · encrypted · value hidden", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                        IconButton(onClick = { Graph.secrets.delete(SecretStore.VAR_PREFIX + n); secretNames = Graph.secrets.secretVariableNames() }) {
                            Icon(Icons.Rounded.DeleteOutline, "Delete")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DashboardLayoutScreen(nav: Nav) {
    val sections by Graph.prefs.dashboard.collectAsStateWithLifecycle()
    ScreenScaffold("Arrange dashboard", onBack = { nav.back() }) { pad ->
        screenColumn(pad) {
            Hint("Reorder or hide sections of the Home screen.")
            Spacer(Modifier.height(12.dp))
            GroupCard(rows = sections.mapIndexed { i, (name, visible) -> @Composable {
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    IconButton(enabled = i > 0, onClick = { Graph.prefs.setDashboard(sections.toMutableList().apply { add(i - 1, removeAt(i)) }) }) {
                        Icon(Icons.Rounded.KeyboardArrowUp, "Move $name up")
                    }
                    IconButton(enabled = i < sections.lastIndex, onClick = { Graph.prefs.setDashboard(sections.toMutableList().apply { add(i + 1, removeAt(i)) }) }) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "Move $name down")
                    }
                    SoftSwitch(visible, { v -> Graph.prefs.setDashboard(sections.toMutableList().apply { this[i] = name to v }) })
                }
            } })
        }
    }
}

@Composable
fun PrivacyScreen(nav: Nav) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    ScreenScaffold("Privacy", onBack = { nav.back() }) { pad ->
        screenColumn(pad) {
            listOf(
                Triple(Icons.Rounded.PhoneAndroid, "Local-first", "Modes, routines, variables and history stay in this app's private storage. No account, cloud, analytics or tracking."),
                Triple(Icons.Rounded.Notifications, "Notification content", "Matched in memory only for notification triggers. Never stored, logged or uploaded; history records only the app."),
                Triple(Icons.Rounded.LocationOn, "Location", "Used only so Android reveals the Wi-Fi network name. The app never asks for your GPS position."),
                Triple(Icons.Rounded.Language, "Network", "Only web requests you create, only to public addresses unless you allow your local network, secrets only over https."),
                Triple(Icons.Rounded.Key, "Secrets", "Keystore-encrypted, masked in history, excluded from exports and backups."),
                Triple(Icons.Rounded.FileDownload, "Imports", "Treated as untrusted: you review everything first; imported routines start turned off and never grant permissions."),
                Triple(Icons.Rounded.CloudOff, "Cloud backup", "Android cloud backup is disabled. Use Export backup to keep a local file."),
            ).forEach { (icon, title, body) ->
                SoftCard(Modifier.padding(vertical = 5.dp)) {
                    Row {
                        IconBadge(icon, cs.primary, 40.dp)
                        Spacer(Modifier.width(14.dp))
                        Column { Text(title, style = MaterialTheme.typography.titleSmall); Text(body, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
                    }
                }
            }
            TextButton(onClick = {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Paradox-ultra/universal-android-modes-routines/blob/main/docs/PRIVACY.md"))) }
            }) { Text("Read the full privacy policy") }
        }
    }
}
