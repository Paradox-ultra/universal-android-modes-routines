@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.paradox.modesroutines.feature.routines

import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import app.paradox.modesroutines.core.device.CapabilityDetector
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
    val loaded by Graph.repo.routines.collectAsStateWithLifecycle(null)
    val executions by remember { Graph.repo.recentExecutions(200) }.collectAsStateWithLifecycle(emptyList())
    val runs by Graph.repo.activeRuns.collectAsStateWithLifecycle(emptyMap())
    val perms = rememberPermissionState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var enabling by remember { mutableStateOf<Routine?>(null) }
    var deleting by remember { mutableStateOf<Routine?>(null) }
    var running by remember { mutableStateOf<Routine?>(null) }
    val lastByRoutine = remember(executions) {
        executions.filter { it.report.routineId != null && it.report.status != ExecStatus.SKIPPED && !it.report.dryRun }
            .groupBy { it.report.routineId!! }.mapValues { it.value.first().report }
    }
    fun setEnabled(r: Routine, on: Boolean) { Graph.scope.launch { Graph.repo.setRoutineEnabled(r.id, on); TriggerRegistry.sync(Graph.app) } }

    ScreenScaffold("Routines", snackbar = snackbar, actions = {
        IconButton(onClick = { nav.go(Route.RoutineEdit(null)) }) { Icon(Icons.Rounded.Add, "New routine") }
    }) { pad ->
        val routines = loaded ?: return@ScreenScaffold
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = listPadding()) {
            if (routines.isEmpty()) item {
                EmptyState(Icons.Rounded.Route, "No routines yet", "A routine does things for you when something happens, like plugging in your charger.") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton("Create a routine", { nav.go(Route.RoutineEdit(null)) }, Modifier.fillMaxWidth())
                        TonalButton("Browse ready-made ones", { nav.selectTab(Route.Discover) }, Modifier.fillMaxWidth())
                    }
                }
            } else item {
                GroupCard(dividerInset = 16.dp, rows = routines.map { r -> @Composable {
                    RoutineRow(r, lastByRoutine[r.id], runs[r.id], r.requiredPermissions().firstOrNull { perms[it] == false },
                        onOpen = { nav.go(Route.RoutineEdit(r.id)) },
                        onEnabled = { on -> if (on && needsEnableWarning(r)) enabling = r else setEnabled(r, on) },
                        menu = listOf(
                            "Run now" to { running = r },
                            "Edit" to { nav.go(Route.RoutineEdit(r.id)) },
                            "Duplicate" to { Graph.scope.launch { Graph.repo.saveRoutine(r.copy(id = 0, name = "${r.name} copy", enabled = false, lastRunAt = null)) }; Unit },
                            "Delete" to { deleting = r },
                        ))
                } })
            }
        }
    }
    enabling?.let { r ->
        ConfirmDialog("Turn on ${r.name}?", "Check what it does first.\n\n${r.summary(Graph.names)}", "Turn on", destructive = false,
            onDismiss = { enabling = null }) { setEnabled(r, true); enabling = null }
    }
    running?.let { r ->
        ConfirmDialog("Run ${r.name} now?", r.summary(Graph.names), "Run", destructive = false, onDismiss = { running = null }) {
            running = null
            scope.launch {
                val result = Graph.engine.run(r, "Started manually", manual = true)
                snackbar.showSnackbar("${r.name}: ${result.status.label()}" + (result.error?.let { ". $it" } ?: ""))
            }
        }
    }
    deleting?.let { r ->
        ConfirmDialog("Delete ${r.name}?", "This can't be undone.", "Delete", onDismiss = { deleting = null }) {
            deleting = null
            scope.launch { Graph.engine.cancel(r.id); Graph.repo.deleteRoutine(r.id); TriggerRegistry.sync(Graph.app) }
        }
    }
}

/** Never run yet (which includes everything imported) or sends data over the network: show what it does before it can start on its own. */
fun needsEnableWarning(r: Routine) = r.lastRunAt == null || (r.actions + r.elseActions).flattenActions().any { it is HttpAction }

