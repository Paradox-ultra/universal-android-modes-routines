package app.paradox.modesroutines

import android.app.Application
import android.content.Context
import app.paradox.modesroutines.background.AlarmRunScheduler
import app.paradox.modesroutines.background.ModeService
import app.paradox.modesroutines.background.PermissionMonitor
import app.paradox.modesroutines.background.TriggerRegistry
import app.paradox.modesroutines.core.automation.NameLookup
import app.paradox.modesroutines.core.automation.RoutineEngine
import app.paradox.modesroutines.core.automation.ModeStateManager
import app.paradox.modesroutines.core.automation.TriggerEvent
import app.paradox.modesroutines.core.automation.VariableStore
import app.paradox.modesroutines.core.automation.HistoryStore
import app.paradox.modesroutines.core.automation.ExecutionReport
import app.paradox.modesroutines.core.automation.Redactor
import app.paradox.modesroutines.core.common.Routine
import app.paradox.modesroutines.core.database.AppDatabase
import app.paradox.modesroutines.core.database.Repository
import app.paradox.modesroutines.core.device.*
import app.paradox.modesroutines.feature.setup.SetupFeature
import app.paradox.modesroutines.feature.setup.SetupPlan
import app.paradox.modesroutines.feature.setup.SetupStage
import app.paradox.modesroutines.integrations.standard.AndroidActionPerformer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import java.util.concurrent.ConcurrentHashMap

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
        // Before the database is opened: an existing one means this is an update, so no first-launch wizard.
        if (Graph.prefs.setupStage == null) {
            Graph.prefs.setupStage = (if (getDatabasePath(AppDatabase.NAME).exists()) SetupStage.Done else SetupStage.Welcome).key
        }
        Notifier.createChannels(this)
        Graph.scope.launch {
            Graph.modeService.recoverAndReconcile("App start")
            Graph.names.refresh()
            TriggerRegistry.sync(this@App)
            PermissionMonitor.check(this@App)
        }
        Graph.scope.launch { Graph.sweepSecrets() }
        Graph.scope.launch { Graph.engine.recoverRuns("app restart") }
    }
}

/** Plain manual dependency container (see docs/ARCHITECTURE.md for why Hilt is not used yet). */
object Graph {
    lateinit var app: Context
        private set

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, t ->
        android.util.Log.e("ModesRoutines", "Uncaught engine error", t)
    })

    fun init(context: Context) { app = context.applicationContext }

    val db by lazy { AppDatabase.create(app) }
    val repo by lazy { Repository(db).also { it.sealSecrets = ::sealSecrets } }
    val runtime by lazy { RuntimeState(app) }
    val prefs by lazy { AppPrefs(app) }
    val secrets by lazy { SecretStore(app) }
    val settingsDevice by lazy { AndroidSettingsDevice(app) }
    val modeManager by lazy { ModeStateManager(repo, settingsDevice) }
    val modeService by lazy { ModeService(app, repo, modeManager) }
    val names by lazy { CachedNames(repo) }
    val performer by lazy { AndroidActionPerformer(app, settingsDevice, secrets) }

    /** Encrypts secret values typed into actions; the routine keeps only a reference. */
    fun sealSecrets(r: Routine): Routine {
        val seal = { v: String ->
            val name = SecretStore.ACTION_PREFIX + java.util.UUID.randomUUID()
            secrets.put(name, v)
            "{{secret:$name}}"
        }
        return r.copy(actions = Redactor.sealSecrets(r.actions, seal), elseActions = Redactor.sealSecrets(r.elseActions, seal))
    }

    /** Seals routines saved by older builds and drops encrypted values nothing refers to any more. */
    suspend fun sweepSecrets() {
        repo.allRoutines().forEach { r -> val sealed = sealSecrets(r); if (sealed != r) repo.saveRoutine(sealed) }
        val used = repo.allRoutines().toString() + repo.runStore.all().toString()
        secrets.actionSecretNames().filter { it !in used }.forEach { secrets.delete(it) }
    }

    /** Plain variables in Room; secret variables Keystore-encrypted in [SecretStore]. */
    val variables: VariableStore by lazy {
        object : VariableStore {
            override suspend fun get(name: String) = secrets.get(SecretStore.VAR_PREFIX + name) ?: repo.get(name)
            override suspend fun set(name: String, value: String) {
                // A variable that is already secret stays secret.
                if (secrets.get(SecretStore.VAR_PREFIX + name) != null) secrets.put(SecretStore.VAR_PREFIX + name, value) else repo.set(name, value)
            }
            override suspend fun setSecret(name: String, value: String) {
                val plain = if (Redactor.isSealed(value)) secrets.resolve(value).first else value
                require(!plain.isNullOrBlank()) { "Secret value is missing" }
                secrets.put(SecretStore.VAR_PREFIX + name, plain); repo.deleteVariable(name)
            }
        }
    }

    /** Every history entry is redacted before it is stored. */
    val redactingHistory: HistoryStore by lazy {
        object : HistoryStore {
            override suspend fun record(report: ExecutionReport) = repo.record(Redactor.redact(report, secrets.allValues()))
        }
    }

    val engine by lazy {
        RoutineEngine(
            store = repo, history = redactingHistory, vars = variables, performer = performer, modes = modeService,
            contextProvider = AndroidContextProvider(app, runtime, repo) { repo.variables.first().associate { it.name to it.value } },
            names = { names },
            runs = repo.runStore,
            scheduler = AlarmRunScheduler(app),
            onError = { msg, t -> android.util.Log.e("ModesRoutines", msg, t) },
        )
    }

    /** Fire-and-forget dispatch from receivers/services; failures are recorded in history by the engine. */
    fun dispatch(event: TriggerEvent): Job = scope.launch {
        val reports = engine.dispatch(event)
        reports.filter { it.status.name == "FAILED" || it.status.name == "PARTIAL" || it.status.name == "INTERRUPTED" }.forEach {
            if (prefs.failureAlerts) Notifier.alert(app, "fail-${it.routineId}", "Routine \"${it.routineName}\" ${it.status.name.lowercase()}",
                it.error ?: "Open the app for details")
        }
    }
}

