@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.paradox.modesroutines.feature.modes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.paradox.modesroutines.Graph
import app.paradox.modesroutines.Nav
import app.paradox.modesroutines.Route
import app.paradox.modesroutines.background.TriggerRegistry
import app.paradox.modesroutines.core.automation.ActionRegistry
import app.paradox.modesroutines.core.automation.describe
import app.paradox.modesroutines.core.automation.requiredPermissions
import app.paradox.modesroutines.core.common.*
import app.paradox.modesroutines.feature.discover.ModePresets
import app.paradox.modesroutines.feature.routines.AddButton
import app.paradox.modesroutines.feature.routines.BlockRow
import app.paradox.modesroutines.feature.routines.Hint
import app.paradox.modesroutines.feature.routines.TriggerEditorDialog
import app.paradox.modesroutines.ui.*
import kotlinx.coroutines.launch

/** "Brightness 10%, Do Not Disturb alarms only" */
fun ModeConfig.summary(): String =
    if (settings.isEmpty()) "Doesn't change any settings" else settings.entries.joinToString { (k, v) -> "${k.label} ${k.format(v).lowercase()}" }

/** Settings two modes both change, explained. Only modes that are on now matter. */
fun modeConflicts(m: ModeDef, all: List<ModeDef>): List<String> = all.filter { it.active && it.id != m.id }.mapNotNull { o ->
    val shared = m.config.settings.filter { (k, v) -> o.config.settings[k]?.let { it != v } == true }.keys
    if (shared.isEmpty()) null else {
        val names = shared.joinToString { it.label }
        if (o.priority > m.priority) "$names: ${o.name} is on and has higher priority, so its values are kept."
        else "$names: replaces the values set by ${o.name}."
    }
}

/** Toggles a mode; returns something worth telling the user, or null when all went well. */
suspend fun toggleWithMessage(id: Long, source: String): String? {
    val r = Graph.modeService.toggle(id, source, 0)
    val skipped = r.skipped.firstOrNull { !it.startsWith("Ringer mode: Android") }
    return when {
        r.failures.isNotEmpty() -> "${r.modeName}: ${r.failures.first().reason}"
        skipped != null -> "${r.modeName} ${if (r.activated) "on" else "off"}. $skipped"
        else -> null
    }
}

