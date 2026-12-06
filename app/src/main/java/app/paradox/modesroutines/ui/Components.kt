@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.paradox.modesroutines.ui

import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivity
import androidx.core.app.ActivityCompat
import app.paradox.modesroutines.Graph
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlin.math.roundToInt
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.paradox.modesroutines.core.automation.ExecStatus
import app.paradox.modesroutines.core.common.AppPermission
import app.paradox.modesroutines.core.common.SettingKey
import app.paradox.modesroutines.core.permissions.PermissionCenter

val ScreenPadding = 16.dp

// ---------------------------------------------------------------- Scaffold

/** Top-level screens ([onBack] null) have a collapsing title; sub-screens a fixed one with Back. */
@Composable
fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    fab: @Composable () -> Unit = {},
    snackbar: SnackbarHostState? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val scroll = if (onBack == null) TopAppBarDefaults.exitUntilCollapsedScrollBehavior() else TopAppBarDefaults.pinnedScrollBehavior()
    val bg = MaterialTheme.colorScheme.background
    val colors = TopAppBarDefaults.topAppBarColors(containerColor = bg, scrolledContainerColor = bg)
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = bg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (onBack == null) MediumTopAppBar(
                title = { Text(title, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = actions, colors = colors, scrollBehavior = scroll,
            ) else TopAppBar(
                title = { Text(title, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                actions = actions, colors = colors, scrollBehavior = scroll,
            )
        },
        floatingActionButton = fab,
        snackbarHost = { if (snackbar != null) SnackbarHost(snackbar) },
        content = content,
    )
}

@Composable
fun listPadding(top: Dp = 4.dp) = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = top, bottom = 24.dp)

// ---------------------------------------------------------------- Cards & surfaces

/** Flat grouped surface. Depth comes from colour only. */
@Composable
fun SoftCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    shape: Shape = MaterialTheme.shapes.large,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().clip(shape)
            .background(if (color.alpha < 1f) color.compositeOver(MaterialTheme.colorScheme.surfaceContainer) else color)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

@Composable
fun IconBadge(icon: ImageVector, tint: Color, size: Dp = 40.dp, strong: Boolean = false, description: String? = null) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(if (strong) tint else tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = if (strong) Color.White else tint, modifier = Modifier.size(size * 0.55f))
    }
}

@Composable
fun ModeAvatar(iconKey: String, color: Long, active: Boolean = true, size: Dp = 40.dp) =
    IconBadge(AppIcons.mode(iconKey), Color(color), size, strong = active)

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).semantics { heading() })
        trailing?.invoke()
    }
}

/** Grouped rows separated by thin dividers. */
@Composable
fun GroupCard(modifier: Modifier = Modifier, rows: List<@Composable () -> Unit>, dividerInset: Dp = 72.dp) {
    SoftCard(modifier, padding = PaddingValues(vertical = 4.dp)) {
        rows.forEachIndexed { i, row ->
            row()
            if (i < rows.lastIndex) HorizontalDivider(Modifier.padding(start = dividerInset, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
fun ListRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    tint: Color = MaterialTheme.colorScheme.primary,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { IconBadge(icon, tint, 40.dp); Spacer(Modifier.width(16.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

/** Setting row where the whole row is the switch. */
@Composable
fun ToggleRow(title: String, subtitle: String? = null, icon: ImageVector? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Box(Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange)) {
        ListRow(title, subtitle, icon, trailing = { Spacer(Modifier.width(12.dp)); SoftSwitch(checked, null) })
    }
}

/** Back handling for editors: asks before throwing away changes. Returns the action for the Back button. */
@Composable
fun rememberDiscardGuard(dirty: Boolean, onLeave: () -> Unit): () -> Unit {
    var asking by remember { mutableStateOf(false) }
    BackHandler(enabled = dirty) { asking = true }
    if (asking) ConfirmDialog("Discard changes?", "Your changes haven't been saved.", "Discard", onDismiss = { asking = false }) { asking = false; onLeave() }
    return { if (dirty) asking = true else onLeave() }
}

/** "+" in the app bar with a choice of things to create. */
@Composable
fun AddMenu(items: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.Add, "Create") }
        DropdownMenu(open, { open = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.small,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            items.forEach { (label, action) -> DropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() }) }
        }
    }
}

@Composable
fun SoftSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true, label: String? = null) {
    Switch(
        modifier = if (label != null) Modifier.semantics { contentDescription = label } else Modifier,
        checked = checked, onCheckedChange = onCheckedChange, enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
            checkedTrackColor = MaterialTheme.colorScheme.primary,
            uncheckedThumbColor = MaterialTheme.colorScheme.outline,
            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            uncheckedBorderColor = Color.Transparent,
        ),
        thumbContent = null,
    )
}

@Composable
fun PillChip(selected: Boolean, label: String, onClick: () -> Unit, icon: ImageVector? = null) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) },
        leadingIcon = icon?.let { { Icon(it, null, Modifier.size(18.dp)) } },
        shape = CircleShape,
        border = FilterChipDefaults.filterChipBorder(true, selected, borderColor = MaterialTheme.colorScheme.outlineVariant),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    )
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    Button(onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = CircleShape, contentPadding = PaddingValues(horizontal = 20.dp)) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text)
    }
}

