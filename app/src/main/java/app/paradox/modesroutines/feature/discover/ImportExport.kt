package app.paradox.modesroutines.feature.discover

import app.paradox.modesroutines.core.automation.Redactor
import app.paradox.modesroutines.core.automation.flattenActions
import app.paradox.modesroutines.core.automation.requiredPermissions
import app.paradox.modesroutines.core.common.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** Full local backup (routines + modes). Secrets and history are never included. */
@Serializable
data class Backup(
    val formatVersion: Int = 1,
    val exportedAt: Long,
    val modes: List<ModeExport> = emptyList(),
    val routines: List<RoutineExport> = emptyList(),
)

@Serializable
data class ModeExport(
    val name: String, val description: String, val icon: String, val color: Long, val priority: Int, val config: ModeConfig,
)

/** Security review of untrusted imported automation, shown before anything is saved. */
data class ImportReview(
    val routine: Routine,
    val triggers: List<Trigger>,
    val actions: List<Action>,
    val networkRequests: List<String>,
    val permissions: Set<AppPermission>,
    val warnings: List<String>,
    val unresolvedModes: List<String>,
)

object ImportExport {

    fun parseRoutine(json: String): Result<RoutineExport> = runCatching {
        AutomationJson.decodeFromString(RoutineExport.serializer(), json.trim())
    }

    fun parseBackup(json: String): Result<Backup> = runCatching { AutomationJson.decodeFromString(Backup.serializer(), json.trim()) }

    fun exportRoutine(r: Routine, modes: List<ModeDef>): String {
        val referenced = (r.actions + r.elseActions).flattenActions().mapNotNull { modeIdOf(it) } +
            r.triggers.filterIsInstance<ModeChangeTrigger>().map { it.modeId }
        val names = modes.filter { it.id in referenced }.associate { it.id to it.name }
        val safe = r.copy(actions = Redactor.stripSecrets(r.actions), elseActions = Redactor.stripSecrets(r.elseActions))
        return PrettyJson.encodeToString(RoutineExport.serializer(), safe.toExport(names))
    }

    fun exportBackup(routines: List<Routine>, modes: List<ModeDef>): String = PrettyJson.encodeToString(Backup.serializer(), Backup(
        exportedAt = System.currentTimeMillis(),
        modes = modes.map { ModeExport(it.name, it.description, it.icon, it.color, it.priority, it.config) },
        routines = routines.map { r ->
            AutomationJson.decodeFromString(RoutineExport.serializer(), exportRoutine(r, modes))
        },
    ))

    private fun modeIdOf(a: Action): Long? = when (a) {
        is ActivateModeAction -> a.modeId; is DeactivateModeAction -> a.modeId; is ToggleModeAction -> a.modeId; else -> null
    }

    /** Re-links mode references by name to modes on this device; unknown ones become 0 (flagged, must be fixed before saving). */
    fun review(export: RoutineExport, localModes: List<ModeDef>): ImportReview {
        val byName = localModes.associateBy { it.name.lowercase() }
        val unresolved = mutableListOf<String>()
        fun map(id: Long): Long {
            val name = export.modeNames[id] ?: return if (localModes.any { it.id == id }) id else 0L.also { unresolved += "mode #$id" }
            return byName[name.lowercase()]?.id ?: 0L.also { unresolved += name }
        }
        fun mapAction(a: Action): Action = when (a) {
            is ActivateModeAction -> a.copy(modeId = map(a.modeId))
            is DeactivateModeAction -> a.copy(modeId = map(a.modeId))
            is ToggleModeAction -> a.copy(modeId = map(a.modeId))
            is BranchAction -> a.copy(thenActions = a.thenActions.map(::mapAction), elseActions = a.elseActions.map(::mapAction))
            is RepeatAction -> a.copy(actions = a.actions.map(::mapAction))
            is RunRoutineAction -> a.copy(routineId = 0) // routine ids are device-local
            else -> a
        }
        val routine = export.toRoutine().copy(
            actions = export.actions.map(::mapAction), elseActions = export.elseActions.map(::mapAction),
            triggers = export.triggers.map { if (it is ModeChangeTrigger) it.copy(modeId = map(it.modeId)) else it },
        )
        val all = (routine.actions + routine.elseActions).flattenActions()
        val http = all.filterIsInstance<HttpAction>()
        val warnings = buildList {
            if (http.isNotEmpty()) add("Sends ${http.size} network request(s) to external servers.")
            if (http.any { it.url.startsWith("http://") }) add("Uses unencrypted http://.")
            if (http.any { it.allowLocalNetwork }) add("Allowed to reach devices on your local network.")
            if (all.any { it is SetVariableAction && it.secret }) add("Contains secret variables; their values are not included and must be set after import.")
            if (http.any { it.saveResponse }) add("Stores web responses in a variable.")
            if (all.any { it is LaunchAppAction }) add("Opens other apps.")
            if (all.any { it is RunRoutineAction }) add("Run-routine actions were cleared; pick local routines after import.")
            if (routine.triggers.isEmpty()) add("No triggers: runs only when started manually.")
            add("Imported routines start disabled. Permissions are never granted automatically.")
        }
        return ImportReview(routine, routine.triggers, all,
            http.map { "${it.method} ${it.url}" + if (it.allowLocalNetwork) " (local network allowed)" else "" },
            routine.requiredPermissions(), warnings, unresolved.distinct())
    }

    val routineListSerializer = ListSerializer(RoutineExport.serializer())
}
