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
import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.dp
import app.paradox.modesroutines.Graph
import app.paradox.modesroutines.Nav
import app.paradox.modesroutines.Route
import app.paradox.modesroutines.core.automation.describe
import app.paradox.modesroutines.core.automation.summary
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

    val info = remember { Templates.all.associate { it.id to ImportExport.review(it.export, emptyList()) } }
    ScreenScaffold("Discover", actions = {
        OverflowMenu("Import", listOf(
            "Import from a file" to { openFile.launch(arrayOf("application/json", "text/plain", "*/*")) },
            "Paste a routine" to { paste = true },
        ))
    }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = listPadding()) {
            item {
                SoftTextField(query, { query = it }, "Search", leading = Icons.Rounded.Search)
                LazyRow(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { PillChip(category == null && !showFavorites, "All", { category = null; showFavorites = false }) }
                    item { PillChip(showFavorites, "Saved", { showFavorites = !showFavorites }) }
                    items(Templates.categories) { c -> PillChip(category == c, c, { category = if (category == c) null else c }) }
                }
            }
            if (visible.isEmpty()) item { EmptyState(Icons.Rounded.SearchOff, "Nothing found", "Try another search or category.") }
            else item {
                GroupCard(rows = visible.map { t -> @Composable {
                    val r = info.getValue(t.id)
                    Row(Modifier.fillMaxWidth().clickable { startReview(AutomationJson.encodeToString(RoutineExport.serializer(), t.export)) }
                        .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)) {
                        IconBadge(categoryIcon(t.category), MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.export.name, style = MaterialTheme.typography.bodyLarge)
                            Hint(t.export.description)
                            Text(r.routine.summary(Graph.names), Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            if (r.permissions.isNotEmpty()) Hint("Needs " + r.permissions.joinToString { it.title })
                            if (r.networkRequests.isNotEmpty()) StatusPill("Uses the internet", LocalTokens.current.warning)
                        }
                        IconButton(onClick = {
                            favorites = if (t.id in favorites) favorites - t.id else favorites + t.id
                            Graph.prefs.favoriteTemplates = favorites
                        }) {
                            Icon(if (t.id in favorites) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                (if (t.id in favorites) "Remove from saved: " else "Save: ") + t.export.name, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } })
            }
        }
    }

    if (paste) {
        var text by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { paste = false }, title = { Text("Paste a routine") }, shape = MaterialTheme.shapes.extraLarge,
            text = { SoftTextField(text, { text = it }, "Routine text", singleLine = false, minLines = 6) },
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
    AlertDialog(onDismissRequest = onDismiss, title = { Text(r.routine.name) }, shape = MaterialTheme.shapes.extraLarge,
                text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Hint("It's added turned off, so nothing runs until you turn it on.")
                Section("When", if (r.triggers.isEmpty()) listOf("You run it yourself") else r.triggers.map { it.describe() })
                if (r.routine.condition.children.isNotEmpty()) Section("If", listOf(r.routine.condition.describe()))
                Section("What it can do", r.actions.map { it.describe(Graph.names) })
                if (r.networkRequests.isNotEmpty()) Section("Sends data to", r.networkRequests)
                Section("Access it needs", if (r.permissions.isEmpty()) listOf("None") else r.permissions.map { it.title })
                if (r.unresolvedModes.isNotEmpty()) Section("Modes you don't have (choose others after adding)", r.unresolvedModes)
                r.warnings.filterNot { it.startsWith("Imported routines start") }.let { if (it.isNotEmpty()) Section("Before you add it", it) }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Customise") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun Section(title: String, lines: List<String>) {
    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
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