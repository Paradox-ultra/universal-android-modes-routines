@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.paradox.modesroutines.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import app.paradox.modesroutines.core.automation.requiredPermissions
import app.paradox.modesroutines.core.common.AppPermission
import app.paradox.modesroutines.core.common.ModeDef
import app.paradox.modesroutines.core.common.TimeTrigger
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
    val tokens = LocalTokens.current

    val active = modes.filter { it.active }
    val enabledRoutines = routines.filter { it.enabled }
    val dayAgo = System.currentTimeMillis() - 86_400_000
    val last24 = executions.filter { it.report.startTime > dayAgo && it.report.status != ExecStatus.SKIPPED }
    val failures = last24.filter { it.report.status == ExecStatus.FAILED || it.report.status == ExecStatus.PARTIAL }
    val blocked = enabledRoutines.mapNotNull { r ->
        val missing = r.requiredPermissions().filter { perms[it] == false }
        if (missing.isEmpty()) null else r to missing
    }
    val greeting = when (LocalTime.now().hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }

    ScreenScaffold(
        title = greeting,
        subtitle = "${device.manufacturer.replaceFirstChar { it.uppercase() }} ${device.model} · Android ${device.androidVersion}",
        fab = { SoftFab("New routine", Icons.Rounded.Add) { nav.open(Route.Routines, Route.RoutineEdit(null)) } },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = listPadding()) {
            sections.filter { it.second }.forEach { (section, _) ->
                when (section) {
                    "Active modes" -> item(key = section) {
                        AnimatedContent(active.firstOrNull()?.id, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "hero") { _ ->
                            if (active.isEmpty()) IdleHero { nav.selectTab(Route.Modes) }
                            else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                active.forEach { m -> ActiveModeHero(m) { scope.launch { Graph.modeService.deactivate(m.id, "Home dashboard", 0) } } }
                            }
                        }
                    }
                    "Quick modes" -> if (modes.any { it.enabled }) item(key = section) {
                        SectionHeader("Quick modes", trailing = { TextButton(onClick = { nav.selectTab(Route.Modes) }) { Text("All modes") } })
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 4.dp)) {
                            items(modes.filter { it.enabled }, key = { it.id }) { m ->
                                QuickModeTile(m) { scope.launch { Graph.modeService.toggle(m.id, "Home dashboard", 0) } }
                            }
                        }
                    }
                    "Overview" -> item(key = section) {
                        SectionHeader("Overview")
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatTile(Icons.Rounded.Route, MaterialTheme.colorScheme.primary, "${enabledRoutines.size}",
                                "of ${routines.size} routines on", Modifier.weight(1f)) { nav.selectTab(Route.Routines) }
                            StatTile(Icons.Rounded.Bolt, tokens.success, "${last24.size}", "runs today", Modifier.weight(1f)) {
                                nav.open(Route.Settings, Route.History)
                            }
                            StatTile(if (failures.isEmpty()) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                if (failures.isEmpty()) tokens.success else tokens.danger, "${failures.size}",
                                if (failures.size == 1) "issue" else "issues", Modifier.weight(1f)) { nav.open(Route.Settings, Route.History) }
                        }
                        if (running.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            StatusPill("Running now · " + routines.filter { it.id in running }.joinToString { it.name }, MaterialTheme.colorScheme.primary)
                        }
                    }
                    "Health" -> item(key = section) {
                        SectionHeader("Automation health")
                        val listening = TriggerRegistry.listenerTriggerCount > 0
                        val battOk = perms[AppPermission.BATTERY_UNRESTRICTED] == true
                        val rows = buildList<@Composable () -> Unit> {
                            add {
                                ListRow(
                                    if (blocked.isEmpty()) "Permissions look good" else "${blocked.size} routine${if (blocked.size == 1) "" else "s"} need permission",
                                    if (blocked.isEmpty()) "Every enabled routine has what it needs" else blocked.joinToString { it.first.name },
                                    Icons.Rounded.VerifiedUser, if (blocked.isEmpty()) tokens.success else tokens.warning,
                                    onClick = { nav.open(Route.Settings, Route.Permissions) },
                                )
                            }
                            add {
                                ListRow(
                                    if (battOk) "Battery: unrestricted" else "Battery optimised",
                                    if (battOk) "Background triggers stay reliable" else "Your phone may delay or stop triggers",
                                    Icons.Rounded.BatteryChargingFull, if (battOk) tokens.success else tokens.warning,
                                    onClick = { nav.open(Route.Settings, Route.Engine) },
                                )
                            }
                            add {
                                ListRow(
                                    if (listening) "Listening for ${TriggerRegistry.listenerTriggerCount} event trigger${if (TriggerRegistry.listenerTriggerCount == 1) "" else "s"}" else "No background listener needed",
                                    if (listening) (if (TriggerService.isRunning(ctx)) "Listener service is running" else "Listener service is not running") else "Battery-friendly: only alarms and system broadcasts",
                                    Icons.Rounded.Sensors, MaterialTheme.colorScheme.primary,
                                    onClick = { nav.open(Route.Settings, Route.Engine) },
                                )
                            }
                            if (perms[AppPermission.EXACT_ALARMS] == false && routines.any { r -> r.triggers.any { it is TimeTrigger } }) add {
                                ListRow("Time triggers may run late", "Allow exact alarms for on-the-minute timing", Icons.Rounded.Alarm, tokens.warning,
                                    onClick = { nav.open(Route.Settings, Route.Permissions) })
                            }
                        }
                        GroupCard(rows = rows)
                    }
                    "Recent activity" -> item(key = section) {
                        SectionHeader("Recent activity", trailing = { TextButton(onClick = { nav.open(Route.Settings, Route.History) }) { Text("See all") } })
                        if (executions.isEmpty()) {
                            SoftCard { Text("Nothing has run yet. Activity from modes and routines shows up here.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                        } else GroupCard(rows = executions.take(4).map { e ->
                            @Composable {
                                val c = statusColor(e.report.status)
                                ListRow(
                                    e.report.routineName, "${relativeTime(e.report.startTime)} · ${e.report.trigger}",
                                    when (e.report.status) {
                                        ExecStatus.SUCCESS -> Icons.Rounded.CheckCircle
                                        ExecStatus.FAILED -> Icons.Rounded.ErrorOutline
                                        ExecStatus.PARTIAL -> Icons.Rounded.WarningAmber
                                        else -> Icons.Rounded.RemoveCircleOutline
                                    }, c, onClick = { nav.open(Route.Settings, Route.Execution(e.id)) },
                                )
                            }
                        })
                    }
                    "Recommended" -> if (routines.size < 3) item(key = section) {
                        SectionHeader("Get started")
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (modes.isEmpty()) SuggestionCard(Icons.Rounded.Tune, "Create your first mode",
                                "Sleep, College, Work, Gaming and Driving presets are ready to customise.") { nav.selectTab(Route.Modes) }
                            SuggestionCard(Icons.Rounded.Explore, "Start from a template",
                                "Bedtime wind-down, low battery at night, college on Wi-Fi and more.") { nav.selectTab(Route.Discover) }
                        }
                    }
                    else -> {}
                }
            }
        }
    }
}

