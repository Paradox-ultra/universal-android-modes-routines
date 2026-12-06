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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.paradox.modesroutines.*
import app.paradox.modesroutines.background.AlarmScheduler
import app.paradox.modesroutines.background.TriggerRegistry
import app.paradox.modesroutines.background.TriggerService
import app.paradox.modesroutines.core.automation.*
import app.paradox.modesroutines.core.common.*
import app.paradox.modesroutines.core.device.CapabilityDetector
import app.paradox.modesroutines.core.permissions.PermissionCenter
import app.paradox.modesroutines.feature.discover.Backup
import app.paradox.modesroutines.feature.discover.ImportExport
import app.paradox.modesroutines.feature.routines.Choice
import app.paradox.modesroutines.feature.routines.Hint
import app.paradox.modesroutines.feature.routines.ReportBody
import app.paradox.modesroutines.integrations.shizuku.ShizukuDetector
import app.paradox.modesroutines.ui.*
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
private fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    AppCard(Modifier.padding(vertical = 4.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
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
        val text = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
        ImportExport.parseBackup(text ?: "").fold({ pendingBackup = it }, { message = "Not a valid backup file" })
    }

    val missing = perms.count { !it.value }
    ScreenScaffold("Settings") { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            SectionLabel("Appearance")
            Choice(listOf(ThemePref.SYSTEM to "Follow system", ThemePref.LIGHT to "Light", ThemePref.DARK to "Dark"), theme) { Graph.prefs.setTheme(it) }
            SectionLabel("Automation")
            NavRow("Permission Center", if (missing == 0) "All permissions granted" else "$missing not granted · granted only when a feature needs them") { nav.go(Route.Permissions) }
            NavRow("History & diagnostics", "Every run, why it failed and how to fix it") { nav.go(Route.History) }
            NavRow("Battery & engine health", "How triggers are detected, OEM background limits") { nav.go(Route.Engine) }
            NavRow("Device compatibility", "What this phone supports, restricted features") { nav.go(Route.Capabilities) }
            NavRow("Variables", "Values stored by routines") { nav.go(Route.Variables) }
            NavRow("Secrets", "Encrypted tokens for HTTP actions") { nav.go(Route.Secrets) }
            NavRow("Advanced: Shizuku, ADB, root", "Optional integrations and their status") { nav.go(Route.Advanced) }
            AppCard(Modifier.padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Failure alerts", style = MaterialTheme.typography.titleMedium)
                        Text("Notify when a routine fails in the background", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(alerts, { alerts = it; Graph.prefs.failureAlerts = it })
                }
            }
            SectionLabel("Dashboard")
            NavRow("Arrange dashboard", "Reorder or hide Home sections") { nav.go(Route.Dashboard) }
            SectionLabel("Backup")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { exportLauncher.launch("modes-routines-backup.json") }) { Text("Export backup") }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) }) { Text("Restore backup") }
            }
            Hint("Backups contain modes and routines only — no secrets, history or notification content.")
            SectionLabel("About")
            NavRow("Privacy", "Local-first; what is stored and what never leaves the phone") { nav.go(Route.Privacy) }
            val pkg = remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }
            Hint("Version ${pkg.versionName} · ${ctx.packageName}")
        }
    }

    pendingBackup?.let { b ->
        val http = b.routines.flatMap { (it.actions + it.elseActions).flattenActions() }.filterIsInstance<HttpAction>()
        AlertDialog(onDismissRequest = { pendingBackup = null }, title = { Text("Restore backup?") },
            text = {
                Text("Adds ${b.modes.size} mode(s) and ${b.routines.size} routine(s). Existing items are kept. Restored routines start disabled." +
                    (if (http.isNotEmpty()) "\n\nContains ${http.size} network request(s): " + http.joinToString { it.url } else ""))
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
    message?.let { AlertDialog(onDismissRequest = { message = null }, confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } }, text = { Text(it) }) }
}

