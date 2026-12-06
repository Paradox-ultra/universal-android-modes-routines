@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.paradox.modesroutines.ui

import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.paradox.modesroutines.core.automation.ExecStatus
import app.paradox.modesroutines.core.common.AppPermission
import app.paradox.modesroutines.core.common.SettingKey
import app.paradox.modesroutines.core.permissions.PermissionCenter

/** Space reserved at the bottom of every screen for the floating navigation bar. */
val LocalBottomBarSpace = compositionLocalOf { 0.dp }

val ScreenPadding = 20.dp

// ---------------------------------------------------------------- Scaffold

@Composable
fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    fab: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val scroll = if (onBack == null) TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    else TopAppBarDefaults.pinnedScrollBehavior()
    val bg = MaterialTheme.colorScheme.background
    val colors = TopAppBarDefaults.topAppBarColors(containerColor = bg, scrolledContainerColor = bg)
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = bg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (onBack == null) LargeTopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (subtitle != null && scroll.state.collapsedFraction < 0.5f) Text(
                            subtitle, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        )
                    }
                },
                actions = actions, colors = colors, scrollBehavior = scroll,
            ) else TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                actions = actions, colors = colors, scrollBehavior = scroll,
            )
        },
        floatingActionButton = { Box(Modifier.padding(bottom = LocalBottomBarSpace.current)) { fab() } },
        content = content,
    )
}

/** Bottom content padding that clears the floating navigation bar. */
@Composable
fun listPadding(top: Dp = 4.dp) = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = top,
    bottom = LocalBottomBarSpace.current + 32.dp)

@Composable
fun SoftFab(text: String, icon: ImageVector, onClick: () -> Unit) {
    ExtendedFloatingActionButton(
        onClick = onClick, icon = { Icon(icon, null) }, text = { Text(text) },
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
        elevation = FloatingActionButtonDefaults.elevation(2.dp, 4.dp, 2.dp, 3.dp),
    )
}

// ---------------------------------------------------------------- Cards & surfaces

/** Interaction source + spring scale for a soft "press-in" feel. */
@Composable
fun rememberPressScale(): Pair<MutableInteractionSource, Float> {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.975f else 1f, Motion.bouncy(), label = "press")
    return source to scale
}

@Composable
fun SoftCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    shape: Shape = MaterialTheme.shapes.large,
    padding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val (source, scale) = rememberPressScale()
    val shadow = LocalTokens.current.cardShadow
    // Translucent tints are composited onto the card surface so the shadow never shows through.
    val base = MaterialTheme.colorScheme.surfaceContainer
    val opaque = if (color.alpha < 1f) color.compositeOver(base) else color
    Column(
        modifier
            .fillMaxWidth()
            .scale(if (onClick != null) scale else 1f)
            .then(if (shadow) Modifier.shadow(10.dp, shape, ambientColor = Color(0x14000000), spotColor = Color(0x10000000)) else Modifier)
            .clip(shape)
            .background(opaque)
            .then(if (onClick != null) Modifier.clickable(interactionSource = source, indication = ripple(), role = Role.Button, onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

/** Kept for existing call sites. */
@Composable
fun AppCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    SoftCard(modifier, onClick, content = content)

@Composable
fun IconBadge(icon: ImageVector, tint: Color, size: Dp = 44.dp, strong: Boolean = false, description: String? = null) {
    val bg by animateColorAsState(if (strong) tint else tint.copy(alpha = 0.15f), Motion.soft(), label = "badgeBg")
    val fg by animateColorAsState(if (strong) Color.White else tint, Motion.soft(), label = "badgeFg")
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.34f)).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = fg, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
fun ModeAvatar(iconKey: String, color: Long, active: Boolean = true, size: Dp = 48.dp) =
    IconBadge(AppIcons.mode(iconKey), Color(color), size, strong = active)

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = 4.dp, top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Kept name; sentence-case header instead of the old tracked uppercase label. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) = SectionHeader(text, modifier)

/** Card holding grouped rows separated by inset dividers (settings-style). */
@Composable
fun GroupCard(modifier: Modifier = Modifier, rows: List<@Composable () -> Unit>) {
    SoftCard(modifier, padding = PaddingValues(vertical = 6.dp)) {
        rows.forEachIndexed { i, row ->
            row()
            if (i < rows.lastIndex) HorizontalDivider(Modifier.padding(start = 76.dp, end = 18.dp), color = MaterialTheme.colorScheme.outlineVariant)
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
    chevron: Boolean = onClick != null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { IconBadge(icon, tint, 42.dp); Spacer(Modifier.width(16.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
        if (chevron) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SoftSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true) {
    Switch(
        checked = checked, onCheckedChange = onCheckedChange, enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
            checkedTrackColor = MaterialTheme.colorScheme.primary,
            uncheckedThumbColor = MaterialTheme.colorScheme.surfaceContainerLowest,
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
        border = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    )
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    Button(onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = CircleShape, contentPadding = PaddingValues(horizontal = 22.dp)) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text)
    }
}

@Composable
fun TonalButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    FilledTonalButton(onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = CircleShape, contentPadding = PaddingValues(horizontal = 22.dp)) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text)
    }
}

@Composable
fun statusColor(s: ExecStatus): Color = when (s) {
    ExecStatus.SUCCESS -> StatusColors.success
    ExecStatus.FAILED -> StatusColors.failed
    ExecStatus.PARTIAL -> StatusColors.partial
    else -> StatusColors.neutral
}

@Composable
fun StatusDot(color: Color, label: String, size: Dp = 10.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color).semantics { contentDescription = label })
}

