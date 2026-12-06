package app.paradox.modesroutines.core.automation

import app.paradox.modesroutines.core.common.*
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import java.util.concurrent.ConcurrentHashMap

interface RoutineStore {
    suspend fun enabledRoutines(): List<Routine>
    suspend fun getRoutine(id: Long): Routine?
    suspend fun markRun(id: Long, at: Long)
    suspend fun enabledModes(): List<ModeDef>
}

interface HistoryStore {
    suspend fun record(report: ExecutionReport)
}

interface VariableStore {
    suspend fun get(name: String): String?
    suspend fun set(name: String, value: String)
}

/** Executes device-facing actions (settings, intents, notifications, HTTP). Control flow stays in the engine. */
interface ActionPerformer {
    suspend fun perform(action: Action, vars: VariableStore): ActionResult
}

/** Mode operations as seen by the engine (implemented by the app's ModeService). */
interface ModeController {
    suspend fun activate(id: Long, reason: String, chainDepth: Int): ModeChangeReport
    suspend fun deactivate(id: Long, reason: String, chainDepth: Int): ModeChangeReport
    suspend fun toggle(id: Long, reason: String, chainDepth: Int): ModeChangeReport
}

fun interface ContextProvider {
    suspend fun snapshot(): ConditionContext
}

@Serializable
enum class StepStatus { SUCCESS, FAILED, SKIPPED }

@Serializable
enum class ExecStatus { SUCCESS, PARTIAL, FAILED, SKIPPED, CANCELLED }

@Serializable
data class StepLog(
    val action: String,
    val status: StepStatus,
    val message: String,
    val suggestedFix: String? = null,
    val attempts: Int = 1,
    val at: Long,
)

@Serializable
data class ExecutionReport(
    val routineId: Long?,
    val routineName: String,
    val trigger: String,
    val startTime: Long,
    val endTime: Long,
    val status: ExecStatus,
    val branch: String = "THEN",
    val conditionTrace: List<String> = emptyList(),
    val steps: List<StepLog> = emptyList(),
    val error: String? = null,
)

data class RetryPolicy(val maxRetries: Int = 2, val backoffMillis: Long = 2_000)

/**
 * Event-driven routine engine. Independent of UI; driven by platform listeners via [dispatch].
 * - Duplicate prevention: a routine already running is not started again (execution lock).
 * - Cooldown: per routine, persisted through [RoutineStore.markRun].
 * - Concurrency: matched routines run concurrently, actions within a routine run sequentially.
 */
