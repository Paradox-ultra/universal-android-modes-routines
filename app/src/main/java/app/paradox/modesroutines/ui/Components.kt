@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.paradox.modesroutines.ui

import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.paradox.modesroutines.core.automation.ExecStatus
import app.paradox.modesroutines.core.common.AppPermission
import app.paradox.modesroutines.core.common.SettingKey
import app.paradox.modesroutines.core.permissions.PermissionCenter

@Composable
fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    fab: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (onBack == null) LargeTopAppBar(
                title = { Text(title) }, actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            ) else TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = fab,
        content = content,
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp))
}

@Composable
fun AppCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    if (onClick != null) Card(onClick = onClick, modifier = modifier.fillMaxWidth(), colors = colors, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(16.dp), content = content)
    } else Card(modifier = modifier.fillMaxWidth(), colors = colors, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
fun EmojiAvatar(emoji: String, color: Long, active: Boolean = true, size: Int = 44) {
    val bg by animateColorAsState(if (active) Color(color) else Color(color).copy(alpha = 0.22f), label = "avatar")
    Box(Modifier.size(size.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Text(emoji, style = if (size >= 40) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
    }
}

fun statusColor(s: ExecStatus) = when (s) {
    ExecStatus.SUCCESS -> StatusColors.success
    ExecStatus.FAILED -> StatusColors.failed
    ExecStatus.PARTIAL -> StatusColors.partial
    else -> StatusColors.neutral
}

@Composable
fun StatusDot(color: Color, label: String) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(color).semantics { contentDescription = label })
}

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
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                Spacer(Modifier.width(8.dp))
                Text("Needs permission to work", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
            }
            missing.forEach { p ->
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.title, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onErrorContainer)
                        Text(p.why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                    TextButton(onClick = { request(p) }) { Text("Grant") }
                }
            }
        }
    }
}

/** Editor for a setting value: slider for ranges, chips for choices. */
@Composable
fun SettingValueEditor(key: SettingKey, value: Int, onChange: (Int) -> Unit) {
    if (key.isChoice) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            key.choices().forEach { (v, label) ->
                FilterChip(selected = value == v, onClick = { onChange(v) }, label = { Text(label) })
            }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = value.toFloat(), onValueChange = { onChange((it / key.step).toInt() * key.step) },
                valueRange = key.min.toFloat()..key.max.toFloat(), modifier = Modifier.weight(1f),
            )
            Text(key.format(value), modifier = Modifier.widthIn(min = 64.dp).padding(start = 8.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun NumberField(label: String, value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text, onValueChange = { s -> text = s.filter { it.isDigit() }.take(7); text.toIntOrNull()?.let(onChange) },
        label = { Text(label) }, singleLine = true, modifier = modifier,
    )
}

@Composable
fun <T> DropdownField(label: String, options: List<T>, selected: T?, display: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        OutlinedTextField(
            value = selected?.let(display) ?: "", onValueChange = {}, readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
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
        title = { Text("Choose app") },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(apps.filter { it.label.contains(query, true) || it.packageName.contains(query, true) }) { a ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(a) }.padding(vertical = 10.dp)) {
                            Text(a.label); Text(a.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
    )
}

@Composable
fun KeyValue(key: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(key, modifier = Modifier.weight(0.42f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Text(value, modifier = Modifier.weight(0.58f), style = MaterialTheme.typography.bodyMedium)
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