/** Small rounded status label, e.g. "Active" or "Failed". */
@Composable
fun StatusPill(text: String, color: Color) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = color,
        modifier = Modifier.clip(CircleShape).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, action: (@Composable () -> Unit)? = null) {
    SoftCard(padding = PaddingValues(28.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            IconBadge(icon, MaterialTheme.colorScheme.primary, 64.dp)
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

/** Requests a permission: runtime dialog when possible, otherwise opens the matching system settings page. */
@Composable
fun rememberPermissionRequester(onResult: () -> Unit = {}): (AppPermission) -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onResult() }
    return remember(launcher) {
        { p: AppPermission ->
            val runtime = PermissionCenter.runtimePermissions(p)
            if (runtime != null) launcher.launch(runtime)
            else runCatching { ctx.startActivity(PermissionCenter.settingsIntent(ctx, p)) }
        }
    }
}

@Composable
fun MissingPermissionsBanner(required: Set<AppPermission>) {
    val state = rememberPermissionState()
    val missing = required.filter { state[it] == false }
    if (missing.isEmpty()) return
    val request = rememberPermissionRequester()
    val warn = LocalTokens.current.warning
    SoftCard(color = warn.copy(alpha = 0.12f), padding = PaddingValues(vertical = 8.dp)) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WarningAmber, null, tint = warn)
            Spacer(Modifier.width(10.dp))
            Text("Needs ${if (missing.size == 1) "a permission" else "${missing.size} permissions"} to work",
                style = MaterialTheme.typography.titleSmall)
        }
        missing.forEach { p ->
            ListRow(p.title, p.why, AppIcons.permission(p), warn, chevron = false,
                trailing = { TextButton(onClick = { request(p) }) { Text("Allow") } })
        }
    }
}

// ---------------------------------------------------------------- Inputs

/** Editor for a setting value: slider for ranges, chips for choices. */
@Composable
fun SettingValueEditor(key: SettingKey, value: Int, onChange: (Int) -> Unit) {
    if (key.isChoice) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            key.choices().forEach { (v, label) -> PillChip(value == v, label, { onChange(v) }) }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = value.toFloat(), onValueChange = { onChange((it / key.step).toInt() * key.step) },
                valueRange = key.min.toFloat()..key.max.toFloat(), modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
            )
            Text(key.format(value), modifier = Modifier.widthIn(min = 64.dp).padding(start = 12.dp),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
fun softFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    unfocusedBorderColor = Color.Transparent,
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
