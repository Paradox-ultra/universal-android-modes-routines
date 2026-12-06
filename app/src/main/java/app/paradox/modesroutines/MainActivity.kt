package app.paradox.modesroutines

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.paradox.modesroutines.feature.discover.DiscoverScreen
import app.paradox.modesroutines.feature.home.HomeScreen
import app.paradox.modesroutines.feature.modes.ModeEditorScreen
import app.paradox.modesroutines.feature.modes.ModesScreen
import app.paradox.modesroutines.feature.routines.RoutineEditorScreen
import app.paradox.modesroutines.feature.routines.RoutinesScreen
import app.paradox.modesroutines.feature.settings.*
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
            AppTheme(theme) { AppRoot() }
        }
    }

    override fun onStart() { super.onStart(); ForegroundTracker.visibleActivities++ }
    override fun onStop() { ForegroundTracker.visibleActivities--; super.onStop() }
}

private data class TabItem(val route: Route, val label: String, val icon: ImageVector, val iconSelected: ImageVector)

private val tabItems = listOf(
    TabItem(Route.Home, "Home", Icons.Rounded.SpaceDashboard, Icons.Rounded.SpaceDashboard),
    TabItem(Route.Modes, "Modes", Icons.Rounded.Tune, Icons.Rounded.Tune),
    TabItem(Route.Routines, "Routines", Icons.Rounded.Route, Icons.Rounded.Route),
    TabItem(Route.Discover, "Discover", Icons.Rounded.Explore, Icons.Rounded.Explore),
    TabItem(Route.Settings, "Settings", Icons.Rounded.Settings, Icons.Rounded.Settings),
)

@Composable
fun AppRoot() {
    val nav = remember { Nav() }
    val reduced = LocalReducedMotion.current
    BackHandler(enabled = nav.canGoBack) { nav.back() }
    val barSpace = 88.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        CompositionLocalProvider(LocalBottomBarSpace provides barSpace) {
            AnimatedContent(
                targetState = nav.current,
                transitionSpec = {
                    if (reduced) EnterTransition.None togetherWith ExitTransition.None
                    else when (nav.direction) {
                        NavDirection.FORWARD -> (slideInHorizontally(tween(320)) { it / 5 } + fadeIn(tween(260))) togetherWith
                            (slideOutHorizontally(tween(320)) { -it / 10 } + fadeOut(tween(180)))
                        NavDirection.BACK -> (slideInHorizontally(tween(320)) { -it / 10 } + fadeIn(tween(260))) togetherWith
                            (slideOutHorizontally(tween(320)) { it / 5 } + fadeOut(tween(180)))
                        NavDirection.TAB -> (fadeIn(tween(220)) + scaleIn(tween(260), initialScale = 0.985f)) togetherWith fadeOut(tween(140))
                    }
                },
                label = "nav",
            ) { r ->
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
        // Soft fade so content dissolves under the floating bar instead of colliding with it.
        val bg = MaterialTheme.colorScheme.background
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(barSpace + 8.dp)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to bg.copy(alpha = 0f), 0.45f to bg.copy(alpha = 0.85f), 1f to bg)),
        )
        FloatingNavBar(nav, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun FloatingNavBar(nav: Nav, modifier: Modifier) {
    val haptics = LocalHapticFeedback.current
    val tokens = LocalTokens.current
    val shape = CircleShape
    Box(
        modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .then(if (tokens.cardShadow) Modifier.shadow(24.dp, shape, ambientColor = Color(0x33000000), spotColor = Color(0x40000000))
                else Modifier.shadow(16.dp, shape, ambientColor = Color.Black, spotColor = Color.Black))
                .clip(shape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                .background(if (tokens.isDark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest)
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabItems.forEach { item ->
                val selected = nav.tab == item.route
                NavPill(item, selected) {
                    if (!selected) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    nav.selectTab(item.route)
                }
            }
        }
    }
}

@Composable
private fun NavPill(item: TabItem, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, Motion.soft(), label = "pillBg")
    val fg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant, Motion.soft(), label = "pillFg")
    Row(
        Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = ripple(), role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected; contentDescription = item.label }
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp)
            .animateContentSize(Motion.soft()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (selected) item.iconSelected else item.icon, null, tint = fg, modifier = Modifier.size(22.dp))
        AnimatedVisibility(selected, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
            Text(item.label, color = fg, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp), maxLines = 1)
        }
    }
}
