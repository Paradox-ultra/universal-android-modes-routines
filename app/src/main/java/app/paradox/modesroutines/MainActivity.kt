package app.paradox.modesroutines

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.paradox.modesroutines.feature.discover.DiscoverScreen
import app.paradox.modesroutines.feature.home.HomeScreen
import app.paradox.modesroutines.feature.modes.ModeEditorScreen
import app.paradox.modesroutines.feature.modes.ModesScreen
import app.paradox.modesroutines.feature.routines.RoutineEditorScreen
import app.paradox.modesroutines.feature.routines.RoutinesScreen
import app.paradox.modesroutines.feature.settings.*
import app.paradox.modesroutines.feature.setup.SetupScreen
import app.paradox.modesroutines.feature.setup.SetupStage
import app.paradox.modesroutines.integrations.standard.ForegroundTracker
import app.paradox.modesroutines.ui.*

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
    data object Setup : Route
}

enum class NavDirection { FORWARD, BACK, TAB }

/** Minimal in-memory navigator: one back stack per bottom tab. */
class Nav {
    val tabs = listOf(Route.Home, Route.Modes, Route.Routines, Route.Discover, Route.Settings)
    var tab by mutableStateOf<Route>(Route.Home)
    private val stacks = mutableStateMapOf<Route, List<Route>>()
    var direction by mutableStateOf(NavDirection.TAB)
        private set

    val current: Route get() = stacks[tab]?.lastOrNull() ?: tab
    val canGoBack: Boolean get() = !stacks[tab].isNullOrEmpty() || tab != Route.Home

    fun go(r: Route) { direction = NavDirection.FORWARD; stacks[tab] = (stacks[tab] ?: emptyList()) + r }
    fun back() {
        val s = stacks[tab]
        if (!s.isNullOrEmpty()) { direction = NavDirection.BACK; stacks[tab] = s.dropLast(1) }
        else if (tab != Route.Home) { direction = NavDirection.TAB; tab = Route.Home }
    }
    fun selectTab(r: Route) {
        if (tab == r) { if (!stacks[r].isNullOrEmpty()) { direction = NavDirection.BACK; stacks[r] = emptyList() } }
        else { direction = NavDirection.TAB; tab = r }
    }
    /** Opens a route on another tab (e.g. Home → routine editor). */
    fun open(tab: Route, r: Route? = null) { direction = NavDirection.FORWARD; this.tab = tab; stacks[tab] = listOfNotNull(r) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val theme by Graph.prefs.theme.collectAsStateWithLifecycle()
            val dark = when (theme) { ThemePref.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme(); ThemePref.DARK -> true; ThemePref.LIGHT -> false }
            // Keep status/navigation bar icon contrast in sync with the app theme (not just the system theme).
            DisposableEffect(dark) {
                val transparent = android.graphics.Color.TRANSPARENT
                val style = if (dark) androidx.activity.SystemBarStyle.dark(transparent)
                else androidx.activity.SystemBarStyle.light(transparent, transparent)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose { }
            }
            AppTheme(theme) {
                var setupDone by remember { mutableStateOf(Graph.prefs.setupStage == SetupStage.Done.key) }
                if (setupDone) AppRoot() else SetupScreen(review = false) { setupDone = true }
            }
        }
    }

    override fun onStart() { super.onStart(); ForegroundTracker.visibleActivities++ }
    override fun onStop() { ForegroundTracker.visibleActivities--; super.onStop() }
}

private data class TabItem(val route: Route, val label: String, val icon: ImageVector)

private val tabItems = listOf(
    TabItem(Route.Home, "Home", Icons.Rounded.Home),
    TabItem(Route.Modes, "Modes", Icons.Rounded.Tune),
    TabItem(Route.Routines, "Routines", Icons.Rounded.Route),
    TabItem(Route.Discover, "Discover", Icons.Rounded.Explore),
    TabItem(Route.Settings, "Settings", Icons.Rounded.Settings),
)

@Composable
fun AppRoot() {
    val nav = remember { Nav() }
    val reduced = LocalReducedMotion.current
    val screens = rememberSaveableStateHolder()
    BackHandler(enabled = nav.canGoBack) { nav.back() }
    val current = nav.current
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        // Editors and detail screens use the full height; the bar returns on the five main screens.
        bottomBar = { if (current in nav.tabs) BottomBar(nav) else Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).imePadding()) {
            AnimatedContent(
                targetState = current,
                transitionSpec = {
                    if (reduced) EnterTransition.None togetherWith ExitTransition.None
                    else when (nav.direction) {
                        NavDirection.FORWARD -> (slideInHorizontally(tween(260)) { it / 8 } + fadeIn(tween(200))) togetherWith fadeOut(tween(120))
                        NavDirection.BACK -> (slideInHorizontally(tween(260)) { -it / 8 } + fadeIn(tween(200))) togetherWith fadeOut(tween(120))
                        NavDirection.TAB -> fadeIn(tween(160)) togetherWith fadeOut(tween(90))
                    }
                },
                label = "nav",
            ) { r ->
                // Remembers scroll position per screen.
                screens.SaveableStateProvider(r.toString()) { when (r) {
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
                    Route.Setup -> SetupScreen(review = true) { nav.back() }
                } }
            }
        }
    }
}

@Composable
private fun BottomBar(nav: Nav) {
    // Five labels share the width, so they grow with the font setting only as far as they still fit.
    val density = LocalDensity.current
    val labelSize = with(density) { (12 * minOf(density.fontScale, 1.2f)).dp.toSp() }
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        NavigationBar(containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
            tabItems.forEach { item ->
                NavigationBarItem(
                    selected = nav.tab == item.route, onClick = { nav.selectTab(item.route) },
                    icon = { Icon(item.icon, null) }, label = { Text(item.label, maxLines = 1, softWrap = false, fontSize = labelSize, letterSpacing = 0.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                )
            }
        }
    }
}
