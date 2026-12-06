@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.paradox.modesroutines.feature.routines

import android.content.Intent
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
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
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
    val executions by remember { Graph.repo.recentExecutions(200) }.collectAsStateWithLifecycle(emptyList())
    val perms = rememberPermissionState()
    val scope = rememberCoroutineScope()
    val lastByRoutine = remember(executions) {
        executions.filter { it.report.routineId != null && it.report.status != ExecStatus.SKIPPED }
            .groupBy { it.report.routineId!! }.mapValues { it.value.first().report }
    }
    ScreenScaffold("Routines", subtitle = "${routines.count { it.enabled }} on · ${routines.size} total",
        fab = { SoftFab("New routine", Icons.Rounded.Add) { nav.go(Route.RoutineEdit(null)) } }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = listPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (routines.isEmpty()) item {
                EmptyState(Icons.Rounded.Route, "No routines yet",
                    "A routine runs actions when something happens — like plugging in your charger or arriving on campus Wi-Fi.") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("Create", { nav.go(Route.RoutineEdit(null)) }, icon = Icons.Rounded.Add)
                        TonalButton("Templates", { nav.selectTab(Route.Discover) }, icon = Icons.Rounded.Explore)
                    }
                }
            }
            items(routines, key = { it.id }) { r ->
                val missing = r.requiredPermissions().filter { perms[it] == false }
                val last = lastByRoutine[r.id]
                val icon = r.triggers.firstOrNull()?.let { AppIcons.trigger(it) } ?: Icons.Rounded.TouchApp
                SoftCard(Modifier.animateContentSize(Motion.soft()), onClick = { nav.go(Route.RoutineEdit(r.id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(icon, if (r.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, 48.dp, strong = r.enabled)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.name, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                            Text(
                                (if (r.triggers.isEmpty()) "Run manually" else r.triggers.joinToString(" or ") { it.describe(Graph.names) }) +
                                    " → ${r.actions.size} action${if (r.actions.size == 1) "" else "s"}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                            )
                        }
                        if (r.triggers.isEmpty()) {
                            FilledTonalIconButton(onClick = { scope.launch { Graph.engine.run(r, "Started manually", manual = true) } }) {
                                Icon(Icons.Rounded.PlayArrow, "Run ${r.name}")
                            }
                            Spacer(Modifier.width(4.dp))
                        }
                        SoftSwitch(r.enabled, { on -> Graph.scope.launch { Graph.repo.setRoutineEnabled(r.id, on); TriggerRegistry.sync(Graph.app) } })
                    }
                    if (missing.isNotEmpty() || last != null) {
                        Spacer(Modifier.height(12.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (missing.isNotEmpty()) StatusPill("Needs ${missing.joinToString { it.title }}", LocalTokens.current.warning)
                            if (last != null) StatusPill("${last.status.name.lowercase().replaceFirstChar { it.uppercase() }} · ${relativeTime(last.startTime)}",
                                statusColor(last.status))
                        }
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
    var testing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editTrigger by remember { mutableStateOf<Pair<Int, Trigger?>?>(null) }
    var showPreview by remember { mutableStateOf(false) }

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
    fun save() = scope.launch {
        Graph.repo.saveRoutine(draft)
        TriggerRegistry.sync(Graph.app)
        nav.back()
    }
    val cs = MaterialTheme.colorScheme
    val tokens = LocalTokens.current

    ScreenScaffold(if (id == null) "New routine" else "Edit routine", onBack = { nav.back() }, actions = {
        IconButton(onClick = {
            val json = ImportExport.exportRoutine(draft, modes)
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/json")
                .putExtra(Intent.EXTRA_SUBJECT, "${draft.name}.routine.json").putExtra(Intent.EXTRA_TEXT, json), "Export routine"))
        }) { Icon(Icons.Rounded.IosShare, "Export") }
        TextButton(enabled = canSave, onClick = { save() }) { Text("Save") }
    }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding).padding(bottom = LocalBottomBarSpace.current + 24.dp),
        ) {
            SoftTextField(draft.name, { draft = draft.copy(name = it) }, "Routine name")
            Spacer(Modifier.height(10.dp))
            SoftTextField(draft.description, { draft = draft.copy(description = it) }, "Description (optional)")
            Spacer(Modifier.height(14.dp))
            MissingPermissionsBanner(draft.requiredPermissions())
            Spacer(Modifier.height(18.dp))

            TimelineStep("When", "Any of these starts the routine", Icons.Rounded.Bolt, cs.primary) {
                draft.triggers.forEachIndexed { i, t ->
                    BlockRow(t.describe(Graph.names), AppIcons.trigger(t), cs.primary, onEdit = { editTrigger = i to t },
                        onDelete = { draft = draft.copy(triggers = draft.triggers.toMutableList().apply { removeAt(i) }) },
                        onDuplicate = { draft = draft.copy(triggers = draft.triggers.toMutableList().apply { add(i + 1, t) }) })
                }
                if (draft.triggers.isEmpty()) Hint("No trigger — you'll start this routine yourself.")
                AddButton("Add trigger") { editTrigger = -1 to null }
            }
            TimelineStep("If", "Checked when it starts", Icons.Rounded.FilterAlt, cs.tertiary) {
                ConditionGroupEditor(draft.condition, modes, depth = 0) { draft = draft.copy(condition = it) }
            }
            TimelineStep("Then", "Runs in order", Icons.Rounded.PlayArrow, cs.primary) {
                ActionListEditor(draft.actions, modes, routines) { draft = draft.copy(actions = it) }
            }
            TimelineStep("Else", "When conditions aren't met", Icons.Rounded.AltRoute, cs.onSurfaceVariant, last = true) {
                ActionListEditor(draft.elseActions, modes, routines) { draft = draft.copy(elseActions = it) }
            }

            SectionHeader("Options")
            GroupCard(rows = listOf(
                { ListRow("Enabled", "Listen for triggers", Icons.Rounded.PowerSettingsNew, cs.primary, chevron = false,
                    trailing = { SoftSwitch(draft.enabled, { draft = draft.copy(enabled = it) }) }) },
                { ListRow("Stop at first failure", "Skip remaining actions if one fails", Icons.Rounded.Block, cs.primary, chevron = false,
                    trailing = { SoftSwitch(draft.stopOnFailure, { draft = draft.copy(stopOnFailure = it) }) }) },
            ))
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField("Cooldown (s)", draft.cooldownSeconds, { draft = draft.copy(cooldownSeconds = it) }, Modifier.weight(1f))
                NumberField("Priority", draft.priority, { draft = draft.copy(priority = it.coerceIn(0, 100)) }, Modifier.weight(1f))
            }
            lastSuccess?.let { Spacer(Modifier.height(8.dp)); Hint("Last successful run ${relativeTime(it)}") }

            SectionHeader("Summary", trailing = {
                TextButton(onClick = { showPreview = !showPreview }) { Text(if (showPreview) "Hide" else "Show") }
            })
            if (showPreview) SoftCard(color = cs.surfaceContainerHigh) {
                Text(preview(draft), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }

            if (invalidRefs) {
                Spacer(Modifier.height(12.dp))
                StatusPill("Some actions point to a mode or routine that doesn't exist — edit them before saving", tokens.danger)
            }

            Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TonalButton(if (testing) "Running…" else "Test now", {
                    testing = true
                    scope.launch {
                        draft = Graph.sealSecrets(draft) // an in-progress run is persisted: never with plain secrets
                        testResult = Graph.engine.run(draft.copy(name = draft.name.ifBlank { "Untitled" }), "Test from builder", manual = true)
                        testing = false
                    }
                }, Modifier.weight(1f), enabled = !testing, icon = Icons.Rounded.PlayArrow)
                PrimaryButton("Save", { save() }, Modifier.weight(1f), enabled = canSave, icon = Icons.Rounded.Check)
            }
            Spacer(Modifier.height(8.dp))
            Hint("Test runs the real actions on this phone now. Conditions are checked; cooldown is ignored.")
            TextButton(onClick = {
                scope.launch { testResult = Graph.engine.run(draft.copy(name = draft.name.ifBlank { "Untitled" }), "Dry run from builder", manual = true, dryRun = true) }
            }) { Icon(Icons.Rounded.Science, null); Spacer(Modifier.width(6.dp)); Text("Dry run — preview without changing anything") }
            if (id != null) TextButton(onClick = { confirmDelete = true }, modifier = Modifier.padding(top = 8.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = tokens.danger)) {
                Icon(Icons.Rounded.DeleteOutline, null); Spacer(Modifier.width(6.dp)); Text("Delete routine")
            }
        }
    }

    editTrigger?.let { (index, t) ->
        TriggerEditorDialog(t, modes, { editTrigger = null }) { nt ->
            draft = draft.copy(triggers = draft.triggers.toMutableList().apply { if (index < 0) add(nt) else set(index, nt) })
            editTrigger = null
        }
    }
    testResult?.let { r ->
        AlertDialog(onDismissRequest = { testResult = null }, shape = MaterialTheme.shapes.extraLarge,
            icon = {
                Icon(when (r.status) {
                    ExecStatus.SUCCESS -> Icons.Rounded.CheckCircle; ExecStatus.FAILED -> Icons.Rounded.ErrorOutline
                    ExecStatus.PARTIAL -> Icons.Rounded.WarningAmber; else -> Icons.Rounded.Info
                }, null, tint = statusColor(r.status))
            },
            confirmButton = { TextButton(onClick = { testResult = null }) { Text("Done") } },
            title = { Text(if (r.dryRun) "Dry run (simulated)" else r.status.name.lowercase().replaceFirstChar { it.uppercase() }) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { ReportBody(r) } })
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, shape = MaterialTheme.shapes.extraLarge,
        icon = { Icon(Icons.Rounded.DeleteOutline, null) },
        title = { Text("Delete \"${draft.name}\"?") }, text = { Text("This can't be undone. Export it first if you might want it back.") },
        confirmButton = { TextButton(onClick = {
            scope.launch { Graph.engine.cancel(draft.id); Graph.repo.deleteRoutine(draft.id); TriggerRegistry.sync(Graph.app); nav.back() }
        }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
}

/** One step of the builder timeline: a node on a vertical rail, with its blocks to the right. */
@Composable
private fun TimelineStep(label: String, hint: String, icon: ImageVector, color: Color, last: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val rail = MaterialTheme.colorScheme.outlineVariant
    Column(
        Modifier.fillMaxWidth().drawBehind {
            if (!last) {
                val x = 20.dp.toPx()
                drawLine(rail, Offset(x, 44.dp.toPx()), Offset(x, size.height), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, color, 40.dp, strong = true)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(label, style = MaterialTheme.typography.titleMedium)
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(Modifier.padding(start = 52.dp, top = 10.dp, bottom = 22.dp).animateContentSize(Motion.soft()), content = content)
    }
}

@Composable
private fun AddButton(text: String, onClick: () -> Unit) {
    Row(
        Modifier.padding(top = 6.dp).clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun ReportBody(r: ExecutionReport) {
    if (r.conditionTrace.isNotEmpty()) {
        Text("Conditions", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        r.conditionTrace.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        Spacer(Modifier.height(12.dp))
    }
    if (r.steps.isNotEmpty()) {
        Text("Actions · ${r.branch.lowercase()}", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
    }
    val tokens = LocalTokens.current
    r.steps.forEach { s ->
        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
            val (ic, c) = when (s.status) {
                StepStatus.SUCCESS -> Icons.Rounded.CheckCircle to tokens.success
                StepStatus.FAILED -> Icons.Rounded.ErrorOutline to tokens.danger
                else -> Icons.Rounded.RemoveCircleOutline to tokens.neutral
            }
            Icon(ic, s.status.name, tint = c, modifier = Modifier.size(20.dp))
            Column(Modifier.padding(start = 10.dp)) {
                Text(s.action, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(s.message + if (s.attempts > 1) " · ${s.attempts} attempts" else "", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                s.suggestedFix?.let { Text("Fix: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
        }
    }
    r.error?.let { if (r.steps.isEmpty()) Text(it, style = MaterialTheme.typography.bodyMedium) }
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
fun BlockRow(
    text: String, icon: ImageVector, tint: Color,
    onEdit: () -> Unit, onDelete: () -> Unit, onDuplicate: () -> Unit,
    onUp: (() -> Unit)? = null, onDown: (() -> Unit)? = null, warn: Boolean = false,
) {
    var menu by remember { mutableStateOf(false) }
    val danger = LocalTokens.current.danger
    SoftCard(Modifier.padding(vertical = 4.dp), onClick = onEdit,
        color = if (warn) danger.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium, padding = PaddingValues(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, if (warn) danger else tint, 36.dp)
            Spacer(Modifier.width(12.dp))
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            onUp?.let { IconButton(onClick = it, Modifier.size(36.dp)) { Icon(Icons.Rounded.KeyboardArrowUp, "Move up", tint = MaterialTheme.colorScheme.onSurfaceVariant) } }
            onDown?.let { IconButton(onClick = it, Modifier.size(36.dp)) { Icon(Icons.Rounded.KeyboardArrowDown, "Move down", tint = MaterialTheme.colorScheme.onSurfaceVariant) } }
            Box {
                IconButton(onClick = { menu = true }, Modifier.size(40.dp)) { Icon(Icons.Rounded.MoreVert, "More", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                DropdownMenu(menu, { menu = false }, shape = MaterialTheme.shapes.medium) {
                    DropdownMenuItem(text = { Text("Edit") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text("Duplicate") }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }, onClick = { menu = false; onDuplicate() })
                    DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

@Composable
fun ConditionGroupEditor(group: ConditionGroup, modes: List<ModeDef>, depth: Int, onChange: (ConditionGroup) -> Unit) {
    var edit by remember { mutableStateOf<Pair<Int, Condition?>?>(null) }
    val tint = MaterialTheme.colorScheme.tertiary
    Column {
        if (group.children.size > 1 || depth > 0) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
            Choice(listOf(LogicOp.AND to "All match", LogicOp.OR to "Any matches"), group.op) { onChange(group.copy(op = it)) }
            Spacer(Modifier.width(8.dp))
            PillChip(group.negate, "Not", { onChange(group.copy(negate = !group.negate)) })
        }
        group.children.forEachIndexed { i, c ->
            fun replace(n: Condition?) = onChange(group.copy(children = group.children.toMutableList().apply { if (n == null) removeAt(i) else set(i, n) }))
            if (c is ConditionGroup) {
                SoftCard(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium, padding = PaddingValues(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AccountTree, null, tint = tint, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Group", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        TextButton(onClick = { replace(null) }) { Text("Remove") }
                    }
                    ConditionGroupEditor(c, modes, depth + 1) { replace(it) }
                }
            } else {
                BlockRow(c.describe(Graph.names), AppIcons.condition(c), tint, onEdit = { edit = i to c }, onDelete = { replace(null) },
                    onDuplicate = { onChange(group.copy(children = group.children.toMutableList().apply { add(i + 1, c) })) })
            }
        }
        if (group.children.isEmpty() && depth == 0) Hint("No conditions — it always runs Then.")
        AddButton("Add condition") { edit = -1 to null }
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
    val tint = MaterialTheme.colorScheme.primary
    Column {
        actions.forEachIndexed { i, a ->
            fun replaceAt(n: Action?) = onChange(actions.toMutableList().apply { if (n == null) removeAt(i) else this[i] = n })
            val up = if (i > 0) ({ onChange(actions.toMutableList().apply { add(i - 1, removeAt(i)) }) }) else null
            val down = if (i < actions.lastIndex) ({ onChange(actions.toMutableList().apply { add(i + 1, removeAt(i)) }) }) else null
            val dup = { onChange(actions.toMutableList().apply { add(i + 1, a) }) }
            val broken = (a is ActivateModeAction && modes.none { it.id == a.modeId }) || (a is DeactivateModeAction && modes.none { it.id == a.modeId }) ||
                (a is ToggleModeAction && modes.none { it.id == a.modeId }) || (a is RunRoutineAction && routines.none { it.id == a.routineId })
            when (a) {
                is BranchAction -> SoftCard(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium, padding = PaddingValues(10.dp)) {
                    BlockRow("If / else", AppIcons.action(a), tint, onEdit = {}, onDelete = { replaceAt(null) }, onDuplicate = dup, onUp = up, onDown = down)
                    BranchLabel("If", MaterialTheme.colorScheme.tertiary)
                    val cg = a.condition as? ConditionGroup ?: ConditionGroup(children = listOf(a.condition))
                    ConditionGroupEditor(cg, modes, 1) { replaceAt(a.copy(condition = it)) }
                    BranchLabel("Then", MaterialTheme.colorScheme.primary)
                    ActionListEditor(a.thenActions, modes, routines, depth + 1) { replaceAt(a.copy(thenActions = it)) }
                    BranchLabel("Else", MaterialTheme.colorScheme.onSurfaceVariant)
                    ActionListEditor(a.elseActions, modes, routines, depth + 1) { replaceAt(a.copy(elseActions = it)) }
                }
                is RepeatAction -> SoftCard(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium, padding = PaddingValues(10.dp)) {
                    BlockRow(a.describe(Graph.names), AppIcons.action(a), tint, onEdit = { edit = Triple(i, a, false) }, onDelete = { replaceAt(null) },
                        onDuplicate = dup, onUp = up, onDown = down)
                    ActionListEditor(a.actions, modes, routines, depth + 1) { replaceAt(a.copy(actions = it)) }
                }
                else -> BlockRow(a.describe(Graph.names), AppIcons.action(a), tint, onEdit = { edit = Triple(i, a, false) },
                    onDelete = { replaceAt(null) }, onDuplicate = dup, onUp = up, onDown = down, warn = broken)
            }
        }
        if (actions.isEmpty() && depth == 0) Hint("Do nothing")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AddButton("Add action") { picking = true }
            AddButton("Delay") { onChange(actions + WaitAction(30)) }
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

@Composable
private fun BranchLabel(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = color, modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp))
}
