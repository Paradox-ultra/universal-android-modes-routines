package app.paradox.modesroutines

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.paradox.modesroutines.feature.discover.DiscoverScreen
import app.paradox.modesroutines.feature.home.HomeScreen
import app.paradox.modesroutines.feature.modes.ModeEditorScreen
import app.paradox.modesroutines.feature.modes.ModesScreen
import app.paradox.modesroutines.feature.routines.RoutineEditorScreen
import app.paradox.modesroutines.feature.routines.RoutinesScreen
import app.paradox.modesroutines.feature.settings.*
import app.paradox.modesroutines.integrations.standard.ForegroundTracker
import app.paradox.modesroutines.ui.AppTheme

sealed interface Route {
    data object Home : Route
    data object Modes : Route
    data object Routines : Route
    data object Discover : Route
    data object Settings : Route
    data class ModeEdit(val id: Long?, val presetIndex: Int? = null) : Route
    data class RoutineEdit(val id: Long?, val importJson: String? = null) : Route
    data object History : Route
    data class Execution(val id: Long) : Route
    data object Permissions : Route
    data object Capabilities : Route
    data object Engine : Route
    data object Advanced : Route
    data object Secrets : Route
    data object Variables : Route
    data object Dashboard : Route
    data object Privacy : Route
}

/** Minimal in-memory navigator: one back stack per bottom tab. */
class Nav {
    val tabs = listOf(Route.Home, Route.Modes, Route.Routines, Route.Discover, Route.Settings)
    var tab by mutableStateOf<Route>(Route.Home)
    private val stacks = mutableStateMapOf<Route, List<Route>>()

    val current: Route get() = stacks[tab]?.lastOrNull() ?: tab
    val canGoBack: Boolean get() = !stacks[tab].isNullOrEmpty() || tab != Route.Home

    fun go(r: Route) { stacks[tab] = (stacks[tab] ?: emptyList()) + r }
    fun back() {
        val s = stacks[tab]
        if (!s.isNullOrEmpty()) stacks[tab] = s.dropLast(1) else if (tab != Route.Home) tab = Route.Home
    }
    fun selectTab(r: Route) { if (tab == r) stacks[r] = emptyList() else tab = r }
    /** Opens a route on another tab (e.g. Home → routine editor). */
    fun open(tab: Route, r: Route? = null) { this.tab = tab; stacks[tab] = listOfNotNull(r) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val theme by Graph.prefs.theme.collectAsStateWithLifecycle()
            AppTheme(theme) { AppRoot() }
        }
    }

    override fun onStart() { super.onStart(); ForegroundTracker.visibleActivities++ }
    override fun onStop() { ForegroundTracker.visibleActivities--; super.onStop() }
}

private data class TabItem(val route: Route, val label: String, val icon: ImageVector)

@Composable
fun AppRoot() {
    val nav = remember { Nav() }
    BackHandler(enabled = nav.canGoBack) { nav.back() }
    val items = listOf(
        TabItem(Route.Home, "Home", Icons.Filled.Home),
        TabItem(Route.Modes, "Modes", Icons.Filled.Star),
        TabItem(Route.Routines, "Routines", Icons.Filled.PlayArrow),
        TabItem(Route.Discover, "Discover", Icons.Filled.Search),
        TabItem(Route.Settings, "Settings", Icons.Filled.Settings),
    )
    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                items.forEach { item ->
                    NavigationBarItem(
                        selected = nav.tab == item.route, onClick = { nav.selectTab(item.route) },
                        icon = { Icon(item.icon, contentDescription = null) }, label = { Text(item.label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding())) {
            AnimatedContent(nav.current, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) }, label = "nav") { r ->
                when (r) {
                    Route.Home -> HomeScreen(nav)
                    Route.Modes -> ModesScreen(nav)
                    Route.Routines -> RoutinesScreen(nav)
                    Route.Discover -> DiscoverScreen(nav)
                    Route.Settings -> SettingsScreen(nav)
                    is Route.ModeEdit -> ModeEditorScreen(nav, r.id, r.presetIndex)
                    is Route.RoutineEdit -> RoutineEditorScreen(nav, r.id, r.importJson)
                    Route.History -> HistoryScreen(nav)
                    is Route.Execution -> ExecutionDetailScreen(nav, r.id)
                    Route.Permissions -> PermissionCenterScreen(nav)
                    Route.Capabilities -> CapabilitiesScreen(nav)
                    Route.Engine -> EngineHealthScreen(nav)
                    Route.Advanced -> AdvancedScreen(nav)
                    Route.Secrets -> SecretsScreen(nav)
                    Route.Variables -> VariablesScreen(nav)
                    Route.Dashboard -> DashboardLayoutScreen(nav)
                    Route.Privacy -> PrivacyScreen(nav)
                }
            }
        }
    }
}
