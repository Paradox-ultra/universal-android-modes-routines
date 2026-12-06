package app.paradox.modesroutines.feature.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.paradox.modesroutines.Graph
import app.paradox.modesroutines.core.common.AppPermission
import app.paradox.modesroutines.core.permissions.PermissionCenter
import app.paradox.modesroutines.ui.*

/**
 * Setup wizard. On first launch progress is saved; opened from Settings ([review]) it starts at the
 * feature choice and leaves the saved progress alone.
 */
@Composable
fun SetupScreen(review: Boolean, onFinish: () -> Unit) {
    val ctx = LocalContext.current
    var stage by remember { mutableStateOf(if (review) SetupStage.Features else SetupStage.parse(Graph.prefs.setupStage)) }
    var features by remember { mutableStateOf(Graph.prefs.setupFeatures) }
    val granted = rememberPermissionState()
    val request = rememberPermissionRequester()
    val steps = SetupPlan.steps(features, PermissionCenter::isApplicable)

    fun go(s: SetupStage) { stage = s; if (!review) Graph.prefs.setupStage = s.key }
    fun finish() { if (!review) Graph.prefs.setupStage = SetupStage.Done.key; onFinish() }

    val back = SetupPlan.previous(steps, stage).takeUnless { review && stage == SetupStage.Features }
    BackHandler(enabled = back != null || review) { if (back != null) go(back) else onFinish() }

    SetupContent(
        stage, features, steps, granted, { PermissionCenter.isRestricted(ctx, it) },
        onBack = if (back != null) ({ go(back) }) else if (review) onFinish else null,
        onFeatures = { features = it; Graph.prefs.setupFeatures = it },
        onRequest = request,
        onNext = {
            when (val s = stage) {
                SetupStage.Welcome -> go(SetupStage.Features)
                SetupStage.Features -> go(SetupPlan.next(steps, null, granted))
                is SetupStage.Access -> go(SetupPlan.next(steps, s.permission, granted))
                SetupStage.Summary, SetupStage.Done -> finish()
            }
        },
        onSkipAll = { go(SetupStage.Summary) },
    )
}

