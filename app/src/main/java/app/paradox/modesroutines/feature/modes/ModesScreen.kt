@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.paradox.modesroutines.feature.modes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.paradox.modesroutines.Graph
import app.paradox.modesroutines.Nav
import app.paradox.modesroutines.Route
import app.paradox.modesroutines.background.TriggerRegistry
import app.paradox.modesroutines.core.automation.describe
import app.paradox.modesroutines.core.automation.requiredPermissions
import app.paradox.modesroutines.core.common.*
import app.paradox.modesroutines.feature.discover.ModePresets
import app.paradox.modesroutines.feature.routines.BlockRow
import app.paradox.modesroutines.feature.routines.Hint
import app.paradox.modesroutines.feature.routines.TriggerEditorDialog
import app.paradox.modesroutines.ui.*
import kotlinx.coroutines.launch

@Composable
fun ModesScreen(nav: Nav) {
    val modes by Graph.repo.modes.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var lastReport by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(lastReport) { lastReport?.let { snackbar.showSnackbar(it); lastReport = null } }

    ScreenScaffold("Modes", subtitle = "${modes.count { it.active }} active · ${modes.size} total",
        fab = { SoftFab("New mode", Icons.Rounded.Add) { nav.go(Route.ModeEdit(null)) } }) { pad ->
        Box(Modifier.padding(pad)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (modes.isEmpty()) item {
                    EmptyState(Icons.Rounded.Tune, "No modes yet",
                        "A mode changes several settings at once and puts them back when you turn it off. Start from a preset below.")
                }
                items(modes, key = { it.id }) { m ->
                    ModeCard(m, onOpen = { nav.go(Route.ModeEdit(m.id)) }) {
                        scope.launch {
                            val r = Graph.modeService.toggle(m.id, "Modes screen", 0)
                            lastReport = when {
                                r.failures.isNotEmpty() -> "${r.modeName}: ${r.failures.first().reason}"
                                r.skipped.isNotEmpty() && !r.skipped.first().startsWith("Ringer mode: Android") ->
                                    "${r.modeName} ${if (r.activated) "on" else "off"} · ${r.skipped.first()}"
                                else -> null
                            }
                        }
                    }
                }
                item {
                    SectionHeader(if (modes.isEmpty()) "Start from a preset" else "Presets")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ModePresets.all.forEachIndexed { i, p ->
                            val c = Color(p.color)
                            Row(
                                Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer)
                                    .clickable { nav.go(Route.ModeEdit(null, i)) }.padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconBadge(AppIcons.mode(p.icon), c, 32.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(p.name, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Hint("When two modes change the same setting, the higher priority wins. Turning a mode off restores your settings — unless you changed them yourself meanwhile.")
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalBottomBarSpace.current))
        }
    }
}

@Composable
private fun ModeCard(m: ModeDef, onOpen: () -> Unit, onToggle: () -> Unit) {
    val c = Color(m.color)
    val dark = LocalTokens.current.isDark
    val bg by animateColorAsState(
        if (m.active) c.copy(alpha = if (dark) 0.22f else 0.15f) else MaterialTheme.colorScheme.surfaceContainer, Motion.soft(), label = "modeBg")
    SoftCard(Modifier.animateContentSize(Motion.soft()), onClick = onOpen, color = bg) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ModeAvatar(m.icon, m.color, m.active, 52.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(m.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    m.description.ifBlank { "${m.config.settings.size} setting${if (m.config.settings.size == 1) "" else "s"}" },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
            SoftSwitch(m.active, { onToggle() }, enabled = m.enabled)
        }
        if (m.config.settings.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                m.config.settings.entries.forEach { (k, v) ->
                    Row(
                        Modifier.clip(CircleShape)
                            .background(if (m.active) MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.7f) else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(AppIcons.setting(k), null, Modifier.size(14.dp), tint = if (m.active) c else MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(5.dp))
                        Text(k.format(v), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        AnimatedVisibility(m.active, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusPill("Active · since ${m.activatedAt?.let { relativeTime(it) } ?: "now"}", c)
            }
        }
    }
}

@Composable
fun ModeEditorScreen(nav: Nav, id: Long?, presetIndex: Int?) {
    val scope = rememberCoroutineScope()
    val modes by Graph.repo.modes.collectAsStateWithLifecycle(emptyList())
    var m by remember { mutableStateOf(ModeDef(0, "", "", "spa", ModePalette[0], 50, true, ModeConfig(), false, null)) }
    var loaded by remember { mutableStateOf(id == null) }
    var pickApp by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editTrigger by remember { mutableStateOf<Triple<Boolean, Int, Trigger?>?>(null) }

    LaunchedEffect(id, presetIndex) {
        if (id != null) Graph.repo.getMode(id)?.let { m = it.copy(icon = AppIcons.normalizeModeIcon(it.icon)) }
        presetIndex?.let { ModePresets.all.getOrNull(it) }?.let { p ->
            m = m.copy(name = p.name, description = p.description, icon = p.icon, color = p.color, priority = p.priority, config = p.config)
        }
        loaded = true
    }
    if (!loaded) return
    fun cfg(f: (ModeConfig) -> ModeConfig) { m = m.copy(config = f(m.config)) }
    fun save() = scope.launch { Graph.repo.saveMode(m); TriggerRegistry.sync(Graph.app); nav.back() }
    val accent = Color(m.color)

    ScreenScaffold(if (id == null) "New mode" else "Edit mode", onBack = { nav.back() }, actions = {
        TextButton(enabled = m.name.isNotBlank(), onClick = { save() }) { Text("Save") }
    }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding).padding(bottom = LocalBottomBarSpace.current + 24.dp),
        ) {
            // Identity
            SoftCard(color = accent.copy(alpha = if (LocalTokens.current.isDark) 0.18f else 0.12f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ModeAvatar(m.icon, m.color, true, 60.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        SoftTextField(m.name, { m = m.copy(name = it) }, "Name")
                    }
                }
                Spacer(Modifier.height(12.dp))
                SoftTextField(m.description, { m = m.copy(description = it) }, "Description (optional)")
            }

            SectionHeader("Icon")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppIcons.modeIcons.forEach { (key, icon) ->
                    val selected = m.icon == key
                    Box(
                        Modifier.size(48.dp).clip(MaterialTheme.shapes.small)
                            .background(if (selected) accent else MaterialTheme.colorScheme.surfaceContainer)
                            .clickable { m = m.copy(icon = key) }
                            .semantics { contentDescription = key },
                        contentAlignment = Alignment.Center,
                    ) { Icon(icon, null, tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }

            SectionHeader("Color")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ModePalette.forEach { c ->
                    val selected = m.color == c
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(Color(c))
                            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.background, CircleShape).border(5.dp, Color(c).copy(alpha = 0.5f), CircleShape) else Modifier)
                            .clickable { m = m.copy(color = c) }
                            .semantics { contentDescription = "Color" },
                        contentAlignment = Alignment.Center,
                    ) { if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
                }
            }

            SectionHeader("Priority", trailing = { Text("${m.priority}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) })
            SoftCard {
                Slider(m.priority.toFloat(), { m = m.copy(priority = it.toInt()) }, valueRange = 0f..100f,
                    colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest))
                Hint("When two active modes set the same thing, the higher priority wins.")
            }

            Spacer(Modifier.height(12.dp))
            MissingPermissionsBanner(m.config.requiredPermissions())

            SectionHeader("Device settings")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingKey.entries.forEach { key ->
                    val v = m.config.settings[key]
                    SoftCard(Modifier.animateContentSize(Motion.soft()), padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(AppIcons.setting(key), if (v != null) accent else MaterialTheme.colorScheme.onSurfaceVariant, 38.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(key.label, style = MaterialTheme.typography.bodyLarge)
                                Text(if (v != null) key.format(v) else "Not changed", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            SoftSwitch(v != null, { on -> cfg { c -> c.copy(settings = if (on) c.settings + (key to key.defaultValue()) else c.settings - key) } })
                        }
                        if (v != null) {
                            Spacer(Modifier.height(10.dp))
                            SettingValueEditor(key, v) { nv -> cfg { c -> c.copy(settings = c.settings + (key to nv)) } }
                        }
                    }
                }
            }

            SectionHeader("When it turns on")
            GroupCard(rows = listOf(
                { ListRow("Show a notification", "With a quick Turn off button", Icons.Rounded.Notifications, accent, chevron = false,
                    trailing = { SoftSwitch(m.config.showNotification, { on -> cfg { it.copy(showNotification = on) } }) }) },
                { ListRow(if (m.config.launchPackage != null) "Open app" else "Open an app", m.config.launchPackage ?: "Optional",
                    Icons.Rounded.Apps, accent, onClick = { pickApp = true },
                    trailing = { if (m.config.launchPackage != null) TextButton(onClick = { cfg { it.copy(launchPackage = null) } }) { Text("Clear") } }) },
            ))
            Spacer(Modifier.height(12.dp))
            NumberField("Turn off automatically after (minutes, 0 = never)", m.config.autoDeactivateMinutes ?: 0,
                { n -> cfg { it.copy(autoDeactivateMinutes = n.takeIf { v -> v > 0 }) } }, Modifier.fillMaxWidth())

            SectionHeader("Turn on automatically")
            m.config.activationTriggers.forEachIndexed { i, t ->
                BlockRow(t.describe(Graph.names), AppIcons.trigger(t), accent, onEdit = { editTrigger = Triple(true, i, t) },
                    onDelete = { cfg { c -> c.copy(activationTriggers = c.activationTriggers.filterIndexed { j, _ -> j != i }) } },
                    onDuplicate = { cfg { c -> c.copy(activationTriggers = c.activationTriggers + t) } })
            }
            TextButton(onClick = { editTrigger = Triple(true, -1, null) }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("Add a trigger") }

            SectionHeader("Turn off automatically")
            m.config.deactivationTriggers.forEachIndexed { i, t ->
                BlockRow(t.describe(Graph.names), AppIcons.trigger(t), accent, onEdit = { editTrigger = Triple(false, i, t) },
                    onDelete = { cfg { c -> c.copy(deactivationTriggers = c.deactivationTriggers.filterIndexed { j, _ -> j != i }) } },
                    onDuplicate = { cfg { c -> c.copy(deactivationTriggers = c.deactivationTriggers + t) } })
            }
            TextButton(onClick = { editTrigger = Triple(false, -1, null) }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("Add a trigger") }
            Hint("For a schedule, use time triggers — e.g. on at 23:00 and off at 07:00. Wi-Fi and Bluetooth work too.")

            Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("Save mode", { save() }, Modifier.weight(1f), enabled = m.name.isNotBlank(), icon = Icons.Rounded.Check)
                if (id != null) TonalButton("Delete", { confirmDelete = true }, icon = Icons.Rounded.DeleteOutline)
            }
        }
    }

    if (pickApp) AppPickerDialog({ pickApp = false }) { app -> cfg { it.copy(launchPackage = app.packageName) }; pickApp = false }
    editTrigger?.let { (activation, i, t) ->
        TriggerEditorDialog(t, modes.filter { it.id != m.id }, { editTrigger = null }) { nt ->
            cfg { c ->
                if (activation) c.copy(activationTriggers = c.activationTriggers.toMutableList().apply { if (i < 0) add(nt) else this[i] = nt })
                else c.copy(deactivationTriggers = c.deactivationTriggers.toMutableList().apply { if (i < 0) add(nt) else this[i] = nt })
            }
            editTrigger = null
        }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, shape = MaterialTheme.shapes.extraLarge,
        icon = { Icon(Icons.Rounded.DeleteOutline, null) },
        title = { Text("Delete \"${m.name}\"?") },
        text = { Text("If it's on, it's turned off first and your settings are restored. This can't be undone.") },
        confirmButton = { TextButton(onClick = {
            scope.launch {
                if (m.active) Graph.modeService.deactivate(m.id, "Mode deleted", 0)
                Graph.repo.deleteMode(m.id); TriggerRegistry.sync(Graph.app); nav.back()
            }
        }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
}