@Composable
fun ModeRow(m: ModeDef, onOpen: () -> Unit, warning: String? = null, menu: (@Composable () -> Unit)? = null, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).heightIn(min = 64.dp).padding(start = 16.dp, end = if (menu == null) 16.dp else 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ModeAvatar(m.icon, m.color, m.active, 40.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(m.name, style = MaterialTheme.typography.bodyLarge)
            if (m.active) Text("On" + (m.activatedAt?.let { " · ${relativeTime(it)}" } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            else Text(m.config.summary(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (warning != null) Text(warning, style = MaterialTheme.typography.bodySmall, color = LocalTokens.current.warning)
        }
        Spacer(Modifier.width(8.dp))
        SoftSwitch(m.active, { onToggle() }, enabled = m.enabled, label = m.name)
        menu?.invoke()
    }
}

@Composable
fun ModesScreen(nav: Nav) {
    val loaded by Graph.repo.modes.collectAsStateWithLifecycle(null)
    val perms = rememberPermissionState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var sheetId by remember { mutableStateOf<Long?>(null) }
    var deleting by remember { mutableStateOf<ModeDef?>(null) }
    fun toggle(id: Long) { scope.launch { toggleWithMessage(id, "Modes screen")?.let { snackbar.showSnackbar(it) } } }

    ScreenScaffold("Modes", snackbar = snackbar, actions = {
        IconButton(onClick = { nav.go(Route.ModeEdit(null)) }) { Icon(Icons.Rounded.Add, "New mode") }
    }) { pad ->
        val modes = loaded ?: return@ScreenScaffold
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = listPadding()) {
            if (modes.isEmpty()) item {
                EmptyState(Icons.Rounded.Tune, "No modes yet",
                    "A mode changes several settings at once and puts them back when you turn it off.") {
                    PrimaryButton("Create a mode", { nav.go(Route.ModeEdit(null)) })
                }
            } else item {
                GroupCard(rows = modes.map { m -> @Composable {
                    val missing = m.config.requiredPermissions().filter { perms[it] == false }
                    ModeRow(m, { sheetId = m.id }, warning = if (missing.isEmpty()) null else "Needs ${missing.first().title}", menu = {
                        OverflowMenu("More options for ${m.name}", listOf(
                            "Edit" to { nav.go(Route.ModeEdit(m.id)) },
                            "Duplicate" to {
                                // A copy must not start on the same triggers as the original.
                                Graph.scope.launch { Graph.repo.saveMode(m.copy(id = 0, name = "${m.name} copy", active = false, activatedAt = null,
                                    config = m.config.copy(activationTriggers = emptyList(), deactivationTriggers = emptyList()))) }; Unit
                            },
                            "Delete" to { deleting = m },
                        ))
                    }) { toggle(m.id) }
                } })
            }
            item {
                SectionHeader(if (modes.isEmpty()) "Start from a preset" else "Add from a preset")
                GroupCard(rows = ModePresets.all.mapIndexed { i, p -> @Composable {
                    ListRow(p.name, p.description, AppIcons.mode(p.icon), Color(p.color), onClick = { nav.go(Route.ModeEdit(null, i)) })
                } })
            }
        }
    }

    loaded?.firstOrNull { it.id == sheetId }?.let { m ->
        ModalBottomSheet(onDismissRequest = { sheetId = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
                Text(m.name, style = MaterialTheme.typography.headlineSmall)
                if (m.description.isNotBlank()) Hint(m.description)
                ModeDetails(m, loaded.orEmpty())
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TonalButton("Edit", { sheetId = null; nav.go(Route.ModeEdit(m.id)) }, Modifier.weight(1f))
                    PrimaryButton(if (m.active) "Turn off" else "Turn on", { sheetId = null; toggle(m.id) }, Modifier.weight(1f), enabled = m.enabled)
                }
            }
        }
    }
    deleting?.let { m ->
        DeleteModeDialog(m, { deleting = null }) { deleting = null; scope.launch { deleteMode(m) } }
    }
}

private suspend fun deleteMode(m: ModeDef) {
    if (Graph.repo.getMode(m.id)?.active == true) Graph.modeService.deactivate(m.id, "Mode deleted", 0)
    Graph.repo.deleteMode(m.id); TriggerRegistry.sync(Graph.app)
}

@Composable
private fun DeleteModeDialog(m: ModeDef, onDismiss: () -> Unit, onConfirm: () -> Unit) = ConfirmDialog("Delete ${m.name}?",
    "If it's on, it's turned off first and your settings are restored. This can't be undone.", "Delete", onDismiss = onDismiss, onConfirm = onConfirm)

/** What a mode changes, how it's undone, and what it competes with. */
@Composable
private fun ModeDetails(m: ModeDef, all: List<ModeDef>) {
    @Composable fun part(title: String, lines: List<String>) {
        if (lines.isEmpty()) return
        Text(title, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleSmall)
        lines.forEach { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    part("When it turns on", m.config.settings.map { (k, v) -> "${k.label}: ${k.format(v)}" }.ifEmpty { listOf("No settings change") } +
        listOfNotNull(m.config.launchPackage?.let { "Opens ${appLabel(it)}" }))
    part("When it turns off", listOf(if (m.config.settings.isEmpty()) "Nothing to restore" else "Your previous settings come back, except any you changed yourself."))
    part("Turns on automatically", m.config.activationTriggers.map { it.describe(Graph.names) })
    part("Turns off automatically", m.config.deactivationTriggers.map { it.describe(Graph.names) } +
        listOfNotNull(m.config.autoDeactivateMinutes?.let { "After $it minutes" }))
    part("Other modes", modeConflicts(m, all))
}

@Composable
private fun appLabel(pkg: String): String {
    val pm = LocalContext.current.packageManager
    return remember(pkg) { runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg) }
}

private val displayKeys = listOf(SettingKey.BRIGHTNESS, SettingKey.AUTO_BRIGHTNESS, SettingKey.SCREEN_TIMEOUT)

@Composable
fun ModeEditorScreen(nav: Nav, id: Long?, presetIndex: Int?) {
    val scope = rememberCoroutineScope()
    val modes by Graph.repo.modes.collectAsStateWithLifecycle(emptyList())
    var m by remember { mutableStateOf(ModeDef(0, "", "", "spa", ModePalette[0], 50, true, ModeConfig(), false, null)) }
    var original by remember { mutableStateOf(m) }
    var loaded by remember { mutableStateOf(id == null && presetIndex == null) }
    var pickApp by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var editTrigger by remember { mutableStateOf<Triple<Boolean, Int, Trigger?>?>(null) }

    LaunchedEffect(id, presetIndex) {
        if (id != null) Graph.repo.getMode(id)?.let { m = it.copy(icon = AppIcons.normalizeModeIcon(it.icon)) }
        presetIndex?.let { ModePresets.all.getOrNull(it) }?.let { p ->
            m = m.copy(name = p.name, description = p.description, icon = p.icon, color = p.color, priority = p.priority, config = p.config)
        }
        original = m
        loaded = true
    }
    if (!loaded) return
    val leave = rememberDiscardGuard(m != original && !saving) { nav.back() }
    fun cfg(f: (ModeConfig) -> ModeConfig) { m = m.copy(config = f(m.config)) }
    fun save() { if (!saving) { saving = true; scope.launch { Graph.repo.saveMode(m); TriggerRegistry.sync(Graph.app); nav.back() } } }
    val cs = MaterialTheme.colorScheme
    val accent = Color(m.color)

    ScreenScaffold(if (id == null) "New mode" else "Edit mode", onBack = leave, actions = {
        TextButton(enabled = m.name.isNotBlank(), onClick = { reviewing = true }) { Text("Save") }
        if (id != null) OverflowMenu("More options", listOf("Delete" to { confirmDelete = true }))
    }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = ScreenPadding).padding(bottom = 24.dp)) {
            SectionHeader("Name and icon")
            SoftCard {
                SoftTextField(m.name, { m = m.copy(name = it) }, "Name")
                Spacer(Modifier.height(8.dp))
                SoftTextField(m.description, { m = m.copy(description = it) }, "Description (optional)")
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AppIcons.modeIcons.forEach { (key, icon) ->
                        val selected = m.icon == key
                        Box(Modifier.size(48.dp).clip(MaterialTheme.shapes.small).background(if (selected) accent else Color.Transparent)
                            .selectable(selected, role = Role.RadioButton) { m = m.copy(icon = key) }.semantics { contentDescription = "$key icon" },
                            contentAlignment = Alignment.Center) { Icon(icon, null, tint = if (selected) Color.White else cs.onSurfaceVariant) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                FlowRow {
                    (ModePalette + m.color).distinct().forEachIndexed { i, c ->
                        val selected = m.color == c
                        Box(Modifier.size(48.dp).selectable(selected, role = Role.RadioButton) { m = m.copy(color = c) }.semantics { contentDescription = "Colour ${i + 1}" },
                            contentAlignment = Alignment.Center) {
                            Box(Modifier.size(30.dp).clip(CircleShape).background(Color(c))
                                .then(if (selected) Modifier.border(2.dp, cs.onSurface, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
                                if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            MissingPermissionsBanner(m.config.requiredPermissions(), Modifier.padding(top = 16.dp))

            SectionHeader("When it turns on and off")
            SoftCard {
                @Composable fun triggers(title: String, activation: Boolean, list: List<Trigger>, set: (List<Trigger>) -> Unit) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    if (list.isEmpty()) Hint("Only when you do it yourself")
                    list.forEachIndexed { i, t ->
                        BlockRow(t.describe(Graph.names), AppIcons.trigger(t), cs.primary, onEdit = { editTrigger = Triple(activation, i, t) },
                            onDelete = { set(list.filterIndexed { j, _ -> j != i }) }, onDuplicate = { set(list + t) })
                    }
                    AddButton(if (activation) "Add when to turn on" else "Add when to turn off") { editTrigger = Triple(activation, -1, null) }
                }
                triggers("Turn on", true, m.config.activationTriggers) { l -> cfg { it.copy(activationTriggers = l) } }
                Spacer(Modifier.height(16.dp))
                triggers("Turn off", false, m.config.deactivationTriggers) { l -> cfg { it.copy(deactivationTriggers = l) } }
                Spacer(Modifier.height(16.dp))
                NumberField("Turn off after (minutes, 0 = never)", m.config.autoDeactivateMinutes ?: 0,
                    { n -> cfg { it.copy(autoDeactivateMinutes = n.takeIf { v -> v > 0 }) } }, Modifier.fillMaxWidth())
            }

            @Composable fun settings(title: String, keys: List<SettingKey>) {
                SectionHeader(title)
                GroupCard(rows = keys.map { key -> @Composable {
                    val v = m.config.settings[key]
                    Column {
                        ToggleRow(key.label, if (v != null) key.format(v) else "Not changed", AppIcons.setting(key), v != null) { on ->
                            cfg { c -> c.copy(settings = if (on) c.settings + (key to key.defaultValue()) else c.settings - key) }
                        }
                        if (v != null) Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                            SettingValueEditor(key, v) { nv -> cfg { c -> c.copy(settings = c.settings + (key to nv)) } }
                        }
                    }
                } })
            }
            settings("Display", displayKeys)
            settings("Sound and Do Not Disturb", SettingKey.entries - displayKeys.toSet())
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Hint("Android doesn't let apps change ${ActionRegistry.restricted.joinToString { it.name.removePrefix("Toggle ").lowercase().replace("wi-fi", "Wi-Fi").replace("bluetooth", "Bluetooth") }}. " +
                    "A routine can open those settings for you instead.")
            }

            SectionHeader("App and notification")
            GroupCard(rows = listOf(
                { ListRow("Open an app", m.config.launchPackage?.let { appLabel(it) } ?: "None", Icons.Rounded.Apps, onClick = { pickApp = true },
                    trailing = { if (m.config.launchPackage != null) TextButton(onClick = { cfg { it.copy(launchPackage = null) } }) { Text("Clear") } }) },
                { ToggleRow("Show a notification", "While the mode is on, with a Turn off button", Icons.Rounded.Notifications, m.config.showNotification) { on -> cfg { it.copy(showNotification = on) } } },
            ))

            SectionHeader("Priority")
            SoftCard {
                SettingSlider(m.priority, 0..100, "${m.priority}", "Priority") { m = m.copy(priority = it) }
                Hint("If two modes that are on change the same setting, the one with higher priority wins.")
            }
            PrimaryButton("Review and save", { reviewing = true }, Modifier.fillMaxWidth().padding(top = 24.dp), enabled = m.name.isNotBlank())
            if (m.name.isBlank()) Hint("Add a name to save this mode.")
        }
    }

    if (reviewing) ModalBottomSheet(onDismissRequest = { reviewing = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text(m.name, style = MaterialTheme.typography.headlineSmall)
            ModeDetails(m, modes)
            if (original.active) { Spacer(Modifier.height(16.dp)); Hint("This mode is on. Changes apply the next time it turns on.") }
            Spacer(Modifier.height(20.dp))
            PrimaryButton("Save", { save() }, Modifier.fillMaxWidth(), enabled = !saving)
            TextButton({ reviewing = false }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Keep editing") }
        }
    }
    if (pickApp) AppPickerDialog({ pickApp = false }) { app -> cfg { it.copy(launchPackage = app.packageName) }; pickApp = false }
    editTrigger?.let { (activation, i, t) ->
        TriggerEditorDialog(t, modes.filter { it.id != m.id }, { editTrigger = null }) { nt ->
            fun List<Trigger>.put() = toMutableList().apply { if (i < 0) add(nt) else this[i] = nt }
            cfg { c -> if (activation) c.copy(activationTriggers = c.activationTriggers.put()) else c.copy(deactivationTriggers = c.deactivationTriggers.put()) }
            editTrigger = null
        }
    }
    if (confirmDelete) DeleteModeDialog(m, { confirmDelete = false }) { confirmDelete = false; saving = true; scope.launch { deleteMode(m); nav.back() } }
}