/** Id → name cache used for descriptions. */
class CachedNames(private val repo: Repository) : NameLookup {
    private val modes = ConcurrentHashMap<Long, String>()
    private val routines = ConcurrentHashMap<Long, String>()
    suspend fun refresh() {
        modes.clear(); repo.allModes().forEach { modes[it.id] = it.name }
        routines.clear(); repo.allRoutines().forEach { routines[it.id] = it.name }
    }
    override fun modeName(id: Long) = modes[id]?.let { "\"$it\"" } ?: "mode #$id"
    override fun routineName(id: Long) = routines[id]?.let { "\"$it\"" } ?: "routine #$id"
}

enum class ThemePref { SYSTEM, LIGHT, DARK }

class AppPrefs(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val theme = MutableStateFlow(runCatching { ThemePref.valueOf(p.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemePref.SYSTEM))
    fun setTheme(t: ThemePref) { p.edit().putString("theme", t.name).apply(); theme.value = t }

    var failureAlerts: Boolean
        get() = p.getBoolean("failure_alerts", true)
        set(v) = p.edit().putBoolean("failure_alerts", v).apply()

    var developerMode: Boolean
        get() = p.getBoolean("dev_mode", false)
        set(v) = p.edit().putBoolean("dev_mode", v).apply()

    var tileModeId: Long
        get() = p.getLong("tile_mode", -1)
        set(v) = p.edit().putLong("tile_mode", v).apply()

    val dashboard = MutableStateFlow(loadDashboard())
    private fun loadDashboard(): List<Pair<String, Boolean>> {
        val saved = p.getString("dashboard", null)?.split(",")?.mapNotNull {
            val parts = it.split(":"); if (parts.size == 2 && parts[0] in DASHBOARD_SECTIONS) parts[0] to (parts[1] == "1") else null
        } ?: emptyList()
        return saved + DASHBOARD_SECTIONS.filter { s -> saved.none { it.first == s } }.map { it to true }
    }
    fun setDashboard(l: List<Pair<String, Boolean>>) {
        p.edit().putString("dashboard", l.joinToString(",") { "${it.first}:${if (it.second) 1 else 0}" }).apply(); dashboard.value = l
    }

    /** Wizard position, see SetupStage. Null only before the first launch has been classified. */
    var setupStage: String?
        get() = p.getString("setup_stage", null)
        set(v) { p.edit().putString("setup_stage", v).apply() }

    var setupFeatures: Set<SetupFeature>
        get() = p.getStringSet("setup_features", null)?.mapNotNull { n -> SetupFeature.entries.firstOrNull { it.name == n } }?.toSet() ?: SetupPlan.defaultFeatures
        set(v) = p.edit().putStringSet("setup_features", v.map { it.name }.toSet()).apply()

    /** Runtime permissions whose dialog was already shown once. */
    var askedPermissions: Set<String>
        get() = p.getStringSet("asked_permissions", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("asked_permissions", v).apply()

    var favoriteTemplates: Set<String>
        get() = p.getStringSet("fav_templates", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("fav_templates", v).apply()

    companion object {
        val DASHBOARD_SECTIONS = listOf("Active modes", "Quick modes", "Overview", "Health", "Recent activity", "Recommended")
    }
}
