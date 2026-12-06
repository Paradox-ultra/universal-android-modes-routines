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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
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
            onFailure = { error = "Not a valid routine file: ${it.message?.take(160)}" },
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

    ScreenScaffold("Discover") { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 40.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                OutlinedTextField(query, { query = it }, label = { Text("Search automations") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(selected = showFavorites, onClick = { showFavorites = !showFavorites }, label = { Text("★ Saved") }) }
                    item { FilterChip(selected = category == null, onClick = { category = null }, label = { Text("All") }) }
                    items(Templates.categories) { c -> FilterChip(selected = category == c, onClick = { category = if (category == c) null else c }, label = { Text(c) }) }
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { openFile.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Import file") }
                    OutlinedButton(onClick = { paste = true }) { Text("Paste JSON") }
                }
            }
            if (visible.isEmpty()) item { Hint("Nothing matches. Community sharing and ratings need a marketplace backend, planned for a later release.") }
            items(visible, key = { it.id }) { t ->
                AppCard(onClick = { startReview(AutomationJson.encodeToString(RoutineExport.serializer(), t.export)) }) {
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text(t.category.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(t.export.name, style = MaterialTheme.typography.titleMedium)
                            Text(t.export.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = {
                            favorites = if (t.id in favorites) favorites - t.id else favorites + t.id
                            Graph.prefs.favoriteTemplates = favorites
                        }) {
                            Icon(if (t.id in favorites) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                if (t.id in favorites) "Remove from saved" else "Save")
                        }
                    }
                    Text((if (t.export.triggers.isEmpty()) "Manual" else t.export.triggers.joinToString { it.describe() }) +
                        " → " + t.export.actions.size + " actions", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }

    if (paste) {
        var text by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { paste = false }, title = { Text("Paste routine JSON") },
            text = { OutlinedTextField(text, { text = it }, minLines = 6, maxLines = 12, modifier = Modifier.fillMaxWidth()) },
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
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Review \"${r.routine.name}\"") },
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