@Composable
private fun RoutineRow(r: Routine, last: ExecutionReport?, waiting: Boolean?, missing: AppPermission?, onOpen: () -> Unit, onEnabled: (Boolean) -> Unit, menu: List<Pair<String, () -> Unit>>) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).heightIn(min = 72.dp).padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.name, style = MaterialTheme.typography.bodyLarge)
            Text(r.summary(Graph.names), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            when {
                waiting != null -> StatusPill(if (waiting) "Waiting" else "Running", cs.primary)
                missing != null -> StatusPill("Needs ${missing.title}", LocalTokens.current.warning)
                last != null -> StatusPill("${last.status.label()} · ${relativeTime(last.startTime)}", if (last.status == ExecStatus.SUCCESS) cs.onSurfaceVariant else statusColor(last.status))
            }
        }
        Spacer(Modifier.width(8.dp))
        SoftSwitch(r.enabled, onEnabled, label = r.name)
        OverflowMenu("More options for ${r.name}", menu)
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
    var confirmRun by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var original by remember { mutableStateOf<Routine?>(null) }

    LaunchedEffect(id, importJson) {
        if (id != null) Graph.repo.getRoutine(id)?.let { draft = it; lastSuccess = Graph.repo.lastSuccess(id)?.report?.startTime }
        if (importJson != null) ImportExport.parseRoutine(importJson).getOrNull()?.let { draft = ImportExport.review(it, Graph.repo.allModes()).routine }
        original = if (importJson != null) null else draft // an import is unsaved work from the start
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
    fun save() {
        if (saving) return
        saving = true
        scope.launch { Graph.repo.saveRoutine(draft); TriggerRegistry.sync(Graph.app); nav.back() }
    }
    val leave = rememberDiscardGuard(!saving && draft != original) { nav.back() }
    val cs = MaterialTheme.colorScheme
    val tokens = LocalTokens.current

    ScreenScaffold(if (id == null) "New routine" else "Edit routine", onBack = leave, actions = {
        TextButton(enabled = canSave, onClick = { save() }) { Text("Save") }
        OverflowMenu("More options", listOfNotNull("Share as a file" to {
            val json = ImportExport.exportRoutine(draft, modes)
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/json")
                .putExtra(Intent.EXTRA_SUBJECT, "${draft.name}.routine.json").putExtra(Intent.EXTRA_TEXT, json), "Share routine"))
        }, if (id != null) "Delete" to { confirmDelete = true } else null))
    }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding).padding(bottom = 24.dp),
        ) {
            SoftTextField(draft.name, { draft = draft.copy(name = it) }, "Routine name")
            Spacer(Modifier.height(10.dp))
            SoftTextField(draft.description, { draft = draft.copy(description = it) }, "Description (optional)")
            SectionHeader("In short")
            SoftCard { Text(draft.summary(Graph.names), style = MaterialTheme.typography.bodyLarge) }
            MissingPermissionsBanner(draft.requiredPermissions(), Modifier.padding(top = 16.dp))
            Spacer(Modifier.height(24.dp))

            TimelineStep("When", "Any one of these starts it", Icons.Rounded.Bolt, cs.primary) {
                draft.triggers.forEachIndexed { i, t ->
                    BlockRow(t.describe(Graph.names), AppIcons.trigger(t), cs.primary, onEdit = { editTrigger = i to t },
                        onDelete = { draft = draft.copy(triggers = draft.triggers.toMutableList().apply { removeAt(i) }) },
                        onDuplicate = { draft = draft.copy(triggers = draft.triggers.toMutableList().apply { add(i + 1, t) }) })
                }
                if (draft.triggers.isEmpty()) Hint("Nothing added. You'll start it yourself.")
                AddButton("Add when to start") { editTrigger = -1 to null }
            }
            TimelineStep("If", "Only if this is true", Icons.Rounded.FilterAlt, cs.primary) {
                ConditionGroupEditor(draft.condition, modes, depth = 0) { draft = draft.copy(condition = it) }
            }
            TimelineStep("Then", "Do these in order", Icons.Rounded.PlayArrow, cs.primary) {
                ActionListEditor(draft.actions, modes, routines) { draft = draft.copy(actions = it) }
            }
            TimelineStep("Otherwise", "Do these if it isn't true", Icons.Rounded.AltRoute, cs.primary, last = true) {
                ActionListEditor(draft.elseActions, modes, routines) { draft = draft.copy(elseActions = it) }
            }

            SectionHeader("Options")
            GroupCard(rows = listOf(
                { ToggleRow("On", "Start on its own", Icons.Rounded.PowerSettingsNew, draft.enabled) { draft = draft.copy(enabled = it) } },
                { ToggleRow("Stop if something fails", "Skip the remaining actions", Icons.Rounded.Block, draft.stopOnFailure) { draft = draft.copy(stopOnFailure = it) } },
            ))
            Spacer(Modifier.height(12.dp))
            NumberField("Wait between runs (seconds)", draft.cooldownSeconds, { draft = draft.copy(cooldownSeconds = it) }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            NumberField("Priority (0 to 100)", draft.priority, { draft = draft.copy(priority = it.coerceIn(0, 100)) }, Modifier.fillMaxWidth())

            SectionHeader("Try it")
            GroupCard(rows = listOf(
                { ListRow("Preview", "See what would happen without changing anything", Icons.Rounded.Visibility, onClick = {
                    if (!testing) { testing = true
                        scope.launch {
                            testResult = Graph.engine.run(draft.copy(name = draft.name.ifBlank { "Untitled" }), "Preview", manual = true, dryRun = true)
                            testing = false
                        } }
                }) },
                { ListRow(if (testing) "Running…" else "Run now", lastSuccess?.let { "Last completed ${relativeTime(it)}" } ?: "Really does the actions on this phone",
                    Icons.Rounded.PlayArrow, onClick = { if (!testing) confirmRun = true }) },
            ))

            Spacer(Modifier.height(24.dp))
            if (invalidRefs) Text("An action uses a mode or routine that doesn't exist. Edit it before saving.", style = MaterialTheme.typography.bodyMedium, color = tokens.danger)
            PrimaryButton("Save", { save() }, Modifier.fillMaxWidth(), enabled = canSave && !saving)
            if (draft.name.isBlank()) Hint("Add a name to save this routine.")
        }
    }

    if (confirmRun) ConfirmDialog("Run it now?", draft.summary(Graph.names), "Run", destructive = false, onDismiss = { confirmRun = false }) {
        confirmRun = false; testing = true
        scope.launch {
            draft = Graph.sealSecrets(draft) // an in-progress run is persisted: never with plain secrets
            testResult = Graph.engine.run(draft.copy(name = draft.name.ifBlank { "Untitled" }), "Test from builder", manual = true)
            testing = false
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
            icon = { Icon(r.status.icon(), null, tint = statusColor(r.status)) },
            confirmButton = { TextButton(onClick = { testResult = null }) { Text("Done") } },
            title = { Text(if (r.dryRun) "Preview: nothing was changed" else r.status.label()) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { ReportBody(r) } })
    }
    if (confirmDelete) ConfirmDialog("Delete ${draft.name}?", "This can't be undone.", "Delete", onDismiss = { confirmDelete = false }) {
        confirmDelete = false; saving = true
        scope.launch { Graph.engine.cancel(draft.id); Graph.repo.deleteRoutine(draft.id); TriggerRegistry.sync(Graph.app); nav.back() }
    }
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
        Row(verticalAlignment = Alignment.Top) {
            IconBadge(icon, color, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(Modifier.padding(start = 52.dp, top = 10.dp, bottom = 22.dp).animateContentSize(Motion.soft()), content = content)
    }
}

