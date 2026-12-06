@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.paradox.modesroutines.feature.routines

import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.paradox.modesroutines.Graph
import app.paradox.modesroutines.Nav
import app.paradox.modesroutines.Route
import app.paradox.modesroutines.background.TriggerRegistry
import app.paradox.modesroutines.core.automation.*
import app.paradox.modesroutines.core.common.*
import app.paradox.modesroutines.feature.discover.ImportExport
import app.paradox.modesroutines.ui.*
import kotlinx.coroutines.launch

@Composable
fun RoutinesScreen(nav: Nav) {
    val routines by Graph.repo.routines.collectAsStateWithLifecycle(emptyList())
    val perms = rememberPermissionState()
    val scope = rememberCoroutineScope()
    ScreenScaffold("Routines", fab = {
        ExtendedFloatingActionButton(onClick = { nav.go(Route.RoutineEdit(null)) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New") })
    }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (routines.isEmpty()) item {
                AppCard {
                    Text("No routines yet", style = MaterialTheme.typography.titleMedium)
                    Text("A routine runs actions WHEN a trigger fires, IF conditions hold. Create one or start from Discover.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.padding(top = 8.dp)) {
                        Button(onClick = { nav.go(Route.RoutineEdit(null)) }) { Text("Create routine") }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { nav.selectTab(Route.Discover) }) { Text("Browse templates") }
                    }
                }
            }
            items(routines, key = { it.id }) { r ->
                val missing = r.requiredPermissions().filter { perms[it] == false }
                AppCard(Modifier.animateContentSize(), onClick = { nav.go(Route.RoutineEdit(r.id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                (if (r.triggers.isEmpty()) "Manual" else r.triggers.joinToString(" or ") { it.describe(Graph.names) }) +
                                    " → ${r.actions.size} action${if (r.actions.size == 1) "" else "s"}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                            )
                            if (missing.isNotEmpty()) Text("Needs: " + missing.joinToString { it.title }, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error)
                        }
                        if (r.triggers.isEmpty()) IconButton(onClick = { scope.launch { Graph.engine.run(r, "Started manually", manual = true) } }) {
                            Icon(Icons.Filled.PlayArrow, "Run ${r.name}")
                        }
                        Switch(checked = r.enabled, onCheckedChange = { on ->
                            Graph.scope.launch { Graph.repo.setRoutineEnabled(r.id, on); TriggerRegistry.sync(Graph.app) }
                        })
                    }
                }
            }
        }
    }
}

@Composable
fun RoutineEditorScreen(nav: Nav, id: Long?, importJson: String?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val modes by Graph.repo.modes.collectAsStateWithLifecycle(emptyList())
    val routines by Graph.repo.routines.collectAsStateWithLifecycle(emptyList())
    var draft by remember { mutableStateOf(Routine(name = "")) }
    var loaded by remember { mutableStateOf(id == null && importJson == null) }
    var lastSuccess by remember { mutableStateOf<Long?>(null) }
    var testResult by remember { mutableStateOf<ExecutionReport?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editTrigger by remember { mutableStateOf<Pair<Int, Trigger?>?>(null) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(id, importJson) {
        if (id != null) Graph.repo.getRoutine(id)?.let { draft = it; lastSuccess = Graph.repo.lastSuccess(id)?.report?.startTime }
        if (importJson != null) ImportExport.parseRoutine(importJson).getOrNull()?.let { draft = ImportExport.review(it, Graph.repo.allModes()).routine }
        loaded = true
    }
    if (!loaded) return

    val invalidRefs = (draft.actions + draft.elseActions).flattenActions().any {
        (it is ActivateModeAction && modes.none { m -> m.id == it.modeId }) ||
            (it is DeactivateModeAction && modes.none { m -> m.id == it.modeId }) ||
            (it is ToggleModeAction && modes.none { m -> m.id == it.modeId }) ||
            (it is RunRoutineAction && routines.none { r -> r.id == it.routineId })
    }
    val canSave = draft.name.isNotBlank() && !invalidRefs

    fun save(thenBack: Boolean = true) = scope.launch {
        val newId = Graph.repo.saveRoutine(draft)
        draft = draft.copy(id = newId)
        TriggerRegistry.sync(Graph.app)
        if (thenBack) nav.back() else snackbar.showSnackbar("Saved")
    }

    ScreenScaffold(if (id == null) "New routine" else draft.name.ifBlank { "Routine" }, onBack = { nav.back() }, actions = {
        IconButton(onClick = {
            val json = ImportExport.exportRoutine(draft, modes)
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/json")
                .putExtra(Intent.EXTRA_SUBJECT, "${draft.name}.routine.json").putExtra(Intent.EXTRA_TEXT, json), "Export routine"))
        }) { Icon(Icons.Filled.Share, "Export") }
        IconButton(enabled = canSave, onClick = { save() }) { Icon(Icons.Filled.Check, "Save") }
    }) { pad ->
        Box(Modifier.padding(pad)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
                OutlinedTextField(draft.name, { draft = draft.copy(name = it) }, label = { Text("Routine name") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(draft.description, { draft = draft.copy(description = it) }, label = { Text("Description (optional)") },
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                MissingPermissionsBanner(draft.requiredPermissions())

                // WHEN
                BlockHeader("WHEN", "Any of these triggers starts the routine", MaterialTheme.colorScheme.primary)
                draft.triggers.forEachIndexed { i, t ->
                    BlockRow(t.describe(Graph.names), onEdit = { editTrigger = i to t },
                        onDelete = { draft = draft.copy(triggers = draft.triggers.toMutableList().apply { removeAt(i) }) },
                        onDuplicate = { draft = draft.copy(triggers = draft.triggers.toMutableList().apply { add(i + 1, t) }) })
                }
                if (draft.triggers.isEmpty()) Hint("No trigger: the routine only runs when you start it manually.")
                TextButton(onClick = { editTrigger = -1 to null }) { Icon(Icons.Filled.Add, null); Text(" Add trigger") }

                // IF
                BlockHeader("IF", "Checked when the routine starts", MaterialTheme.colorScheme.tertiary)
                ConditionGroupEditor(draft.condition, modes, depth = 0) { draft = draft.copy(condition = it) }

                // THEN
                BlockHeader("THEN", "Runs in order when conditions are met", MaterialTheme.colorScheme.primary)
                ActionListEditor(draft.actions, modes, routines) { draft = draft.copy(actions = it) }

                // ELSE
                BlockHeader("ELSE", "Runs when conditions are not met (optional)", MaterialTheme.colorScheme.secondary)
                ActionListEditor(draft.elseActions, modes, routines) { draft = draft.copy(elseActions = it) }

                SectionLabel("Options")
                AppCard {
                    NumberField("Cooldown between runs (seconds)", draft.cooldownSeconds, { draft = draft.copy(cooldownSeconds = it) }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    NumberField("Priority (higher runs first)", draft.priority, { draft = draft.copy(priority = it.coerceIn(0, 100)) }, Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        Text("Stop at first failed action", Modifier.weight(1f))
                        Switch(draft.stopOnFailure, { draft = draft.copy(stopOnFailure = it) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Enabled", Modifier.weight(1f))
                        Switch(draft.enabled, { draft = draft.copy(enabled = it) })
                    }
                    lastSuccess?.let { Hint("Last successful run: ${relativeTime(it)}") }
                }

                SectionLabel("Preview")
                AppCard {
                    Text(preview(draft), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }

                if (invalidRefs) Text("Some actions reference a mode or routine that doesn't exist. Edit them before saving.",
                    color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))

                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = {
                        scope.launch { testResult = Graph.engine.run(draft.copy(name = draft.name.ifBlank { "Untitled" }), "Test from builder", manual = true) }
                    }) { Icon(Icons.Filled.PlayArrow, null); Text(" Test now") }
                    Button(enabled = canSave, onClick = { save() }) { Text("Save") }
                    if (id != null) OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete") }
                }
                Hint("Test runs the real actions on this device now (conditions are evaluated, cooldown is ignored).")
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }

    editTrigger?.let { (index, t) ->
        TriggerEditorDialog(t, modes, { editTrigger = null }) { nt ->
            draft = draft.copy(triggers = draft.triggers.toMutableList().apply { if (index < 0) add(nt) else set(index, nt) })
            editTrigger = null
        }
    }
    testResult?.let { r ->
        AlertDialog(onDismissRequest = { testResult = null }, confirmButton = { TextButton(onClick = { testResult = null }) { Text("OK") } },
            title = { Text("Test: ${r.status.name.lowercase()}") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { ReportBody(r) } })
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text("Delete \"${draft.name}\"?") }, text = { Text("This cannot be undone. Export it first if you may need it again.") },
        confirmButton = { TextButton(onClick = {
            scope.launch { Graph.engine.cancel(draft.id); Graph.repo.deleteRoutine(draft.id); TriggerRegistry.sync(Graph.app); nav.back() }
        }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
}

@Composable
fun ReportBody(r: ExecutionReport) {
    if (r.conditionTrace.isNotEmpty()) {
        Text("Conditions", fontWeight = FontWeight.SemiBold)
        r.conditionTrace.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        Spacer(Modifier.height(8.dp))
    }
    if (r.steps.isNotEmpty()) Text("Actions (${r.branch})", fontWeight = FontWeight.SemiBold)
    r.steps.forEach { s ->
        Row(Modifier.padding(vertical = 3.dp)) {
            StatusDot(when (s.status) { StepStatus.SUCCESS -> StatusColors.success; StepStatus.FAILED -> StatusColors.failed; else -> StatusColors.neutral }, s.status.name)
            Column(Modifier.padding(start = 8.dp)) {
                Text(s.action, style = MaterialTheme.typography.bodyMedium)
                Text(s.message + if (s.attempts > 1) " (${s.attempts} attempts)" else "", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                s.suggestedFix?.let { Text("Fix: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
        }
    }
    r.error?.let { if (r.steps.isEmpty()) Text(it) }
}

fun preview(r: Routine): String = buildString {
    val n = Graph.names
    appendLine("ROUTINE: ${r.name.ifBlank { "Untitled" }}")
    appendLine("WHEN:")
    if (r.triggers.isEmpty()) appendLine("  Started manually") else r.triggers.forEach { appendLine("  ${it.describe(n)}") }
    if (r.condition.children.isNotEmpty()) { appendLine("IF:"); appendLine("  ${r.condition.describe(n)}") }
    appendLine("THEN:")
    if (r.actions.isEmpty()) appendLine("  Do nothing") else r.actions.forEach { appendLine("  ${it.describe(n)}") }
    appendLine("ELSE:")
    if (r.elseActions.isEmpty()) append("  Do nothing") else r.elseActions.forEach { append("  ${it.describe(n)}\n") }
}

@Composable
private fun BlockHeader(label: String, hint: String, color: Color) {
    Row(Modifier.padding(top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(color = color.copy(alpha = 0.16f), shape = MaterialTheme.shapes.small) {
            Text(label, color = color, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
        }
        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
fun BlockRow(
    text: String, onEdit: () -> Unit, onDelete: () -> Unit, onDuplicate: () -> Unit,
    onUp: (() -> Unit)? = null, onDown: (() -> Unit)? = null, warn: Boolean = false,
) {
    var menu by remember { mutableStateOf(false) }
    Card(onClick = onEdit, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = if (warn) BorderStroke(1.dp, MaterialTheme.colorScheme.error) else null) {
        Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f).padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge)
            onUp?.let { IconButton(onClick = it) { Icon(Icons.Filled.KeyboardArrowUp, "Move up") } }
            onDown?.let { IconButton(onClick = it) { Icon(Icons.Filled.KeyboardArrowDown, "Move down") } }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; onDuplicate() })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

@Composable
fun ConditionGroupEditor(group: ConditionGroup, modes: List<ModeDef>, depth: Int, onChange: (ConditionGroup) -> Unit) {
    var edit by remember { mutableStateOf<Pair<Int, Condition?>?>(null) }
    Column(Modifier.padding(start = (depth * 12).dp)) {
        if (group.children.size > 1 || depth > 0) Row(verticalAlignment = Alignment.CenterVertically) {
            Choice(listOf(LogicOp.AND to "All (AND)", LogicOp.OR to "Any (OR)"), group.op) { onChange(group.copy(op = it)) }
            Spacer(Modifier.width(8.dp))
            FilterChip(selected = group.negate, onClick = { onChange(group.copy(negate = !group.negate)) }, label = { Text("NOT") })
        }
        group.children.forEachIndexed { i, c ->
            fun replace(n: Condition?) = onChange(group.copy(children = group.children.toMutableList().apply { if (n == null) removeAt(i) else set(i, n) }))
            if (c is ConditionGroup) {
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    Column(Modifier.padding(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Group", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { replace(null) }) { Text("Remove group") }
                        }
                        ConditionGroupEditor(c, modes, depth + 1) { replace(it) }
                    }
                }
            } else {
                BlockRow(c.describe(Graph.names), onEdit = { edit = i to c }, onDelete = { replace(null) },
                    onDuplicate = { onChange(group.copy(children = group.children.toMutableList().apply { add(i + 1, c) })) })
            }
        }
        if (group.children.isEmpty() && depth == 0) Hint("No conditions: always runs THEN.")
        TextButton(onClick = { edit = -1 to null }) { Icon(Icons.Filled.Add, null); Text(" Add condition") }
    }
    edit?.let { (i, c) ->
        ConditionEditorDialog(c, modes, { edit = null }) { n ->
            onChange(group.copy(children = group.children.toMutableList().apply { if (i < 0) add(n) else set(i, n) }))
            edit = null
        }
    }
}

@Composable
fun ActionListEditor(actions: List<Action>, modes: List<ModeDef>, routines: List<Routine>, depth: Int = 0, onChange: (List<Action>) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<Triple<Int, Action, Boolean>?>(null) }
    Column(Modifier.padding(start = (depth * 12).dp)) {
        actions.forEachIndexed { i, a ->
            fun replaceAt(n: Action?) = onChange(actions.toMutableList().apply { if (n == null) removeAt(i) else this[i] = n })
            val up = if (i > 0) ({ onChange(actions.toMutableList().apply { add(i - 1, removeAt(i)) }) }) else null
            val down = if (i < actions.lastIndex) ({ onChange(actions.toMutableList().apply { add(i + 1, removeAt(i)) }) }) else null
            val dup = { onChange(actions.toMutableList().apply { add(i + 1, a) }) }
            val broken = (a is ActivateModeAction && modes.none { it.id == a.modeId }) || (a is DeactivateModeAction && modes.none { it.id == a.modeId }) ||
                (a is ToggleModeAction && modes.none { it.id == a.modeId }) || (a is RunRoutineAction && routines.none { it.id == a.routineId })
            when (a) {
                is BranchAction -> Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    Column(Modifier.padding(8.dp)) {
                        BlockRow("If / else branch", onEdit = {}, onDelete = { replaceAt(null) }, onDuplicate = dup, onUp = up, onDown = down)
                        Text("IF", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                        val cg = a.condition as? ConditionGroup ?: ConditionGroup(children = listOf(a.condition))
                        ConditionGroupEditor(cg, modes, 1) { replaceAt(a.copy(condition = it)) }
                        Text("THEN", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        ActionListEditor(a.thenActions, modes, routines, depth + 1) { replaceAt(a.copy(thenActions = it)) }
                        Text("ELSE", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                        ActionListEditor(a.elseActions, modes, routines, depth + 1) { replaceAt(a.copy(elseActions = it)) }
                    }
                }
                is RepeatAction -> Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    Column(Modifier.padding(8.dp)) {
                        BlockRow(a.describe(Graph.names), onEdit = { edit = Triple(i, a, false) }, onDelete = { replaceAt(null) }, onDuplicate = dup, onUp = up, onDown = down)
                        ActionListEditor(a.actions, modes, routines, depth + 1) { replaceAt(a.copy(actions = it)) }
                    }
                }
                else -> BlockRow(a.describe(Graph.names), onEdit = { edit = Triple(i, a, false) }, onDelete = { replaceAt(null) },
                    onDuplicate = dup, onUp = up, onDown = down, warn = broken)
            }
        }
        if (actions.isEmpty() && depth == 0) Hint("Do nothing")
        Row {
            TextButton(onClick = { picking = true }) { Icon(Icons.Filled.Add, null); Text(" Add action") }
            TextButton(onClick = { onChange(actions + WaitAction(30)) }) { Text("+ Delay") }
        }
    }
    if (picking) ActionPickerDialog({ picking = false }) { a ->
        picking = false
        if (a is BranchAction || a is StopRoutineAction) onChange(actions + a) else edit = Triple(-1, a, true)
    }
    edit?.let { (i, a, isNew) ->
        ActionEditorDialog(a, modes, routines, isNew, { edit = null }) { n ->
            onChange(actions.toMutableList().apply { if (i < 0) add(n) else set(i, n) })
            edit = null
        }
    }
}
