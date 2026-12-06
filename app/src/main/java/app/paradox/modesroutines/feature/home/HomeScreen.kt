@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.paradox.modesroutines.feature.home

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.paradox.modesroutines.Graph
import app.paradox.modesroutines.Nav
import app.paradox.modesroutines.Route
import app.paradox.modesroutines.background.TriggerRegistry
import app.paradox.modesroutines.background.TriggerService
import app.paradox.modesroutines.core.automation.ExecStatus
import app.paradox.modesroutines.core.automation.describe
import app.paradox.modesroutines.core.automation.requiredPermissions
import app.paradox.modesroutines.core.common.AppPermission
import app.paradox.modesroutines.core.device.CapabilityDetector
import app.paradox.modesroutines.ui.*
import kotlinx.coroutines.launch
import java.time.LocalTime

@Composable
fun HomeScreen(nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val modes by Graph.repo.modes.collectAsStateWithLifecycle(emptyList())
    val routines by Graph.repo.routines.collectAsStateWithLifecycle(emptyList())
    val executions by remember { Graph.repo.recentExecutions(100) }.collectAsStateWithLifecycle(emptyList())
    val sections by Graph.prefs.dashboard.collectAsStateWithLifecycle()
    val perms = rememberPermissionState()
    val device = remember { CapabilityDetector.deviceInfo() }
    var running by remember { mutableStateOf(emptySet<Long>()) }
    LaunchedEffect(executions) { running = Graph.engine.runningRoutineIds }

    val active = modes.filter { it.active }
    val enabledRoutines = routines.filter { it.enabled }
    val dayAgo = System.currentTimeMillis() - 86_400_000
    val last24 = executions.filter { it.report.startTime > dayAgo }
    val failures = last24.filter { it.report.status == ExecStatus.FAILED || it.report.status == ExecStatus.PARTIAL }
    val blocked = enabledRoutines.mapNotNull { r ->
        val missing = r.requiredPermissions().filter { perms[it] == false }
        if (missing.isEmpty()) null else r to missing
    }
    val greeting = when (LocalTime.now().hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }

    ScreenScaffold(title = greeting, fab = {
        ExtendedFloatingActionButton(onClick = { nav.open(Route.Routines, Route.RoutineEdit(null)) },
            icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New routine") })
    }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp)) {
            item {
                Text("${device.manufacturer.replaceFirstChar { it.uppercase() }} ${device.model} · Android ${device.androidVersion}",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp))
            }
            sections.filter { it.second }.forEach { (section, _) ->
                when (section) {
                    "Active modes" -> item(key = section) {
                        SectionLabel("Active mode")
                        AppCard(Modifier.animateContentSize()) {
                            if (active.isEmpty()) {
                                Text("No mode active", style = MaterialTheme.typography.titleMedium)
                                Text("Tap a mode below to switch it on.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else active.forEach { m ->
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                                    EmojiAvatar(m.icon, m.color)
                                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                        Text(m.name, style = MaterialTheme.typography.titleMedium)
                                        Text("since ${m.activatedAt?.let { relativeTime(it) } ?: "—"} · priority ${m.priority}",
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    FilledTonalButton(onClick = { scope.launch { Graph.modeService.deactivate(m.id, "Home dashboard", 0) } }) { Text("Turn off") }
                                }
                            }
                        }
                    }
                    "Quick modes" -> if (modes.isNotEmpty()) item(key = section) {
                        SectionLabel("Quick modes")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(modes.filter { it.enabled }, key = { it.id }) { m ->
                                Card(onClick = { scope.launch { Graph.modeService.toggle(m.id, "Home dashboard", 0) } },
                                    colors = CardDefaults.cardColors(containerColor = if (m.active) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainer)) {
                                    Column(Modifier.width(112.dp).padding(14.dp)) {
                                        EmojiAvatar(m.icon, m.color, m.active, 36)
                                        Spacer(Modifier.height(10.dp))
                                        Text(m.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                        Text(if (m.active) "On" else "Off", style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                    "Overview" -> item(key = section) {
                        SectionLabel("Overview")
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Stat("Routines on", "${enabledRoutines.size}/${routines.size}", Modifier.weight(1f)) { nav.selectTab(Route.Routines) }
                            Stat("Runs · 24 h", last24.size.toString(), Modifier.weight(1f)) { nav.open(Route.Settings, Route.History) }
                            Stat("Failures · 24 h", failures.size.toString(), Modifier.weight(1f), failures.isNotEmpty()) { nav.open(Route.Settings, Route.History) }
                        }
                        if (running.isNotEmpty()) {
                            Text("Running now: " + routines.filter { it.id in running }.joinToString { it.name },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 8.dp, start = 4.dp))
                        }
                    }
                    "Health" -> item(key = section) {
                        SectionLabel("Automation health")
                        AppCard(onClick = { nav.open(Route.Settings, Route.Engine) }) {
                            val listening = TriggerRegistry.listenerTriggerCount > 0
                            HealthLine(blocked.isEmpty(), if (blocked.isEmpty()) "All enabled routines have their permissions"
                                else "${blocked.size} routine(s) missing permissions: " + blocked.joinToString { it.first.name })
                            HealthLine(perms[AppPermission.BATTERY_UNRESTRICTED] == true,
                                if (perms[AppPermission.BATTERY_UNRESTRICTED] == true) "Battery: unrestricted (reliable background triggers)"
                                else "Battery optimised: your phone may delay or stop triggers")
                            HealthLine(true, if (listening) "Listener service: ${if (TriggerService.isRunning(ctx)) "running" else "not running"} for ${TriggerRegistry.listenerTriggerCount} trigger(s)"
                                else "No background listener needed (battery-friendly)")
                            if (perms[AppPermission.EXACT_ALARMS] == false && routines.any { r -> r.triggers.any { it is app.paradox.modesroutines.core.common.TimeTrigger } })
                                HealthLine(false, "Time triggers may run late: exact alarms not allowed")
                        }
                    }
                    "Recent activity" -> item(key = section) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionLabel("Recent activity", Modifier.weight(1f))
                            TextButton(onClick = { nav.open(Route.Settings, Route.History) }) { Text("View all") }
                        }
                        AppCard {
                            if (executions.isEmpty()) Text("No automation has run yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            executions.take(5).forEach { e ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    StatusDot(statusColor(e.report.status), e.report.status.name)
                                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                        Text(e.report.routineName, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                                        Text("${e.report.status.name.lowercase()} · ${e.report.trigger}", style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                    }
                                    TextButton(onClick = { nav.open(Route.Settings, Route.Execution(e.id)) }) { Text(relativeTime(e.report.startTime)) }
                                }
                            }
                        }
                    }
                    "Recommended" -> if (routines.size < 3) item(key = section) {
                        SectionLabel("Recommended")
                        AppCard(onClick = { nav.selectTab(Route.Discover) }) {
                            Text("Start from a template", style = MaterialTheme.typography.titleMedium)
                            Text("Bedtime wind-down, low battery at night, college on Wi-Fi and more — review before importing.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (modes.isEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            AppCard(onClick = { nav.selectTab(Route.Modes) }) {
                                Text("Create your first mode", style = MaterialTheme.typography.titleMedium)
                                Text("Sleep, College, Work, Gaming and Driving presets are ready to customise.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    else -> {}
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier, alert: Boolean = false, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = modifier, colors = CardDefaults.cardColors(
        containerColor = if (alert) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(14.dp)) {
            Text(value, style = MaterialTheme.typography.headlineMedium)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HealthLine(ok: Boolean, text: String) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        StatusDot(if (ok) StatusColors.success else StatusColors.partial, if (ok) "OK" else "Warning")
        Text(text, modifier = Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (ok) FontWeight.Normal else FontWeight.Medium)
    }
}