@Composable
fun AddButton(text: String, onClick: () -> Unit) {
    TextButton(onClick, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
        Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text)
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
        Text(if (r.branch == "ELSE") "Actions (Otherwise)" else "Actions", style = MaterialTheme.typography.titleSmall)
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

@Composable
fun BlockRow(
    text: String, icon: ImageVector, tint: Color,
    onEdit: (() -> Unit)?, onDelete: () -> Unit, onDuplicate: () -> Unit,
    onUp: (() -> Unit)? = null, onDown: (() -> Unit)? = null, warning: String? = null,
) {
    SoftCard(Modifier.padding(vertical = 4.dp), onClick = onEdit, color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium, padding = PaddingValues(start = 12.dp, top = 4.dp, bottom = 4.dp)) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(22.dp), tint = tint)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(text, style = MaterialTheme.typography.bodyMedium)
                if (warning != null) StatusPill(warning, LocalTokens.current.warning)
            }
            OverflowMenu("Options for $text", listOfNotNull(
                onEdit?.let { "Edit" to it }, onUp?.let { "Move up" to it }, onDown?.let { "Move down" to it },
                "Duplicate" to onDuplicate, "Remove" to onDelete))
        }
    }
}

@Composable
fun ConditionGroupEditor(group: ConditionGroup, modes: List<ModeDef>, depth: Int, onChange: (ConditionGroup) -> Unit) {
    var edit by remember { mutableStateOf<Pair<Int, Condition?>?>(null) }
    val tint = MaterialTheme.colorScheme.primary
    Column {
        if (group.children.size > 1 || depth > 0 || group.negate) Column(Modifier.padding(bottom = 4.dp)) {
            Choice(listOf(LogicOp.AND to "All are true", LogicOp.OR to "At least one is true"), group.op) { onChange(group.copy(op = it)) }
            PillChip(group.negate, "Reverse (when not true)", { onChange(group.copy(negate = !group.negate)) })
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
        if (group.children.isEmpty() && depth == 0) Hint("Nothing added. It always runs.")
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
    val ctx = LocalContext.current
    val caps = remember { CapabilityDetector.actions(ctx).associateBy { it.name } }
    Column {
        actions.forEachIndexed { i, a ->
            fun replaceAt(n: Action?) = onChange(actions.toMutableList().apply { if (n == null) removeAt(i) else this[i] = n })
            val up = if (i > 0) ({ onChange(actions.toMutableList().apply { add(i - 1, removeAt(i)) }) }) else null
            val down = if (i < actions.lastIndex) ({ onChange(actions.toMutableList().apply { add(i + 1, removeAt(i)) }) }) else null
            val dup = { onChange(actions.toMutableList().apply { add(i + 1, a) }) }
            val broken = (a is ActivateModeAction && modes.none { it.id == a.modeId }) || (a is DeactivateModeAction && modes.none { it.id == a.modeId }) ||
                (a is ToggleModeAction && modes.none { it.id == a.modeId }) || (a is RunRoutineAction && routines.none { it.id == a.routineId })
            val warning = when {
                broken -> "Choose a mode or routine that exists"
                caps[ActionRegistry.descriptorFor(a)?.displayName]?.status == CapabilityStatus.UNSUPPORTED -> "Not supported on this phone"
                else -> null
            }
            when (a) {
                is BranchAction -> SoftCard(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.medium, padding = PaddingValues(10.dp)) {
                    BlockRow("Choose between two paths", AppIcons.action(a), tint, onEdit = null, onDelete = { replaceAt(null) }, onDuplicate = dup, onUp = up, onDown = down)
                    BranchLabel("If", MaterialTheme.colorScheme.primary)
                    val cg = a.condition as? ConditionGroup ?: ConditionGroup(children = listOf(a.condition))
                    ConditionGroupEditor(cg, modes, 1) { replaceAt(a.copy(condition = it)) }
                    BranchLabel("Then", MaterialTheme.colorScheme.primary)
                    ActionListEditor(a.thenActions, modes, routines, depth + 1) { replaceAt(a.copy(thenActions = it)) }
                    BranchLabel("Otherwise", MaterialTheme.colorScheme.onSurfaceVariant)
                    ActionListEditor(a.elseActions, modes, routines, depth + 1) { replaceAt(a.copy(elseActions = it)) }
                }
                is RepeatAction -> SoftCard(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.medium, padding = PaddingValues(10.dp)) {
                    BlockRow(a.describe(Graph.names), AppIcons.action(a), tint, onEdit = { edit = Triple(i, a, false) }, onDelete = { replaceAt(null) },
                        onDuplicate = dup, onUp = up, onDown = down)
                    ActionListEditor(a.actions, modes, routines, depth + 1) { replaceAt(a.copy(actions = it)) }
                }
                else -> BlockRow(a.describe(Graph.names), AppIcons.action(a), tint, onEdit = { edit = Triple(i, a, false) },
                    onDelete = { replaceAt(null) }, onDuplicate = dup, onUp = up, onDown = down, warning = warning)
            }
        }
        if (actions.isEmpty() && depth == 0) Hint("Nothing added")
        FlowRow {
            AddButton("Add action") { picking = true }
            AddButton("Add a wait") { onChange(actions + WaitAction(30)) }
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