@Composable
fun PermissionCenterScreen(nav: Nav) {
    val perms = rememberPermissionState()
    val request = rememberPermissionRequester()
    val ctx = LocalContext.current
    val routines by Graph.repo.routines.collectAsStateWithLifecycle(emptyList())
    val modes by Graph.repo.modes.collectAsStateWithLifecycle(emptyList())
    ScreenScaffold("Permission Center", onBack = { nav.back() }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Hint("Nothing is requested at install. Grant access only for features you use; revoke any time in Android settings.") }
            items(AppPermission.entries.filter { PermissionCenter.isApplicable(it) }) { p ->
                val granted = perms[p] == true
                val users = routines.filter { r -> p in r.requiredPermissions() }.map { it.name } +
                    modes.filter { m -> p in m.config.requiredPermissions() }.map { "${it.name} (mode)" }
                AppCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(if (granted) StatusColors.success else if (users.isNotEmpty()) StatusColors.failed else StatusColors.neutral, if (granted) "Granted" else "Not granted")
                        Text(p.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 10.dp))
                        if (granted) TextButton(onClick = { runCatching { ctx.startActivity(PermissionCenter.settingsIntent(ctx, p)) } }) { Text("Manage") }
                        else Button(onClick = { request(p) }) { Text("Grant") }
                    }
                    KeyValue("Why", p.why)
                    KeyValue("Used by", p.feature)
                    KeyValue("Data accessed", p.dataAccessed)
                    KeyValue("Revoke", p.howToRevoke)
                    if (users.isNotEmpty()) KeyValue("Your automations", users.joinToString())
                    if (!granted && users.isNotEmpty()) Text("These automations will fail until access is granted.", color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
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
    ScreenScaffold("Device compatibility", onBack = { nav.back() }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                AppCard {
                    KeyValue("Manufacturer", info.manufacturer); KeyValue("Brand", info.brand); KeyValue("Model", info.model)
                    KeyValue("Android", "${info.androidVersion} (SDK ${info.sdk})")
                    KeyValue("Brightness range", "0–${Graph.settingsDevice.brightnessMax}")
                    KeyValue("Exact alarms", if (AlarmScheduler.canExact(ctx)) "Allowed" else "Not allowed (inexact fallback)")
                }
            }
            rows.groupBy { it.category }.forEach { (cat, list) ->
                item { SectionLabel(cat) }
                items(list) { r ->
                    AppCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(r.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            val color = when (r.status) {
                                CapabilityStatus.SUPPORTED -> StatusColors.success
                                CapabilityStatus.SUPPORTED_WITH_PERMISSION -> if (r.missingPermissions.isEmpty()) StatusColors.success else StatusColors.partial
                                CapabilityStatus.RESTRICTED, CapabilityStatus.UNSUPPORTED -> StatusColors.failed
                                else -> StatusColors.neutral
                            }
                            StatusDot(color, r.status.label)
                            Text(r.status.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp))
                        }
                        if (r.detail.isNotBlank()) Hint(r.detail)
                        if (r.missingPermissions.isNotEmpty()) Text("Missing: ${r.missingPermissions.joinToString()}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
fun HistoryScreen(nav: Nav) {
    val rows by remember { Graph.repo.recentExecutions(500) }.collectAsStateWithLifecycle(emptyList())
    var filter by remember { mutableStateOf("All") }
    var confirmClear by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shown = rows.filter {
        when (filter) {
            "Failed" -> it.report.status == ExecStatus.FAILED || it.report.status == ExecStatus.PARTIAL
            "Skipped" -> it.report.status == ExecStatus.SKIPPED
            "Modes" -> it.report.routineId == null
            else -> true
        }
    }
    ScreenScaffold("History & diagnostics", onBack = { nav.back() }, actions = {
        IconButton(onClick = { confirmClear = true }) { Icon(Icons.Filled.Delete, "Clear history") }
    }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Choice(listOf("All", "Failed", "Skipped", "Modes").map { it to it }, filter) { filter = it } }
            if (shown.isEmpty()) item { Hint("No entries.") }
            items(shown, key = { it.id }) { e ->
                AppCard(onClick = { nav.go(Route.Execution(e.id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(statusColor(e.report.status), e.report.status.name)
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(e.report.routineName, style = MaterialTheme.typography.titleSmall)
                            Text("${e.report.status.name} · ${e.report.trigger}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            e.report.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
                        }
                        Text(relativeTime(e.report.startTime), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("Clear all history?") },
        text = { Text("Execution logs are deleted permanently. Routines and modes are not affected.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; scope.launch { Graph.repo.clearHistory() } }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } })
}

@Composable
fun ExecutionDetailScreen(nav: Nav, id: Long) {
    val row by remember(id) { Graph.repo.execution(id) }.collectAsStateWithLifecycle(null)
    var dev by remember { mutableStateOf(Graph.prefs.developerMode) }
    ScreenScaffold("Execution", onBack = { nav.back() }) { pad ->
        val r = row?.report ?: return@ScreenScaffold
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            AppCard {
                KeyValue("Routine", r.routineName)
                KeyValue("Status", r.status.name)
                KeyValue("Trigger", r.trigger)
                KeyValue("Started", DateFormat.getDateTimeInstance().format(Date(r.startTime)))
                KeyValue("Duration", "${(r.endTime - r.startTime) / 1000.0} s")
                r.error?.let { KeyValue("Result", it) }
                r.steps.firstOrNull { it.status == StepStatus.FAILED }?.suggestedFix?.let { KeyValue("Suggested fix", it) }
            }
            Spacer(Modifier.height(12.dp))
            AppCard { ReportBody(r) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                Text("Developer diagnostics (raw JSON)", Modifier.weight(1f))
                Switch(dev, { dev = it; Graph.prefs.developerMode = it })
            }
            if (dev) AppCard {
                Text(PrettyJson.encodeToString(ExecutionReport.serializer(), r), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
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
    ScreenScaffold("Battery & engine health", onBack = { nav.back() }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            AppCard {
                KeyValue("Listener service", if (TriggerService.isRunning(ctx)) "Running (${TriggerRegistry.listenerTriggerCount} trigger(s))"
                    else if (TriggerRegistry.listenerTriggerCount > 0) "Needed but not running" else "Not needed")
                KeyValue("Scheduled alarms", alarms.size.toString())
                KeyValue("Next alarm", alarms.values.minOrNull()?.let { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it)) } ?: "—")
                KeyValue("Exact timing", if (AlarmScheduler.canExact(ctx)) "Yes" else "No — may be delayed by a few minutes")
                KeyValue("Notification triggers", if (TriggerRegistry.notificationTriggersActive) "Active" else "Off")
                KeyValue("Battery optimisation", if (perms[AppPermission.BATTERY_UNRESTRICTED] == true) "Unrestricted" else "Optimised (may delay triggers)")
            }
            if (perms[AppPermission.BATTERY_UNRESTRICTED] != true) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = { request(AppPermission.BATTERY_UNRESTRICTED) }) { Text("Open battery optimisation settings") }
            }
            SectionLabel("Your device")
            AppCard { Text(CapabilityDetector.oemGuidance()) }
            SectionLabel("How each trigger is detected")
            TriggerMechanism.entries.forEach { m ->
                val list = owners.filter { it.second.mechanism() == m }
                if (list.isNotEmpty()) AppCard(Modifier.padding(vertical = 4.dp)) {
                    Text(m.label, style = MaterialTheme.typography.titleSmall)
                    list.forEach { Text("• ${it.second.describe(Graph.names)}", style = MaterialTheme.typography.bodySmall) }
                }
            }
            if (owners.isEmpty()) Hint("No triggers enabled — the app uses no background resources.")
            SectionLabel("Battery design")
            Hint("No polling: time triggers use AlarmManager, Bluetooth and boot use system broadcasts, notifications use the system listener. " +
                "Screen, charger, battery level, headset and Wi-Fi events can only be received by a running component, so a minimal foreground " +
                "service runs only while such a trigger is enabled. GPS is never used.")
        }
    }
}

@Composable
fun AdvancedScreen(nav: Nav) {
    val ctx = LocalContext.current
    val s = remember { ShizukuDetector.status(ctx) }
    ScreenScaffold("Advanced integrations", onBack = { nav.back() }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Hint("Everything in this app works without Shizuku, ADB or root. Privileged commands are never run silently.")
            SectionLabel("Shizuku")
            AppCard {
                KeyValue("Installed", if (s.installed) "Yes (${s.versionName})" else "No")
                KeyValue("Integration", "Not implemented in this build (detection only)")
                Hint(s.summary)
            }
            SectionLabel("ADB (wireless debugging) guide")
            AppCard {
                Text("Some settings (airplane mode, grayscale, secure settings) need WRITE_SECURE_SETTINGS, which only ADB can grant. " +
                    "This build does not use it yet; the steps below are for reference:", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Text("1. Settings › About phone › tap Build number 7× to enable Developer options.\n" +
                    "2. Developer options › Wireless debugging › On.\n" +
                    "3. On a computer with platform-tools: adb pair <ip:port> then adb connect <ip:port>.\n" +
                    "4. adb shell pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS",
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
            SectionLabel("Root")
            AppCard { Text("Root integration is not implemented. The app never calls su.") }
        }
    }
}

@Composable
fun SecretsScreen(nav: Nav) {
    var names by remember { mutableStateOf(Graph.secrets.names()) }
    var name by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    ScreenScaffold("Secrets", onBack = { nav.back() }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Hint("Encrypted with an Android Keystore key. Reference in HTTP actions as {{secret:name}}. Never exported or backed up.")
            Spacer(Modifier.height(8.dp))
            names.forEach { n ->
                AppCard(Modifier.padding(vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("{{secret:$n}}", fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                        IconButton(onClick = { Graph.secrets.delete(n); names = Graph.secrets.names() }) { Icon(Icons.Filled.Delete, "Delete $n") }
                    }
                }
            }
            SectionLabel("Add secret")
            OutlinedTextField(name, { name = it.filter { c -> c.isLetterOrDigit() || c in "_.-" } }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value, { value = it }, label = { Text("Value") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            Button(enabled = name.isNotBlank() && value.isNotBlank(), modifier = Modifier.padding(top = 8.dp), onClick = {
                Graph.secrets.put(name, value); name = ""; value = ""; names = Graph.secrets.names()
            }) { Text("Save secret") }
        }
    }
}

@Composable
fun VariablesScreen(nav: Nav) {
    val vars by Graph.repo.variables.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    ScreenScaffold("Variables", onBack = { nav.back() }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (vars.isEmpty()) item { Hint("No variables yet. Use \"Set variable\" or \"Math on variable\" actions.") }
            items(vars, key = { it.name }) { v ->
                AppCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("{${v.name}}", fontFamily = FontFamily.Monospace)
                            Text(v.value.take(200), style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { scope.launch { Graph.repo.deleteVariable(v.name) } }) { Icon(Icons.Filled.Delete, "Delete") }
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
        Column(Modifier.padding(pad).padding(horizontal = 16.dp)) {
            sections.forEachIndexed { i, (name, visible) ->
                AppCard(Modifier.padding(vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f))
                        IconButton(enabled = i > 0, onClick = { Graph.prefs.setDashboard(sections.toMutableList().apply { add(i - 1, removeAt(i)) }) }) {
                            Icon(Icons.Filled.KeyboardArrowUp, "Move up")
                        }
                        IconButton(enabled = i < sections.lastIndex, onClick = { Graph.prefs.setDashboard(sections.toMutableList().apply { add(i + 1, removeAt(i)) }) }) {
                            Icon(Icons.Filled.KeyboardArrowDown, "Move down")
                        }
                        Switch(visible, { v -> Graph.prefs.setDashboard(sections.toMutableList().apply { this[i] = name to v }) })
                    }
                }
            }
        }
    }
}

@Composable
fun PrivacyScreen(nav: Nav) {
    val ctx = LocalContext.current
    ScreenScaffold("Privacy", onBack = { nav.back() }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            listOf(
                "Local-first" to "Modes, routines, variables and history are stored only in this app's private database. No account, no cloud, no analytics, no tracking SDKs.",
                "Notification content" to "Used only in memory to match a keyword when you create a notification trigger. Never stored, logged or uploaded. History records only the app package.",
                "Location" to "Used only so Android reveals the Wi-Fi network name. The app never requests GPS position.",
                "Network" to "The app makes network requests only for HTTP actions you create, to the URLs you enter.",
                "Secrets" to "Encrypted with the Android Keystore; excluded from exports and backups.",
                "Imports" to "Imported routines are treated as untrusted: you review every trigger, action, network request and permission before saving. Imports never grant permissions.",
                "Cloud backup" to "Android cloud backup is disabled for app data. Use Export backup to keep a local file.",
            ).forEach { (t, d) -> AppCard(Modifier.padding(vertical = 4.dp)) { Text(t, style = MaterialTheme.typography.titleSmall); Text(d, style = MaterialTheme.typography.bodyMedium) } }
            TextButton(onClick = {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Paradox-ultra/universal-android-modes-routines/blob/main/docs/PRIVACY.md"))) }
            }) { Text("Full privacy policy") }
        }
    }
}
