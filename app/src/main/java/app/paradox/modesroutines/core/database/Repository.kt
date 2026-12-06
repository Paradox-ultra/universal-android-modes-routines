package app.paradox.modesroutines.core.database

import app.paradox.modesroutines.core.automation.*
import app.paradox.modesroutines.core.common.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer

private val triggerList = ListSerializer(Trigger.serializer())
private val actionList = ListSerializer(Action.serializer())

fun ModeEntity.toDomain() = ModeDef(
    id, name, description, icon, color, priority, enabled,
    runCatching { AutomationJson.decodeFromString(ModeConfig.serializer(), configJson) }.getOrDefault(ModeConfig()),
    active, activatedAt,
)

fun RoutineEntity.toDomain() = Routine(
    id = id, name = name, description = description, enabled = enabled,
    triggers = runCatching { AutomationJson.decodeFromString(triggerList, triggersJson) }.getOrDefault(emptyList()),
    condition = runCatching { AutomationJson.decodeFromString(ConditionGroup.serializer(), conditionJson) }.getOrDefault(ConditionGroup()),
    actions = runCatching { AutomationJson.decodeFromString(actionList, actionsJson) }.getOrDefault(emptyList()),
    elseActions = runCatching { AutomationJson.decodeFromString(actionList, elseActionsJson) }.getOrDefault(emptyList()),
    cooldownSeconds = cooldownSeconds, priority = priority, stopOnFailure = stopOnFailure, lastRunAt = lastRunAt,
)

data class ExecutionRow(val id: Long, val report: ExecutionReport)

fun ExecutionEntity.toRow(): ExecutionRow = ExecutionRow(
    id,
    runCatching { AutomationJson.decodeFromString(ExecutionReport.serializer(), detailsJson) }.getOrElse {
        ExecutionReport(routineId, routineName, trigger, startTime, endTime, ExecStatus.valueOf(status), error = error)
    },
)

