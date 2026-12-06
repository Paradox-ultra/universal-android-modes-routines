@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.paradox.modesroutines.feature.modes

import androidx.compose.animation.animateContentSize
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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

    ScreenScaffold("Modes", fab = {
        ExtendedFloatingActionButton(onClick = { nav.go(Route.ModeEdit(null)) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New mode") })
    }) { pad ->
        Box(Modifier.padding(pad)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(modes, key = { it.id }) { m ->
                    AppCard(Modifier.animateContentSize(), onClick = { nav.go(Route.ModeEdit(m.id)) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            EmojiAvatar(m.icon, m.color, m.active)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(m.name, style = MaterialTheme.typography.titleMedium)
                                Text(m.config.settings.entries.joinToString(" · ") { "${it.key.label} ${it.key.format(it.value)}" }.ifBlank { m.description },
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                                if (m.active) Text("Active · priority ${m.priority}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            Switch(checked = m.active, enabled = m.enabled, onCheckedChange = {
                                scope.launch {
                                    val r = Graph.modeService.toggle(m.id, "Modes screen", 0)
                                    lastReport = when {
                                        r.failures.isNotEmpty() -> "${r.modeName}: ${r.failures.first().reason}"
                                        r.skipped.isNotEmpty() && r.activated -> "${r.modeName} on · ${r.skipped.first()}"
                                        !r.activated && r.skipped.isNotEmpty() -> "${r.modeName} off · ${r.skipped.first()}"
                                        else -> null
                                    }
                                }
                            })
                        }
                    }
                }
                item {
                    SectionLabel(if (modes.isEmpty()) "Start from a preset" else "Presets")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModePresets.all.forEachIndexed { i, p ->
                            AssistChip(onClick = { nav.go(Route.ModeEdit(null, i)) }, label = { Text("${p.icon} ${p.name}") })
                        }
                    }
                    Hint("Higher-priority modes win when two modes change the same setting. When a mode turns off, settings are restored unless you changed them yourself in the meantime.")
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

private val EMOJIS = listOf("🌙", "🎓", "💼", "🎮", "🚗", "🔋", "🏠", "🏃", "📚", "🎧", "☕", "✈️", "🧘", "🎬", "🔕", "⭐")
private val COLORS = listOf(0xFF6F7BD9, 0xFF4FA3A5, 0xFF8E8E93, 0xFFC0705B, 0xFF5C8DD6, 0xFF7FA36B, 0xFFB38BD9, 0xFFD9A45B)

@Composable
fun ModeEditorScreen(nav: Nav, id: Long?, presetIndex: Int?) {
    val scope = rememberCoroutineScope()
    val modes by Graph.repo.modes.collectAsStateWithLifecycle(emptyList())
    var m by remember { mutableStateOf(ModeDef(0, "", "", "⭐", COLORS[0], 50, true, ModeConfig(), false, null)) }
    var loaded by remember { mutableStateOf(id == null) }
    var pickApp by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editTrigger by remember { mutableStateOf<Triple<Boolean, Int, Trigger?>?>(null) }

    LaunchedEffect(id, presetIndex) {
        if (id != null) Graph.repo.getMode(id)?.let { m = it }
        presetIndex?.let { ModePresets.all.getOrNull(it) }?.let { p ->
            m = m.copy(name = p.name, description = p.description, icon = p.icon, color = p.color, priority = p.priority, config = p.config)
        }
        loaded = true
    }
    if (!loaded) return
    fun cfg(f: (ModeConfig) -> ModeConfig) { m = m.copy(config = f(m.config)) }

    ScreenScaffold(if (id == null) "New mode" else m.name, onBack = { nav.back() }, actions = {
        IconButton(enabled = m.name.isNotBlank(), onClick = {
            scope.launch { Graph.repo.saveMode(m); TriggerRegistry.sync(Graph.app); nav.back() }
        }) { Icon(Icons.Filled.Check, "Save") }
    }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EmojiAvatar(m.icon, m.color, true, 56)
                Spacer(Modifier.width(12.dp))
                OutlinedTextField(m.name, { m = m.copy(name = it) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(m.description, { m = m.copy(description = it) }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth())
            SectionLabel("Icon")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                EMOJIS.forEach { e ->
                    FilterChip(selected = m.icon == e, onClick = { m = m.copy(icon = e) }, label = { Text(e) })
                }
            }
            SectionLabel("Color")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                COLORS.forEach { c ->
                    Box(Modifier.size(34.dp).clip(CircleShape).background(Color(c))
                        .then(if (m.color == c) Modifier.border(3.dp, MaterialTheme.colorScheme.onBackground, CircleShape) else Modifier)
                        .clickable { m = m.copy(color = c) })
                }
            }
            SectionLabel("Priority · ${m.priority}")
            Slider(m.priority.toFloat(), { m = m.copy(priority = it.toInt()) }, valueRange = 0f..100f)
            Hint("When two active modes set the same thing, the higher priority wins.")

            Spacer(Modifier.height(8.dp))
            MissingPermissionsBanner(m.config.requiredPermissions())

            SectionLabel("Device settings")
            SettingKey.entries.forEach { key ->
                val v = m.config.settings[key]
                AppCard(Modifier.padding(vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(key.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Switch(v != null, { on -> cfg { c -> c.copy(settings = if (on) c.settings + (key to key.defaultValue()) else c.settings - key) } })
                    }
                    if (v != null) SettingValueEditor(key, v) { nv -> cfg { c -> c.copy(settings = c.settings + (key to nv)) } }
                }
            }

            SectionLabel("When activated")
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Show mode notification", Modifier.weight(1f))
                    Switch(m.config.showNotification, { on -> cfg { it.copy(showNotification = on) } })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.config.launchPackage?.let { "Open app: $it" } ?: "Open an app", Modifier.weight(1f))
                    TextButton(onClick = { pickApp = true }) { Text("Choose") }
                    if (m.config.launchPackage != null) TextButton(onClick = { cfg { it.copy(launchPackage = null) } }) { Text("Clear") }
                }
                NumberField("Turn off automatically after (minutes, 0 = never)", m.config.autoDeactivateMinutes ?: 0,
                    { n -> cfg { it.copy(autoDeactivateMinutes = n.takeIf { v -> v > 0 }) } }, Modifier.fillMaxWidth())
            }

            SectionLabel("Turn on automatically when")
            m.config.activationTriggers.forEachIndexed { i, t ->
                BlockRow(t.describe(Graph.names), onEdit = { editTrigger = Triple(true, i, t) },
                    onDelete = { cfg { c -> c.copy(activationTriggers = c.activationTriggers.filterIndexed { j, _ -> j != i }) } },
                    onDuplicate = { cfg { c -> c.copy(activationTriggers = c.activationTriggers + t) } })
            }
            TextButton(onClick = { editTrigger = Triple(true, -1, null) }) { Text("+ Add activation trigger") }
            SectionLabel("Turn off automatically when")
            m.config.deactivationTriggers.forEachIndexed { i, t ->
                BlockRow(t.describe(Graph.names), onEdit = { editTrigger = Triple(false, i, t) },
                    onDelete = { cfg { c -> c.copy(deactivationTriggers = c.deactivationTriggers.filterIndexed { j, _ -> j != i }) } },
                    onDuplicate = { cfg { c -> c.copy(deactivationTriggers = c.deactivationTriggers + t) } })
            }
            TextButton(onClick = { editTrigger = Triple(false, -1, null) }) { Text("+ Add deactivation trigger") }
            Hint("Schedules use time triggers, e.g. on at 23:00 and off at 07:00. Wi-Fi and Bluetooth triggers work too.")

            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = m.name.isNotBlank(), onClick = { scope.launch { Graph.repo.saveMode(m); TriggerRegistry.sync(Graph.app); nav.back() } }) { Text("Save") }
                if (id != null) OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete") }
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
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text("Delete \"${m.name}\"?") },
        text = { Text("If the mode is active it is turned off first and its settings are restored. This cannot be undone.") },
        confirmButton = { TextButton(onClick = {
            scope.launch {
                if (m.active) Graph.modeService.deactivate(m.id, "Mode deleted", 0)
                Graph.repo.deleteMode(m.id); TriggerRegistry.sync(Graph.app); nav.back()
            }
        }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
}