@Composable
fun TonalButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    FilledTonalButton(onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = CircleShape, contentPadding = PaddingValues(horizontal = 20.dp)) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text)
    }
}

@Composable
fun statusColor(s: ExecStatus): Color = when (s) {
    ExecStatus.SUCCESS -> LocalTokens.current.success
    ExecStatus.FAILED -> LocalTokens.current.danger
    ExecStatus.PARTIAL, ExecStatus.INTERRUPTED -> LocalTokens.current.warning
    else -> LocalTokens.current.neutral
}

/** Plain-language result. A partial or skipped run is never called completed. */
fun ExecStatus.label() = when (this) {
    ExecStatus.SUCCESS -> "Completed"
    ExecStatus.PARTIAL -> "Partially completed"
    ExecStatus.FAILED -> "Failed"
    ExecStatus.SKIPPED -> "Skipped"
    ExecStatus.CANCELLED -> "Cancelled"
    ExecStatus.INTERRUPTED -> "Interrupted"
}

fun ExecStatus.icon(): ImageVector = when (this) {
    ExecStatus.SUCCESS -> Icons.Rounded.CheckCircle
    ExecStatus.FAILED -> Icons.Rounded.ErrorOutline
    ExecStatus.PARTIAL -> Icons.Rounded.WarningAmber
    ExecStatus.INTERRUPTED -> Icons.Rounded.PauseCircle
    ExecStatus.CANCELLED -> Icons.Rounded.Cancel
    ExecStatus.SKIPPED -> Icons.Rounded.RemoveCircleOutline
}

/** Small coloured status text. */
@Composable
fun StatusPill(text: String, color: Color) = Text(text, style = MaterialTheme.typography.bodySmall, color = color)

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, destructive: Boolean = true, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = if (destructive) LocalTokens.current.danger else MaterialTheme.colorScheme.primary) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

/** Overflow menu: label to action. */
@Composable
fun OverflowMenu(description: String, items: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, description, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        DropdownMenu(open, { open = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.small,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            items.forEach { (label, action) -> DropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() }) }
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, action: (@Composable () -> Unit)? = null) {
    SoftCard(padding = PaddingValues(28.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            if (action != null) { Spacer(Modifier.height(18.dp)); action() }
        }
    }
}

// ---------------------------------------------------------------- Permissions

/** Re-evaluates live permission state whenever the screen resumes (user may return from system settings). */
@Composable
fun rememberPermissionState(): Map<AppPermission, Boolean> {
    val ctx = LocalContext.current
    var state by remember { mutableStateOf(PermissionCenter.snapshot(ctx)) }
    LifecycleResumeEffect(Unit) {
        state = PermissionCenter.snapshot(ctx)
        onPauseOrDispose { }
    }
    return state
}

/**
 * Asks for access the right way: Android's dialog for runtime permissions, its settings page for special access.
 * Once Android stops showing the dialog (denied before), it opens settings so the button never does nothing.
 */
@Composable
fun rememberPermissionRequester(onResult: () -> Unit = {}): (AppPermission) -> Unit {
    val ctx = LocalContext.current
    val activity = LocalActivity.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onResult() }
    return remember(launcher, activity) {
        { p: AppPermission ->
            val runtime = PermissionCenter.runtimePermissions(p)
            val rationale = runtime != null && activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, runtime[0])
            if (runtime != null && !PermissionCenter.dialogExhausted(p.name in Graph.prefs.askedPermissions, rationale)) {
                Graph.prefs.askedPermissions += p.name
                launcher.launch(runtime)
            } else PermissionCenter.openSettings(ctx, p)
        }
    }
}