/** Single source of truth over Room; implements the engine's store interfaces. */
class Repository(private val db: AppDatabase, private val clock: () -> Long = System::currentTimeMillis) :
    ModeStateStore, RoutineStore, HistoryStore, VariableStore {

    val modes: Flow<List<ModeDef>> = db.modes().observeAll().map { l -> l.map { it.toDomain() } }
    val routines: Flow<List<Routine>> = db.routines().observeAll().map { l -> l.map { it.toDomain() } }
    fun recentExecutions(limit: Int = 200): Flow<List<ExecutionRow>> = db.executions().observeRecent(limit).map { l -> l.map { it.toRow() } }
    fun execution(id: Long): Flow<ExecutionRow?> = db.executions().observe(id).map { it?.toRow() }
    val variables: Flow<List<VariableEntity>> = db.variables().observeAll()

    // ---- Modes
    suspend fun saveMode(m: ModeDef): Long {
        val now = clock()
        val json = AutomationJson.encodeToString(ModeConfig.serializer(), m.config)
        return if (m.id == 0L) {
            db.modes().insert(ModeEntity(name = m.name, description = m.description, icon = m.icon, color = m.color,
                priority = m.priority, enabled = m.enabled, configJson = json, createdAt = now, updatedAt = now))
        } else {
            val old = db.modes().get(m.id) ?: return saveMode(m.copy(id = 0))
            db.modes().update(old.copy(name = m.name, description = m.description, icon = m.icon, color = m.color,
                priority = m.priority, enabled = m.enabled, configJson = json, updatedAt = now))
            m.id
        }
    }

    suspend fun deleteMode(id: Long) { db.modeRecords().deleteFor(id); db.modes().delete(id) }
    suspend fun modeCount() = db.modes().count()

    override suspend fun getMode(id: Long) = db.modes().get(id)?.toDomain()
    override suspend fun activeModes() = db.modes().getActive().map { it.toDomain() }
    override suspend fun allModes() = db.modes().getAll().map { it.toDomain() }
    override suspend fun setActive(id: Long, active: Boolean, at: Long?) = db.modes().setActive(id, active, at)
    override suspend fun records() = db.modeRecords().getAll().mapNotNull { e ->
        runCatching { SettingKey.valueOf(e.settingKey) }.getOrNull()?.let { SettingRecord(e.modeId, it, e.previousValue, e.desiredValue, e.applied) }
    }
    override suspend fun upsertRecord(r: SettingRecord) =
        db.modeRecords().upsert(ModeSettingRecordEntity(r.modeId, r.key.name, r.previousValue, r.desiredValue, r.applied, clock()))
    override suspend fun deleteRecords(modeId: Long) = db.modeRecords().deleteFor(modeId)

    // ---- Routines
    /** Moves secret literals out of actions before they reach the database (set by the app graph). */
    var sealSecrets: (Routine) -> Routine = { it }

    suspend fun saveRoutine(routine: Routine): Long {
        val r = sealSecrets(routine)
        val now = clock()
        val e = RoutineEntity(
            id = r.id, name = r.name, description = r.description, enabled = r.enabled,
            triggersJson = AutomationJson.encodeToString(triggerList, r.triggers),
            conditionJson = AutomationJson.encodeToString(ConditionGroup.serializer(), r.condition),
            actionsJson = AutomationJson.encodeToString(actionList, r.actions),
            elseActionsJson = AutomationJson.encodeToString(actionList, r.elseActions),
            cooldownSeconds = r.cooldownSeconds, priority = r.priority, stopOnFailure = r.stopOnFailure,
            lastRunAt = r.lastRunAt, createdAt = now, updatedAt = now,
        )
        return if (r.id == 0L) db.routines().insert(e.copy(id = 0)) else {
            val old = db.routines().get(r.id) ?: return db.routines().insert(e.copy(id = 0))
            db.routines().update(e.copy(createdAt = old.createdAt, lastRunAt = old.lastRunAt)); r.id
        }
    }

    suspend fun deleteRoutine(id: Long) = db.routines().delete(id)
    suspend fun setRoutineEnabled(id: Long, enabled: Boolean) = db.routines().setEnabled(id, enabled, clock())
    suspend fun allRoutines() = db.routines().getAll().map { it.toDomain() }
    suspend fun lastSuccess(routineId: Long) = db.executions().lastSuccess(routineId)?.toRow()

    override suspend fun enabledRoutines() = db.routines().getEnabled().map { it.toDomain() }
    override suspend fun getRoutine(id: Long) = db.routines().get(id)?.toDomain()
    override suspend fun markRun(id: Long, at: Long) = db.routines().markRun(id, at)
    override suspend fun enabledModes() = db.modes().getAll().filter { it.enabled }.map { it.toDomain() }

    // ---- History
    override suspend fun record(report: ExecutionReport) {
        db.executions().insert(ExecutionEntity(
            routineId = report.routineId, routineName = report.routineName, trigger = report.trigger,
            startTime = report.startTime, endTime = report.endTime, status = report.status.name, error = report.error,
            detailsJson = AutomationJson.encodeToString(ExecutionReport.serializer(), report),
        ))
        db.executions().trim(KEEP_EXECUTIONS)
    }

    suspend fun clearHistory() = db.executions().clear()

    // ---- Variables
    override suspend fun get(name: String) = db.variables().get(name)
    override suspend fun set(name: String, value: String) = db.variables().upsert(VariableEntity(name, value, clock()))
    suspend fun deleteVariable(name: String) = db.variables().delete(name)

    // ---- Persistent runs (process-death recovery)
    val runStore: RunStore = object : RunStore {
        override suspend fun save(s: RunState) = db.activeRuns().upsert(ActiveRunEntity(
            s.runId, s.program.routineId, s.status.name, s.resumeAt, s.updatedAt,
            AutomationJson.encodeToString(RunState.serializer(), s),
        ))
        override suspend fun load(runId: String) = db.activeRuns().get(runId)?.decode()
        override suspend fun all() = db.activeRuns().getAll().mapNotNull { it.decode() }
        override suspend fun delete(runId: String) = db.activeRuns().delete(runId)
        private fun ActiveRunEntity.decode() = runCatching { AutomationJson.decodeFromString(RunState.serializer(), stateJson) }.getOrNull()
    }
    /** Routine id to whether its current run is waiting (true) or running (false). */
    val activeRuns: Flow<Map<Long, Boolean>> = db.activeRuns().observeAll().map { l -> l.associate { it.routineId to (it.status == RunStatus.WAITING.name) } }
    val activeRunCount: Flow<Int> = db.activeRuns().observeCount()

    // ---- Permission snapshots (revocation detection)
    suspend fun permissionStates() = db.permissions().getAll()
    suspend fun savePermissionState(id: String, granted: Boolean) = db.permissions().upsert(PermissionStateEntity(id, granted, clock()))

    companion object { const val KEEP_EXECUTIONS = 500 }
}