@Composable
private fun heroTint(color: Color): Color = if (LocalTokens.current.isDark) color.copy(alpha = 0.22f) else color.copy(alpha = 0.16f)

@Composable
private fun ActiveModeHero(m: ModeDef, onTurnOff: () -> Unit) {
    val c = Color(m.color)
    val tint = heroTint(c)
    SoftCard(color = Color.Transparent, padding = PaddingValues(0.dp)) {
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.linearGradient(listOf(tint, tint.copy(alpha = tint.alpha * 0.45f))))
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ModeAvatar(m.icon, m.color, true, 56.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("Active now", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(m.name, style = MaterialTheme.typography.headlineSmall)
                }
            }
            if (m.config.settings.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    m.config.settings.entries.take(5).forEach { (k, v) ->
                        Row(
                            Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.7f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(AppIcons.setting(k), null, Modifier.size(16.dp), tint = c)
                            Spacer(Modifier.width(6.dp))
                            Text(k.format(v), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Since ${m.activatedAt?.let { relativeTime(it) } ?: "—"}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TonalButton("Turn off", onTurnOff, icon = Icons.Rounded.PowerSettingsNew)
            }
        }
    }
}

@Composable
private fun IdleHero(onClick: () -> Unit) {
    SoftCard(onClick = onClick, padding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.WbSunny, MaterialTheme.colorScheme.primary, 56.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("No mode is on", style = MaterialTheme.typography.titleLarge)
                Text("Your phone is using its normal settings.", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun QuickModeTile(m: ModeDef, onClick: () -> Unit) {
    val c = Color(m.color)
    val bg by animateColorAsState(if (m.active) heroTint(c) else MaterialTheme.colorScheme.surfaceContainer, Motion.soft(), label = "tile")
    SoftCard(Modifier.width(128.dp), onClick = onClick, color = bg, padding = PaddingValues(16.dp)) {
        ModeAvatar(m.icon, m.color, m.active, 42.dp)
        Spacer(Modifier.height(14.dp))
        Text(m.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        Text(if (m.active) "On" else "Tap to turn on", style = MaterialTheme.typography.bodySmall,
            color = if (m.active) c else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            fontWeight = if (m.active) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun StatTile(icon: ImageVector, tint: Color, value: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    SoftCard(modifier, onClick = onClick, padding = PaddingValues(16.dp)) {
        IconBadge(icon, tint, 36.dp)
        Spacer(Modifier.height(14.dp))
        Text(value, style = MaterialTheme.typography.headlineMedium)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun SuggestionCard(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    SoftCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