class RoutineEngine(
    private val store: RoutineStore,
    private val history: HistoryStore,
    private val vars: VariableStore,
    private val performer: ActionPerformer,
    private val modes: ModeController,
    private val contextProvider: ContextProvider,
    private val names: () -> NameLookup = { NameLookup.Ids },
    private val clock: () -> Long = System::currentTimeMillis,
    private val retry: RetryPolicy = RetryPolicy(),
) {
    private val running = ConcurrentHashMap<Long, Job>()

    val runningRoutineIds: Set<Long> get() = running.keys.toSet()

    fun cancel(routineId: Long): Boolean = running[routineId]?.let { it.cancel(); true } ?: false

    suspend fun dispatch(event: TriggerEvent): List<ExecutionReport> = coroutineScope {
        if (event.chainDepth > MAX_CHAIN_DEPTH) return@coroutineScope emptyList()

        // Mode activation / deactivation triggers.
        for (mode in store.enabledModes()) {
            val on = mode.config.activationTriggers.withIndex().any { (i, t) -> t.matches(event, TriggerKeys.modeOn(mode.id, i)) }
            val off = mode.config.deactivationTriggers.withIndex().any { (i, t) -> t.matches(event, TriggerKeys.modeOff(mode.id, i)) }
            val auto = event.type == EventType.ALARM && event.data["target"] == TriggerKeys.autoOff(mode.id)
            if (on && !mode.active) modes.activate(mode.id, event.describe(), event.chainDepth)
            else if ((off || auto) && mode.active) modes.deactivate(mode.id, if (auto) "Automatic deactivation" else event.describe(), event.chainDepth)
        }

        val matched = store.enabledRoutines()
            .filter { r -> r.triggers.withIndex().any { (i, t) -> t.matches(event, TriggerKeys.routine(r.id, i)) } }
            .sortedByDescending { it.priority }
        matched.map { r -> async { run(r, event.describe(), chainDepth = event.chainDepth) } }.awaitAll()
    }

    /** Runs a routine now. [manual] = started by the user ("Test"): bypasses cooldown. */
    suspend fun run(
        routine: Routine,
        trigger: String,
        manual: Boolean = false,
        depth: Int = 0,
        chainDepth: Int = 0,
    ): ExecutionReport {
        val start = clock()
        val job = currentCoroutineContext()[Job] ?: Job()
        if (running.putIfAbsent(routine.id, job) != null) {
            return finish(ExecutionReport(routine.id, routine.name, trigger, start, clock(), ExecStatus.SKIPPED,
                error = "Already running; duplicate trigger ignored"), record = depth == 0)
        }
        try {
            val last = routine.lastRunAt
            if (!manual && routine.cooldownSeconds > 0 && last != null && start - last < routine.cooldownSeconds * 1000L) {
                return finish(ExecutionReport(routine.id, routine.name, trigger, start, clock(), ExecStatus.SKIPPED,
                    error = "In cooldown (${routine.cooldownSeconds}s)"), record = false)
            }
            val ctx = contextProvider.snapshot()
            val (passed, trace) = ConditionEvaluator.evaluateWithTrace(routine.condition, ctx, names())
            if (!passed && routine.elseActions.isEmpty()) {
                return finish(ExecutionReport(routine.id, routine.name, trigger, start, clock(), ExecStatus.SKIPPED,
                    branch = "NONE", conditionTrace = trace, error = "Conditions not met"), record = true)
            }
            store.markRun(routine.id, start)
            val state = ExecState(routine, depth, chainDepth)
            try {
                execList(if (passed) routine.actions else routine.elseActions, state)
            } catch (c: CancellationException) {
                state.steps += StepLog("Routine", StepStatus.SKIPPED, "Cancelled", at = clock())
                withContext(NonCancellable) {
                    finish(ExecutionReport(routine.id, routine.name, trigger, start, clock(), ExecStatus.CANCELLED,
                        if (passed) "THEN" else "ELSE", trace, state.steps, "Cancelled"), record = true)
                }
                throw c
            }
            val failed = state.steps.count { it.status == StepStatus.FAILED }
            val ok = state.steps.count { it.status == StepStatus.SUCCESS }
            val status = when {
                failed == 0 -> ExecStatus.SUCCESS
                ok == 0 -> ExecStatus.FAILED
                else -> ExecStatus.PARTIAL
            }
            return finish(ExecutionReport(routine.id, routine.name, trigger, start, clock(), status,
                if (passed) "THEN" else "ELSE", trace, state.steps,
                state.steps.firstOrNull { it.status == StepStatus.FAILED }?.let { "${it.action}: ${it.message}" }), record = true)
        } finally {
            running.remove(routine.id, job)
        }
    }

    private suspend fun finish(r: ExecutionReport, record: Boolean): ExecutionReport {
        if (record) history.record(r)
        return r
    }

    private inner class ExecState(val routine: Routine, val depth: Int, val chainDepth: Int) {
        val steps = mutableListOf<StepLog>()
        var stopped = false
        fun log(a: Action, s: StepStatus, msg: String, fix: String? = null, attempts: Int = 1) {
            steps += StepLog(a.describe(names()), s, msg, fix, attempts, clock())
            if (s == StepStatus.FAILED && routine.stopOnFailure) stopped = true
        }
    }

    private suspend fun execList(actions: List<Action>, st: ExecState) {
        for (a in actions) {
            if (st.stopped) return
            currentCoroutineContext().ensureActive()
            execOne(a, st)
        }
    }

    private suspend fun execOne(a: Action, st: ExecState) {
        when (a) {
            is WaitAction -> {
                delay(a.seconds.coerceIn(0, MAX_WAIT_SECONDS) * 1000L)
                st.log(a, StepStatus.SUCCESS, "Waited")
            }
            StopRoutineAction -> { st.stopped = true; st.log(a, StepStatus.SUCCESS, "Routine stopped") }
            is BranchAction -> {
                val ok = ConditionEvaluator.evaluate(a.condition, contextProvider.snapshot())
                st.log(a, StepStatus.SUCCESS, if (ok) "Condition true → THEN" else "Condition false → ELSE")
                execList(if (ok) a.thenActions else a.elseActions, st)
            }
            is RepeatAction -> {
                val n = a.times.coerceIn(0, MAX_REPEAT)
                st.log(a, StepStatus.SUCCESS, "Repeating $n times")
                repeat(n) { if (!st.stopped) execList(a.actions, st) }
            }
            is ActivateModeAction -> modeStep(a, st, modes.activate(a.modeId, "Routine \"${st.routine.name}\"", st.chainDepth + 1))
            is DeactivateModeAction -> modeStep(a, st, modes.deactivate(a.modeId, "Routine \"${st.routine.name}\"", st.chainDepth + 1))
            is ToggleModeAction -> modeStep(a, st, modes.toggle(a.modeId, "Routine \"${st.routine.name}\"", st.chainDepth + 1))
            is SetVariableAction -> { vars.set(a.name, a.value); st.log(a, StepStatus.SUCCESS, "Stored") }
            is MathAction -> {
                val cur = vars.get(a.name)?.toDoubleOrNull() ?: 0.0
                if (a.op == MathOp.DIVIDE && a.operand == 0.0) {
                    st.log(a, StepStatus.FAILED, "Division by zero", "Use a non-zero operand")
                } else {
                    val v = when (a.op) {
                        MathOp.ADD -> cur + a.operand; MathOp.SUBTRACT -> cur - a.operand
                        MathOp.MULTIPLY -> cur * a.operand; MathOp.DIVIDE -> cur / a.operand
                    }
                    val text = if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()
                    vars.set(a.name, text)
                    st.log(a, StepStatus.SUCCESS, "{${a.name}} = $text")
                }
            }
            is RunRoutineAction -> {
                val child = store.getRoutine(a.routineId)
                when {
                    child == null -> st.log(a, StepStatus.FAILED, "Routine not found", "Edit this action and pick an existing routine")
                    st.depth >= MAX_NESTING -> st.log(a, StepStatus.FAILED, "Nesting limit ($MAX_NESTING) reached", "Avoid routines that call each other in a loop")
                    child.id == st.routine.id -> st.log(a, StepStatus.FAILED, "A routine cannot run itself")
                    else -> {
                        val r = run(child, "Called by \"${st.routine.name}\"", manual = true, depth = st.depth + 1, chainDepth = st.chainDepth)
                        st.log(a, if (r.status == ExecStatus.FAILED) StepStatus.FAILED else StepStatus.SUCCESS, "Child finished: ${r.status}")
                    }
                }
            }
            else -> performWithRetry(a, st)
        }
    }

    private fun modeStep(a: Action, st: ExecState, r: ModeChangeReport) {
        when {
            r.failures.isNotEmpty() -> {
                val f = r.failures.first()
                st.log(a, if (r.applied.isEmpty()) StepStatus.FAILED else StepStatus.SUCCESS,
                    (r.applied + r.failures.map { it.reason }).joinToString("; "), f.suggestedFix)
            }
            !r.changed -> st.log(a, StepStatus.SKIPPED, r.skipped.joinToString("; ").ifEmpty { "No change" })
            else -> st.log(a, StepStatus.SUCCESS, (r.applied + r.skipped).joinToString("; ").ifEmpty { "Done" })
        }
    }

    private suspend fun performWithRetry(a: Action, st: ExecState) {
        var attempts = 0
        while (true) {
            attempts++
            val r = try {
                performer.perform(a, vars)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                ActionResult.Failure("Unexpected error: ${t.javaClass.simpleName}: ${t.message}")
            }
            when (r) {
                is ActionResult.Success -> return st.log(a, StepStatus.SUCCESS, r.message, attempts = attempts)
                is ActionResult.Skipped -> return st.log(a, StepStatus.SKIPPED, r.reason, attempts = attempts)
                is ActionResult.Failure -> {
                    if (r.transient && attempts <= retry.maxRetries) {
                        delay(retry.backoffMillis * attempts)
                        continue
                    }
                    return st.log(a, StepStatus.FAILED, r.reason, r.suggestedFix, attempts)
                }
            }
        }
    }

    companion object {
        const val MAX_NESTING = 3
        const val MAX_CHAIN_DEPTH = 4
        const val MAX_REPEAT = 100
        const val MAX_WAIT_SECONDS = 6 * 3600
    }
}
