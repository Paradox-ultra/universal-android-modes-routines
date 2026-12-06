package app.paradox.modesroutines.feature.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
import app.paradox.modesroutines.core.common.TimeTrigger
import app.paradox.modesroutines.feature.modes.ModeRow
import app.paradox.modesroutines.feature.modes.toggleWithMessage
import app.paradox.modesroutines.ui.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    // Null until the first load, so the empty state never flashes.
    val modesOrNull by Graph.repo.modes.collectAsStateWithLifecycle(null)
    val routinesOrNull by Graph.repo.routines.collectAsStateWithLifecycle(null)
    val executions by remember { Graph.repo.recentExecutions(100) }.collectAsStateWithLifecycle(emptyList())
    val runs by Graph.repo.activeRuns.collectAsStateWithLifecycle(emptyMap())
    val sections by Graph.prefs.dashboard.collectAsStateWithLifecycle()
    val perms = rememberPermissionState()
    val tokens = LocalTokens.current
    val cs = MaterialTheme.colorScheme

    val createActions: @Composable RowScope.() -> Unit = {
        AddMenu(listOf("New mode" to { nav.open(Route.Modes, Route.ModeEdit(null)) }, "New routine" to { nav.open(Route.Routines, Route.RoutineEdit(null)) }))
    }
    ScreenScaffold("Modes & Routines", actions = createActions, snackbar = snackbar) { pad ->
        val modes = modesOrNull; val routines = routinesOrNull
        if (modes == null || routines == null) return@ScreenScaffold
        val enabledModes = modes.filter { it.enabled || it.active }
        val (active, inactive) = enabledModes.partition { it.active }
        val enabled = routines.filter { it.enabled }
        val problems = executions.filter {
            it.report.startTime > System.currentTimeMillis() - 86_400_000 && it.report.status in setOf(ExecStatus.FAILED, ExecStatus.PARTIAL, ExecStatus.INTERRUPTED)
        }
        fun toggle(id: Long) { scope.launch { toggleWithMessage(id, "Home screen")?.let { snackbar.showSnackbar(it) } } }

        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = listPadding()) {
            if (modes.isEmpty() && routines.isEmpty()) item {
                EmptyState(Icons.Rounded.Tune, "Set up your first automation",
                    "A mode changes several settings at once. A routine does things for you when something happens.") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton("Create a mode", { nav.open(Route.Modes, Route.ModeEdit(null)) }, Modifier.fillMaxWidth())
                        TonalButton("Create a routine", { nav.open(Route.Routines, Route.RoutineEdit(null)) }, Modifier.fillMaxWidth())
                    }
                }
            }
            sections.filter { it.second }.forEach { (section, _) ->
                when (section) {
                    "Active modes" -> if (active.isNotEmpty()) item(key = section) {
                        SectionHeader("On now")
                        GroupCard(rows = active.map { m -> @Composable { ModeRow(m, { nav.open(Route.Modes, Route.ModeEdit(m.id)) }) { toggle(m.id) } } })
                    }
                    "Quick modes" -> if (inactive.isNotEmpty()) item(key = section) {
                        SectionHeader("Modes", trailing = { TextButton(onClick = { nav.selectTab(Route.Modes) }) { Text("View all") } })
                        GroupCard(rows = inactive.take(4).map { m -> @Composable { ModeRow(m, { nav.open(Route.Modes, Route.ModeEdit(m.id)) }) { toggle(m.id) } } })
                    }
                    "Overview" -> if (routines.isNotEmpty()) item(key = section) {
                        SectionHeader("Routines")
                        GroupCard(rows = buildList<@Composable () -> Unit> {
                            routines.filter { it.id in runs }.forEach { r ->
                                add { ListRow(r.name, if (runs[r.id] == true) "Waiting" else "Running", Icons.Rounded.PlayCircleOutline, onClick = { nav.open(Route.Routines, Route.RoutineEdit(r.id)) }) }
                            }
                            add { ListRow("${enabled.size} of ${routines.size} routines on", if (problems.isEmpty()) "No problems in the last 24 hours" else null,
                                Icons.Rounded.Route, onClick = { nav.selectTab(Route.Routines) }) }
                            if (problems.isNotEmpty()) add {
                                ListRow("${problems.size} ${if (problems.size == 1) "problem" else "problems"} in the last 24 hours",
                                    problems.map { it.report.routineName }.distinct().joinToString(), Icons.Rounded.ErrorOutline, tokens.danger,
                                    onClick = { nav.open(Route.Settings, Route.History) })
                            }
                        })
                    }
                    "Health" -> {
                        val blocked = enabled.filter { r -> r.requiredPermissions().any { perms[it] == false && it != AppPermission.EXACT_ALARMS } }
                        val blockedModes = modes.filter { m -> m.config.requiredPermissions().any { perms[it] == false && it != AppPermission.EXACT_ALARMS } }
                        val listenerDown = TriggerRegistry.listenerTriggerCount > 0 && !TriggerService.isRunning(ctx)
                        val automatic = enabled.any { it.triggers.isNotEmpty() } || modes.any { it.config.activationTriggers.isNotEmpty() }
                        val rows = buildList<@Composable () -> Unit> {
                            if (blocked.isNotEmpty() || blockedModes.isNotEmpty()) add {
                                ListRow("Some access is missing", "Affects " + (blockedModes.map { it.name } + blocked.map { it.name }).joinToString(),
                                    Icons.Rounded.WarningAmber, tokens.warning, onClick = { nav.open(Route.Settings, Route.Permissions) })
                            }
                            if (listenerDown) add {
                                ListRow("Background listener isn't running", "Some routines won't start", Icons.Rounded.WarningAmber, tokens.warning,
                                    onClick = { nav.open(Route.Settings, Route.Engine) })
                            }
                            if (automatic && perms[AppPermission.BATTERY_UNRESTRICTED] == false) add {
                                ListRow("Battery saving may delay routines", "Your phone can limit apps in the background", Icons.Rounded.BatteryAlert, tokens.warning,
                                    onClick = { nav.open(Route.Settings, Route.Engine) })
                            }
                            if (perms[AppPermission.EXACT_ALARMS] == false && enabled.any { r -> r.triggers.any { it is TimeTrigger } }) add {
                                ListRow("Timed routines may run late", "Exact timing isn't allowed", Icons.Rounded.Alarm, tokens.warning,
                                    onClick = { nav.open(Route.Settings, Route.Permissions) })
                            }
                        }
                        if (rows.isNotEmpty()) item(key = section) { SectionHeader("Needs attention"); GroupCard(rows = rows) }
                        else if (automatic) item(key = section) {
                            SectionHeader("Status")
                            GroupCard(rows = listOf { ListRow("Everything is working", "Your routines have the access they need", Icons.Rounded.CheckCircle, tokens.success) })
                        }
                    }
                    "Recent activity" -> if (executions.isNotEmpty()) item(key = section) {
                        SectionHeader("Recent activity", trailing = { TextButton(onClick = { nav.open(Route.Settings, Route.History) }) { Text("View all") } })
                        GroupCard(rows = executions.take(4).map { e -> @Composable {
                            ListRow(e.report.routineName, "${e.report.status.label()} · ${relativeTime(e.report.startTime)}", e.report.status.icon(), statusColor(e.report.status),
                                onClick = { nav.open(Route.Settings, Route.Execution(e.id)) })
                        } })
                    }
                    "Recommended" -> if (routines.size < 3) item(key = section) {
                        SectionHeader("Suggestions")
                        GroupCard(rows = listOf { ListRow("Browse ready-made routines", "Bedtime, low battery, college and more", Icons.Rounded.Explore, cs.primary,
                            onClick = { nav.selectTab(Route.Discover) }) })
                    }
                }
            }
        }
    }
}
