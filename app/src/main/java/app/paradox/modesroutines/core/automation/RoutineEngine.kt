package app.paradox.modesroutines.core.automation

import app.paradox.modesroutines.core.common.*
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    /** Stores a secret variable. Production stores encrypt it (Keystore); test fakes may keep it in memory. */
    suspend fun setSecret(name: String, value: String) = set(name, value)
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
enum class StepStatus { SUCCESS, FAILED, SKIPPED, INFO }

@Serializable
enum class ExecStatus { SUCCESS, PARTIAL, FAILED, SKIPPED, CANCELLED, INTERRUPTED }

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
    val runId: String? = null,
    val interruptions: Int = 0,
    val dryRun: Boolean = false,
)

data class RetryPolicy(val maxRetries: Int = 2, val backoffMillis: Long = 2_000)

/**
 * Event-driven routine engine. Independent of UI; driven by platform listeners via [dispatch].
 *
 * - Every run is persisted in a [RunStore] and checkpointed after each instruction, so it can be
 *   resumed with [resume]/[recoverRuns] after process death or reboot. Non-idempotent actions are
 *   never replayed (see [isIdempotent]).
 * - Duplicate prevention: a routine already running is not started again (execution lock).
 * - Cooldown: per routine, persisted through [RoutineStore.markRun].
 * - Concurrency: routines matched by one event start in priority order (higher first); device
 *   setting writes are serialized, so with conflicting writes the later one deterministically wins.
 * - Cycles: a routine cannot call itself directly or indirectly (A → B → A).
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
    private val runs: RunStore = InMemoryRunStore(),
    private val scheduler: RunScheduler = RunScheduler.None,
    private val onError: (String, Throwable) -> Unit = { _, _ -> },
) {
    private val running = ConcurrentHashMap<Long, Job>()
    private val activeRuns = ConcurrentHashMap<String, Job>()
    private val cancelRequested = ConcurrentHashMap.newKeySet<Long>()
    private val settingsLock = Mutex()

    val runningRoutineIds: Set<Long> get() = running.keys.toSet()

    /** User-requested stop. Persisted, so it also applies to runs waiting across a restart. */
    suspend fun cancel(routineId: Long): Boolean {
        var found = false
        for (s in safe { runs.all() } ?: emptyList()) {
            if (s.program.routineId != routineId) continue
            found = true
            s.cancelRequested = true
            safe { runs.save(s) }
            if (!activeRuns.containsKey(s.runId)) { // not executing in this process: close it now
                s.steps += StepLog("Routine", StepStatus.INFO, "Cancelled", at = clock())
                finishRun(s, ExecStatus.CANCELLED, "Cancelled")
            }
        }
        val job = running[routineId]
        if (job != null) { cancelRequested += routineId; job.cancel(); found = true }
        return found
    }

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
            .sortedWith(compareByDescending<Routine> { it.priority }.thenBy { it.id })
        // UNDISPATCHED: each routine runs up to its first suspension in priority order before the next starts.
        matched.map { r -> async(start = CoroutineStart.UNDISPATCHED) { run(r, event.describe(), chainDepth = event.chainDepth) } }.awaitAll()
    }

    /** Runs a routine now. [manual] = started by the user ("Test"): bypasses cooldown. */
    suspend fun run(
        routine: Routine,
        trigger: String,
        manual: Boolean = false,
        depth: Int = 0,
        chainDepth: Int = 0,
        callStack: List<Long> = emptyList(),
        dryRun: Boolean = false,
    ): ExecutionReport {
        val start = clock()
        val job = currentCoroutineContext()[Job] ?: Job()
        if (!dryRun && running.putIfAbsent(routine.id, job) != null) {
            return record(ExecutionReport(routine.id, routine.name, trigger, start, clock(), ExecStatus.SKIPPED,
                error = "Already running; duplicate trigger ignored"), depth == 0)
        }
        try {
            val last = routine.lastRunAt
            if (!manual && routine.cooldownSeconds > 0 && last != null && start - last < routine.cooldownSeconds * 1000L) {
                return record(ExecutionReport(routine.id, routine.name, trigger, start, clock(), ExecStatus.SKIPPED,
                    error = "In cooldown (${routine.cooldownSeconds}s)"), false)
            }
            val ctx = contextProvider.snapshot()
            val (passed, trace) = ConditionEvaluator.evaluateWithTrace(routine.condition, ctx, names())
            if (!passed && routine.elseActions.isEmpty()) {
                return record(ExecutionReport(routine.id, routine.name, trigger, start, clock(), ExecStatus.SKIPPED,
                    branch = "NONE", conditionTrace = trace, error = "Conditions not met", dryRun = dryRun), !dryRun)
            }
            if (dryRun) return dryRunReport(routine, trigger, start, passed, trace)
            safe { store.markRun(routine.id, start) }
            val st = RunState(
                runId = UUID.randomUUID().toString(),
                program = RunProgram(routine.id, routine.name, if (passed) routine.actions else routine.elseActions, routine.stopOnFailure),
                trigger = trigger, startTime = start, branch = if (passed) "THEN" else "ELSE", conditionTrace = trace,
                manual = manual, depth = depth, chainDepth = chainDepth, callStack = callStack + routine.id,
            )
            return drive(st)
        } finally {
            if (!dryRun) running.remove(routine.id, job)
        }
    }

    /**
     * Resumes a persisted run (after process death, reboot, or a persisted wait elapsing).
     * Returns null if nothing was resumed (already executing in this process, or unknown run).
     */
    suspend fun resume(runId: String, reason: String): ExecutionReport? {
        if (activeRuns.containsKey(runId)) { scheduler.scheduleResume(runId, clock() + WATCHDOG_MS, false); return null }
        val st = safe { runs.load(runId) } ?: return null
        val routineId = st.program.routineId
        val job = currentCoroutineContext()[Job] ?: Job()
        if (running.putIfAbsent(routineId, job) != null) {
            scheduler.scheduleResume(runId, clock() + WATCHDOG_MS, false); return null
        }
        try {
            val now = clock()
            if (st.cancelRequested) {
                st.steps += StepLog("Routine", StepStatus.INFO, "Cancelled", at = now)
                return finishRun(st, ExecStatus.CANCELLED, "Cancelled")
            }
            val program = ProgramCompiler.compile(st.program.actions)
            when (st.status) {
                RunStatus.WAITING -> {
                    val due = st.resumeAt ?: now
                    if (now - due > MAX_LATE_MS) return abandon(st, "Wait ended ${(now - due) / 60_000} min ago while the app was stopped; remaining actions were not run")
                }
                RunStatus.RUNNING -> {
                    if (now - st.updatedAt > MAX_RUNNING_GAP_MS) return abandon(st, "Interrupted ${(now - st.updatedAt) / 60_000} min ago; remaining actions were not run")
                    val ins = program.getOrNull(st.pc)
                    if (st.inFlightPc == st.pc && ins is Instr.Do && !ins.action.isIdempotent()) {
                        st.steps += StepLog(ins.action.describe(names()), StepStatus.SKIPPED,
                            "Interrupted while running; not repeated to avoid a duplicate side effect", at = now)
                        st.pc++
                    }
                    st.inFlightPc = null
                }
            }
            st.interruptions++
            st.steps += StepLog("Engine", StepStatus.INFO, "Resumed ($reason)", at = now)
            return drive(st)
        } finally {
            running.remove(routineId, job)
        }
    }

    /** Resumes every persisted run not executing in this process. Call on app start and boot. */
    suspend fun recoverRuns(reason: String): List<ExecutionReport> = coroutineScope {
        val pending = (safe { runs.all() } ?: emptyList()).filter { !activeRuns.containsKey(it.runId) }
        pending.map { async { resume(it.runId, reason) } }.awaitAll().filterNotNull()
    }

    private suspend fun abandon(st: RunState, msg: String): ExecutionReport {
        st.steps += StepLog("Engine", StepStatus.INFO, msg, at = clock())
        return finishRun(st, ExecStatus.INTERRUPTED, msg)
    }

    private suspend fun drive(st: RunState): ExecutionReport {
        val job = currentCoroutineContext()[Job] ?: Job()
        activeRuns[st.runId] = job
        checkpoint(st)
        scheduler.scheduleResume(st.runId, clock() + WATCHDOG_MS, false) // crash watchdog
        try {
            execute(st, ProgramCompiler.compile(st.program.actions))
        } catch (c: CancellationException) {
            if (cancelRequested.remove(st.program.routineId) || st.cancelRequested) {
                withContext(NonCancellable) {
                    st.steps += StepLog("Routine", StepStatus.INFO, "Cancelled", at = clock())
                    finishRun(st, ExecStatus.CANCELLED, "Cancelled")
                }
            }
            // Otherwise the app/process is shutting down: keep the persisted state so it can resume.
            throw c
        } finally {
            activeRuns.remove(st.runId, job)
        }
        val steps = st.steps.filter { it.status != StepStatus.INFO }
        val failed = steps.count { it.status == StepStatus.FAILED }
        val ok = steps.count { it.status == StepStatus.SUCCESS }
        val status = when {
            failed == 0 && ok == 0 && steps.isNotEmpty() -> ExecStatus.SKIPPED
            failed == 0 -> ExecStatus.SUCCESS
            ok == 0 -> ExecStatus.FAILED
            else -> ExecStatus.PARTIAL
        }
        return finishRun(st, status, st.steps.firstOrNull { it.status == StepStatus.FAILED }?.let { "${it.action}: ${it.message}" })
    }

    private suspend fun finishRun(st: RunState, status: ExecStatus, error: String?): ExecutionReport {
        scheduler.cancelResume(st.runId)
        safe { runs.delete(st.runId) }
        return record(ExecutionReport(st.program.routineId, st.program.name, st.trigger, st.startTime, clock(), status,
            st.branch, st.conditionTrace, st.steps.toList(), error, st.runId, st.interruptions), true)
    }

    private suspend fun checkpoint(st: RunState) {
        st.updatedAt = clock()
        safe { runs.save(st) }
    }

    /** History failures must never break execution or leave locks held. */
    private suspend fun record(r: ExecutionReport, persist: Boolean): ExecutionReport {
        if (persist) safe { history.record(r) }
        return r
    }

    private suspend fun <T> safe(block: suspend () -> T): T? = try { block() } catch (c: CancellationException) { throw c } catch (t: Throwable) {
        onError("Engine storage error", t); null
    }

    private fun log(st: RunState, a: Action, s: StepStatus, msg: String, fix: String? = null, attempts: Int = 1) {
        st.steps += StepLog(a.describe(names()), s, msg, fix, attempts, clock())
        if (s == StepStatus.FAILED && st.program.stopOnFailure) st.stopped = true
    }

    private suspend fun execute(st: RunState, program: List<Instr>) {
        while (st.pc < program.size && !st.stopped) {
            currentCoroutineContext().ensureActive()
            when (val ins = program[st.pc]) {
                is Instr.Do -> {
                    if (!ins.action.isIdempotent()) { st.inFlightPc = st.pc; checkpoint(st) }
                    execAction(ins.action, st)
                    st.inFlightPc = null
                    st.pc++
                }
                is Instr.Wait -> {
                    val now = clock()
                    if (st.status != RunStatus.WAITING || st.resumeAt == null) {
                        st.resumeAt = now + ins.action.seconds.coerceIn(0, MAX_WAIT_SECONDS) * 1000L
                        st.status = RunStatus.WAITING
                        checkpoint(st)
                    }
                    val until = st.resumeAt!!
                    if (until - now >= PERSISTED_WAIT_MS) scheduler.scheduleResume(st.runId, until, true)
                    delay((until - now).coerceAtLeast(0))
                    st.status = RunStatus.RUNNING; st.resumeAt = null
                    log(st, ins.action, StepStatus.SUCCESS, "Waited")
                    st.pc++
                    scheduler.scheduleResume(st.runId, clock() + WATCHDOG_MS, false)
                }
                is Instr.JumpIfNot -> {
                    val ok = ConditionEvaluator.evaluate(ins.branch.condition, contextProvider.snapshot())
                    log(st, ins.branch, StepStatus.INFO, if (ok) "Condition true → THEN" else "Condition false → ELSE")
                    st.pc = if (ok) st.pc + 1 else ins.target
                }
                is Instr.Jump -> st.pc = ins.target
                is Instr.LoopInit -> {
                    val n = ins.action.times.coerceIn(0, MAX_REPEAT)
                    st.slots[ins.slot] = n
                    log(st, ins.action, StepStatus.INFO, "Repeating $n times")
                    st.pc++
                }
                is Instr.LoopCheck -> st.pc = if ((st.slots[ins.slot] ?: 0) <= 0) ins.exit else st.pc + 1
                is Instr.LoopNext -> { st.slots[ins.slot] = (st.slots[ins.slot] ?: 1) - 1; st.pc = ins.start }
                is Instr.Halt -> { log(st, ins.action, StepStatus.INFO, "Routine stopped"); st.stopped = true; st.pc++ }
            }
            checkpoint(st)
        }
    }

    private suspend fun execAction(a: Action, st: RunState) {
        val reason = "Routine \"${st.program.name}\""
        when (a) {
            is ActivateModeAction -> modeStep(a, st, modes.activate(a.modeId, reason, st.chainDepth + 1))
            is DeactivateModeAction -> modeStep(a, st, modes.deactivate(a.modeId, reason, st.chainDepth + 1))
            is ToggleModeAction -> modeStep(a, st, modes.toggle(a.modeId, reason, st.chainDepth + 1))
            is SetVariableAction -> {
                try {
                    if (a.secret) vars.setSecret(a.name, a.value) else vars.set(a.name, a.value)
                    log(st, a, StepStatus.SUCCESS, if (a.secret) "Stored (encrypted)" else "Stored")
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Exception) {
                    log(st, a, StepStatus.FAILED, e.message ?: "Could not store the variable", "Edit this action and enter the value again")
                }
            }
            is MathAction -> {
                val cur = vars.get(a.name)?.toDoubleOrNull() ?: 0.0
                if (a.op == MathOp.DIVIDE && a.operand == 0.0) {
                    log(st, a, StepStatus.FAILED, "Division by zero", "Use a non-zero operand")
                } else {
                    val v = when (a.op) {
                        MathOp.ADD -> cur + a.operand; MathOp.SUBTRACT -> cur - a.operand
                        MathOp.MULTIPLY -> cur * a.operand; MathOp.DIVIDE -> cur / a.operand
                    }
                    val text = if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()
                    vars.set(a.name, text)
                    log(st, a, StepStatus.SUCCESS, "{${a.name}} = $text")
                }
            }
            is RunRoutineAction -> {
                val child = store.getRoutine(a.routineId)
                when {
                    child == null -> log(st, a, StepStatus.FAILED, "Routine not found", "Edit this action and pick an existing routine")
                    child.id in st.callStack -> log(st, a, StepStatus.FAILED,
                        "Cycle detected: " + (st.callStack + child.id).joinToString(" → ") { names().routineName(it) },
                        "Remove the Run routine action that loops back")
                    st.depth >= MAX_NESTING -> log(st, a, StepStatus.FAILED, "Nesting limit ($MAX_NESTING) reached", "Avoid deep routine chains")
                    else -> {
                        val r = run(child, "Called by \"${st.program.name}\"", manual = true, depth = st.depth + 1,
                            chainDepth = st.chainDepth, callStack = st.callStack)
                        // A parent never reports success when its child did not fully succeed.
                        when (r.status) {
                            ExecStatus.SUCCESS -> log(st, a, StepStatus.SUCCESS, "Child routine succeeded")
                            ExecStatus.SKIPPED -> log(st, a, StepStatus.SKIPPED, "Child routine skipped: ${r.error ?: "nothing to do"}")
                            else -> log(st, a, StepStatus.FAILED, "Child routine ${r.status.name.lowercase()}: ${r.error ?: "see its history entry"}")
                        }
                    }
                }
            }
            else -> {
                if (a is SetSettingAction) settingsLock.withLock { performWithRetry(a, st) } else performWithRetry(a, st)
            }
        }
    }

    private fun modeStep(a: Action, st: RunState, r: ModeChangeReport) {
        when {
            r.failures.isNotEmpty() -> {
                val f = r.failures.first()
                log(st, a, if (r.applied.isEmpty()) StepStatus.FAILED else StepStatus.SUCCESS,
                    (r.applied + r.failures.map { it.reason }).joinToString("; "), f.suggestedFix)
            }
            !r.changed -> log(st, a, StepStatus.SKIPPED, r.skipped.joinToString("; ").ifEmpty { "No change" })
            else -> log(st, a, StepStatus.SUCCESS, (r.applied + r.skipped).joinToString("; ").ifEmpty { "Done" })
        }
    }

    private suspend fun performWithRetry(a: Action, st: RunState) {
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
                is ActionResult.Success -> return log(st, a, StepStatus.SUCCESS, r.message, attempts = attempts)
                is ActionResult.Skipped -> return log(st, a, StepStatus.SKIPPED, r.reason, attempts = attempts)
                is ActionResult.Failure -> {
                    // Only actions that are safe to repeat are retried.
                    if (r.transient && a.isIdempotent() && attempts <= retry.maxRetries) {
                        delay(retry.backoffMillis * attempts)
                        continue
                    }
                    val note = if (attempts > 1) " (gave up after $attempts attempts)" else ""
                    return log(st, a, StepStatus.FAILED, r.reason + note, r.suggestedFix, attempts)
                }
            }
        }
    }

    /** P2-02: evaluates conditions and lists what would run, without touching the device or network. */
    private suspend fun dryRunReport(routine: Routine, trigger: String, start: Long, passed: Boolean, trace: List<String>): ExecutionReport {
        val program = ProgramCompiler.compile(if (passed) routine.actions else routine.elseActions)
        val ctx = contextProvider.snapshot()
        val steps = mutableListOf<StepLog>()
        val slots = mutableMapOf<Int, Int>()
        var pc = 0; var guard = 0
        while (pc < program.size && guard++ < 1000) {
            when (val ins = program[pc]) {
                is Instr.Do -> { steps += StepLog(ins.action.describe(names()), StepStatus.INFO, "Would run", at = clock()); pc++ }
                is Instr.Wait -> { steps += StepLog(ins.action.describe(names()), StepStatus.INFO, "Would wait", at = clock()); pc++ }
                is Instr.JumpIfNot -> {
                    val ok = ConditionEvaluator.evaluate(ins.branch.condition, ctx)
                    steps += StepLog(ins.branch.describe(names()), StepStatus.INFO, if (ok) "Condition true now → THEN" else "Condition false now → ELSE", at = clock())
                    pc = if (ok) pc + 1 else ins.target
                }
                is Instr.Jump -> pc = ins.target
                is Instr.LoopInit -> { slots[ins.slot] = ins.action.times.coerceIn(0, MAX_REPEAT); steps += StepLog(ins.action.describe(names()), StepStatus.INFO, "Would repeat", at = clock()); pc++ }
                is Instr.LoopCheck -> pc = if ((slots[ins.slot] ?: 0) <= 0) ins.exit else pc + 1
                is Instr.LoopNext -> { slots[ins.slot] = (slots[ins.slot] ?: 1) - 1; pc = ins.start }
                is Instr.Halt -> { steps += StepLog("Stop", StepStatus.INFO, "Would stop here", at = clock()); pc = program.size }
            }
        }
        return ExecutionReport(routine.id, routine.name, trigger, start, clock(), ExecStatus.SKIPPED,
            if (passed) "THEN" else "ELSE", trace, steps, "Dry run: nothing was changed", dryRun = true)
    }

    companion object {
        const val MAX_NESTING = 3
        const val MAX_CHAIN_DEPTH = 4
        const val MAX_REPEAT = 100
        const val MAX_WAIT_SECONDS = 6 * 3600
        /** Waits at least this long get an alarm so they survive process death. */
        const val PERSISTED_WAIT_MS = 10_000L
        /** Re-launch window for a run that died mid-way without a pending wait. */
        const val WATCHDOG_MS = 2 * 60_000L
        /** A run that died this long ago is not resumed; it is recorded as interrupted. */
        const val MAX_RUNNING_GAP_MS = 15 * 60_000L
        /** A wait resumed this late is abandoned instead of firing stale actions. */
        const val MAX_LATE_MS = 30 * 60_000L
    }
}