@Composable
fun MissingPermissionsBanner(required: Set<AppPermission>, modifier: Modifier = Modifier) {
    val state = rememberPermissionState()
    val missing = required.filter { state[it] == false }
    if (missing.isEmpty()) return
    val request = rememberPermissionRequester()
    val warn = LocalTokens.current.warning
    SoftCard(modifier, padding = PaddingValues(vertical = 8.dp)) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WarningAmber, null, tint = warn)
            Spacer(Modifier.width(10.dp))
            Text("Needs access to work",
                style = MaterialTheme.typography.titleSmall)
        }
        missing.forEach { p ->
            ListRow(p.title, p.why, AppIcons.permission(p), warn,
                trailing = { TextButton(onClick = { request(p) }) { Text("Allow") } })
        }
    }
}

// ---------------------------------------------------------------- Inputs

@Composable
fun SettingSlider(value: Int, range: IntRange, text: String, description: String, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value = value.toFloat(), onValueChange = { onChange(it.roundToInt()) }, valueRange = range.first.toFloat()..range.last.toFloat(),
            modifier = Modifier.weight(1f).semantics { contentDescription = description; stateDescription = text },
            colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        )
        Text(text, Modifier.widthIn(min = 64.dp).padding(start = 12.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/** Editor for a setting value: slider for ranges, chips for choices. */
@Composable
fun SettingValueEditor(key: SettingKey, value: Int, onChange: (Int) -> Unit) {
    if (key.isChoice) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            key.choices().forEach { (v, label) -> PillChip(value == v, label, { onChange(v) }) }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SettingSlider(value, key.min..key.max, key.format(value), key.label) { onChange(((it.toFloat() / key.step).roundToInt() * key.step).coerceIn(key.min, key.max)) }
        }
    }
}

@Composable
fun softFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
)

@Composable
fun SoftTextField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier,
                  singleLine: Boolean = true, minLines: Int = 1, leading: ImageVector? = null) {
    OutlinedTextField(
        value, onValueChange, modifier = modifier.fillMaxWidth(), label = { Text(label) }, singleLine = singleLine,
        minLines = minLines, shape = MaterialTheme.shapes.medium, colors = softFieldColors(),
        leadingIcon = leading?.let { { Icon(it, null) } },
    )
}

@Composable
fun NumberField(label: String, value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text, onValueChange = { s -> text = s.filter { it.isDigit() }.take(7); text.toIntOrNull()?.let(onChange) },
        label = { Text(label) }, singleLine = true, modifier = modifier,
        shape = MaterialTheme.shapes.medium, colors = softFieldColors(),
    )
}

@Composable
fun <T> DropdownField(label: String, options: List<T>, selected: T?, display: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        OutlinedTextField(
            value = selected?.let(display) ?: "", onValueChange = {}, readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            shape = MaterialTheme.shapes.medium, colors = softFieldColors(),
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = MaterialTheme.shapes.medium) {
            options.forEach { o -> DropdownMenuItem(text = { Text(display(o)) }, onClick = { onSelect(o); open = false }) }
        }
    }
}

data class InstalledApp(val label: String, val packageName: String)

@Composable
fun AppPickerDialog(onDismiss: () -> Unit, onPick: (InstalledApp) -> Unit) {
    val ctx = LocalContext.current
    val apps = remember {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .map { InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.packageName }.filter { it.packageName != ctx.packageName }.sortedBy { it.label.lowercase() }
    }
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Choose app") }, shape = MaterialTheme.shapes.extraLarge,
        text = {
            Column {
                SoftTextField(query, { query = it }, "Search", leading = Icons.Rounded.Search)
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(apps.filter { it.label.contains(query, true) || it.packageName.contains(query, true) }) { a ->
                        Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onPick(a) }.padding(12.dp)) {
                            Text(a.label, style = MaterialTheme.typography.bodyLarge)
                            Text(a.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
    )
}

@Composable
fun KeyValue(key: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(key, modifier = Modifier.weight(0.4f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Text(value, modifier = Modifier.weight(0.6f), style = MaterialTheme.typography.bodyMedium)
    }
}

fun relativeTime(ms: Long, now: Long = System.currentTimeMillis()): String {
    val d = (now - ms) / 1000
    return when {
        d < 60 -> "just now"
        d < 3600 -> "${d / 60} min ago"
        d < 86_400 -> "${d / 3600} h ago"
        else -> "${d / 86_400} d ago"
    }
}
