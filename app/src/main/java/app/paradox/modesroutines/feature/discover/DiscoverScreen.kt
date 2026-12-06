@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.paradox.modesroutines.feature.discover

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.paradox.modesroutines.Graph
import app.paradox.modesroutines.Nav
import app.paradox.modesroutines.Route
import app.paradox.modesroutines.core.automation.describe
import app.paradox.modesroutines.core.common.AutomationJson
import app.paradox.modesroutines.core.common.RoutineExport
import app.paradox.modesroutines.feature.routines.Hint
import app.paradox.modesroutines.ui.*
import kotlinx.coroutines.launch

@Composable
fun DiscoverScreen(nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var favorites by remember { mutableStateOf(Graph.prefs.favoriteTemplates) }
    var showFavorites by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<Pair<String, ImportReview>?>(null) }
    var paste by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun startReview(json: String) = scope.launch {
        ImportExport.parseRoutine(json).fold(
            onSuccess = { review = json to ImportExport.review(it, Graph.repo.allModes()) },
            onFailure = { error = it.message?.take(200) ?: "Not a valid routine file" },
        )
    }

    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val text = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
        if (text == null || text.length > 512_000) error = "Could not read the file (max 500 KB)" else startReview(text)
    }

    val visible = Templates.all.filter { t ->
        (category == null || t.category == category) && (!showFavorites || t.id in favorites) &&
            (query.isBlank() || t.export.name.contains(query, true) || t.export.description.contains(query, true))
    }

    ScreenScaffold("Discover", subtitle = "Templates you can review and customise") { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = listPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SoftTextField(query, { query = it }, "Search automations", leading = Icons.Rounded.Search)
                Spacer(Modifier.height(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { PillChip(showFavorites, "Saved", { showFavorites = !showFavorites }, Icons.Rounded.Favorite) }
                    item { PillChip(category == null, "All", { category = null }) }
                    items(Templates.categories) { c -> PillChip(category == c, c, { category = if (category == c) null else c }) }
                }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TonalButton("Import file", { openFile.launch(arrayOf("application/json", "text/plain", "*/*")) }, Modifier.weight(1f), icon = Icons.Rounded.FileOpen)
                    TonalButton("Paste JSON", { paste = true }, Modifier.weight(1f), icon = Icons.Rounded.ContentPaste)
                }
            }
            if (visible.isEmpty()) item { EmptyState(Icons.Rounded.SearchOff, "Nothing matches", "Try another search or category. Community sharing needs a marketplace backend, planned for later.") }
            items(visible, key = { it.id }) { t ->
                SoftCard(onClick = { startReview(AutomationJson.encodeToString(RoutineExport.serializer(), t.export)) }) {
                    Row(verticalAlignment = Alignment.Top) {
                        IconBadge(categoryIcon(t.category), MaterialTheme.colorScheme.primary, 46.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.category, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(t.export.name, style = MaterialTheme.typography.titleMedium)
                            Text(t.export.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = {
                            favorites = if (t.id in favorites) favorites - t.id else favorites + t.id
                            Graph.prefs.favoriteTemplates = favorites
                        }) {
                            Icon(if (t.id in favorites) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                if (t.id in favorites) "Remove from saved" else "Save")
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        (t.export.triggers.ifEmpty { null })?.forEach { tr -> StatusPill(tr.describe(), MaterialTheme.colorScheme.primary) }
                            ?: StatusPill("Run manually", LocalTokens.current.neutral)
                        StatusPill("${t.export.actions.size} action${if (t.export.actions.size == 1) "" else "s"}", LocalTokens.current.neutral)
                    }
                }
            }
        }
    }

    if (paste) {
        var text by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { paste = false }, title = { Text("Paste routine JSON") }, shape = MaterialTheme.shapes.extraLarge,
            text = { SoftTextField(text, { text = it }, "Routine JSON", singleLine = false, minLines = 6) },
            confirmButton = { TextButton(onClick = { paste = false; startReview(text) }) { Text("Review") } },
            dismissButton = { TextButton(onClick = { paste = false }) { Text("Cancel") } })
    }
    error?.let { AlertDialog(onDismissRequest = { error = null }, confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } },
        title = { Text("Import failed") }, text = { Text(it) }) }
    review?.let { (json, r) ->
        ImportReviewDialog(r, onDismiss = { review = null }, onConfirm = {
            review = null
            nav.open(Route.Routines, Route.RoutineEdit(null, json))
        })
    }
}

/** Shows everything an imported (untrusted) routine would do before anything is saved. */
@Composable
fun ImportReviewDialog(r: ImportReview, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Review \"${r.routine.name}\"") }, shape = MaterialTheme.shapes.extraLarge,
        icon = { Icon(Icons.Rounded.Shield, null) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Section("Triggers", if (r.triggers.isEmpty()) listOf("Manual only") else r.triggers.map { it.describe() })
                if (r.routine.condition.children.isNotEmpty()) Section("Conditions", listOf(r.routine.condition.describe()))
                Section("Every action", r.actions.map { it.describe() })
                if (r.networkRequests.isNotEmpty()) Section("External network requests", r.networkRequests)
                Section("Permissions it needs", if (r.permissions.isEmpty()) listOf("None") else r.permissions.map { it.title })
                Section("Privileged operations", listOf("None — this build never runs Shizuku/root commands"))
                if (r.unresolvedModes.isNotEmpty()) Section("Missing modes (fix after import)", r.unresolvedModes)
                Section("Warnings", r.warnings)
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Open in builder") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun Section(title: String, lines: List<String>) {
    Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
    lines.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
}

private fun categoryIcon(c: String): ImageVector = when (c) {
    "Productivity" -> Icons.Rounded.TaskAlt
    "Battery optimization" -> Icons.Rounded.BatterySaver
    "Gaming" -> Icons.Rounded.SportsEsports
    "Education" -> Icons.Rounded.School
    "Driving" -> Icons.Rounded.DirectionsCar
    "Sleep" -> Icons.Rounded.Bedtime
    "Privacy" -> Icons.Rounded.Shield
    "Connectivity" -> Icons.Rounded.Wifi
    "Smart home" -> Icons.Rounded.Home
    "Entertainment" -> Icons.Rounded.Headphones
    else -> Icons.Rounded.Explore
}