/** Stateless wizard UI. */
@Composable
fun SetupContent(
    stage: SetupStage, features: Set<SetupFeature>, steps: List<AppPermission>, granted: Map<AppPermission, Boolean>,
    isRestricted: (AppPermission) -> Boolean, onBack: (() -> Unit)?, onFeatures: (Set<SetupFeature>) -> Unit,
    onRequest: (AppPermission) -> Unit, onNext: () -> Unit, onSkipAll: () -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) IconButton(onBack) { Icon(Icons.Rounded.ArrowBackIosNew, "Back", Modifier.size(20.dp)) }
                if (stage is SetupStage.Access) {
                    val n = steps.indexOf(stage.permission) + 1
                    Text("Step $n of ${steps.size}", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (stage is SetupStage.Access) LinearProgressIndicator(
                progress = { (steps.indexOf(stage.permission) + 1f) / steps.size.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp), drawStopIndicator = {},
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
            // A new scroll position per stage, so each step starts at the top.
            key(stage.key) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp)) {
                    when (stage) {
                        SetupStage.Welcome -> Welcome()
                        SetupStage.Features -> Features(features, SetupPlan.pending(steps, granted).size, onFeatures)
                        is SetupStage.Access -> Access(stage.permission, features, SetupPlan.status(stage.permission, granted, isRestricted(stage.permission)))
                        SetupStage.Summary, SetupStage.Done -> Summary(features, steps, granted, isRestricted)
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val full = Modifier.fillMaxWidth()
                when (stage) {
                    SetupStage.Welcome -> {
                        PrimaryButton("Get started", onNext, full)
                        Spacer(Modifier.height(12.dp))
                        Caption("You stay in control. Permissions can be reviewed or changed anytime.")
                    }
                    SetupStage.Features -> {
                        PrimaryButton("Continue", onNext, full)
                        TextButton(onSkipAll, full.heightIn(min = 48.dp)) { Text("Use basic features only") }
                    }
                    is SetupStage.Access -> if (granted[stage.permission] == true) PrimaryButton("Continue", onNext, full) else {
                        PrimaryButton(SetupPlan.copy(stage.permission).button, { onRequest(stage.permission) }, full)
                        TextButton(onNext, full.heightIn(min = 48.dp)) { Text("Not now") }
                    }
                    SetupStage.Summary, SetupStage.Done -> PrimaryButton("Go to Modes & Routines", onNext, full)
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)

@Composable
private fun Caption(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Body(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Point(icon: ImageVector, text: String) {
    Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Welcome() {
    Spacer(Modifier.height(48.dp))
    Heading("Make your phone work the way you do")
    Spacer(Modifier.height(12.dp))
    Body("Create modes and routines that adjust your phone around your day.")
    Spacer(Modifier.height(28.dp))
    Point(Icons.Rounded.Tune, "Automate settings and everyday actions")
    Point(Icons.Rounded.Schedule, "Choose exactly when routines run")
    Point(Icons.Rounded.PhoneAndroid, "Your routines and settings stay on your phone")
}

@Composable
private fun Features(selected: Set<SetupFeature>, pending: Int, onChange: (Set<SetupFeature>) -> Unit) {
    Heading("What would you like to do?")
    Spacer(Modifier.height(8.dp))
    Body("Android asks your permission for some features. We'll only ask for what you choose, and some steps open Android's own settings.")
    Spacer(Modifier.height(20.dp))
    GroupCard(rows = SetupFeature.entries.map { f -> @Composable {
        Row(
            Modifier.fillMaxWidth().toggleable(f in selected, role = Role.Checkbox) { onChange(if (it) selected + f else selected - f) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(f.title, style = MaterialTheme.typography.bodyLarge)
                Caption(f.body)
            }
            Spacer(Modifier.width(12.dp))
            Checkbox(f in selected, null)
        }
    } }, dividerInset = 16.dp)
    Spacer(Modifier.height(16.dp))
    Caption(when (pending) { 0 -> "Nothing to set up for these."; 1 -> "1 step to set up."; else -> "$pending steps to set up." } +
        " You can skip any of them and change your mind later.")
}

@Composable
fun SetupStatusText(status: SetupStatus) {
    val tokens = LocalTokens.current
    val (icon, color) = when (status) {
        SetupStatus.ENABLED -> Icons.Rounded.CheckCircle to tokens.success
        SetupStatus.RESTRICTED -> Icons.Rounded.Lock to tokens.warning
        else -> Icons.Rounded.RadioButtonUnchecked to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = color)
        Spacer(Modifier.width(8.dp))
        Text(status.label, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@Composable
private fun Access(p: AppPermission, features: Set<SetupFeature>, status: SetupStatus) {
    val c = SetupPlan.copy(p)
    Icon(AppIcons.permission(p), null, Modifier.padding(top = 8.dp).size(40.dp), tint = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.height(16.dp))
    Heading(c.title)
    Spacer(Modifier.height(8.dp))
    SetupStatusText(status)
    Spacer(Modifier.height(20.dp))
    @Composable fun part(title: String, text: String) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(text, Modifier.padding(top = 2.dp, bottom = 16.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    part("What it allows", c.allows)
    part("Why it's needed", c.why)
    part("Used for", features.filter { p in it.needs }.joinToString { it.title })
    part("Optional. If you skip it", c.ifSkipped)
    if (p == AppPermission.NOTIFICATION_LISTENER && status != SetupStatus.ENABLED) part("If Android says \"Restricted setting\"",
        "Open Settings › Apps › Modes & Routines, tap the three dots at the top, choose \"Allow restricted settings\", then try again.")
}

@Composable
private fun Summary(features: Set<SetupFeature>, steps: List<AppPermission>, granted: Map<AppPermission, Boolean>, isRestricted: (AppPermission) -> Boolean) {
    val (ready, waiting) = features.sortedBy { it.ordinal }.partition { SetupPlan.ready(it, granted) }
    Heading("You're ready to go")
    Spacer(Modifier.height(8.dp))
    Body(if (waiting.isEmpty()) "Everything you chose is set up." else "You can turn on anything you skipped later in Settings › Review setup and permissions.")
    @Composable fun group(title: String, list: List<SetupFeature>, note: (SetupFeature) -> String) {
        if (list.isEmpty()) return
        SectionHeader(title)
        GroupCard(rows = list.map { f -> @Composable { ListRow(f.title, note(f)) } }, dividerInset = 16.dp)
    }
    group("Ready", ready) { it.body }
    group("Needs more access", waiting) { f -> "Needs " + f.needs.filter { granted[it] == false }.joinToString { SetupPlan.copy(it).title } }
    if (steps.isNotEmpty()) {
        SectionHeader("Access")
        GroupCard(rows = steps.map { p -> @Composable {
            ListRow(SetupPlan.copy(p).title, SetupPlan.status(p, granted, isRestricted(p)).label, AppIcons.permission(p),
                if (granted[p] == true) LocalTokens.current.success else MaterialTheme.colorScheme.onSurfaceVariant)
        } })
    }
}
