package app.paradox.modesroutines.core.automation

import app.paradox.modesroutines.core.common.*
import kotlinx.serialization.Serializable

/**
 * Flat instruction form of a routine's action tree. Nested branches and repeats become jumps and
 * loop counters, so execution can be checkpointed as (pc, slots) and resumed after process death.
 * The program is always recompiled from the persisted action snapshot; compilation is deterministic.
 */
sealed class Instr {
    data class Do(val action: Action) : Instr()
    data class Wait(val action: WaitAction) : Instr()
    data class JumpIfNot(val branch: BranchAction, val target: Int) : Instr()
    data class Jump(val target: Int) : Instr()
    data class LoopInit(val action: RepeatAction, val slot: Int) : Instr()
    data class LoopCheck(val slot: Int, val exit: Int) : Instr()
    data class LoopNext(val slot: Int, val start: Int) : Instr()
    data class Halt(val action: Action) : Instr()
}

object ProgramCompiler {
    fun compile(actions: List<Action>): List<Instr> {
        val out = mutableListOf<Instr>()
        var nextSlot = 0
        fun emit(list: List<Action>) {
            for (a in list) when (a) {
                is BranchAction -> {
                    val jumpIdx = out.size; out += Instr.Jump(-1) // placeholder
                    emit(a.thenActions)
                    val skipElseIdx = out.size; out += Instr.Jump(-1)
                    val elseStart = out.size
                    emit(a.elseActions)
                    out[jumpIdx] = Instr.JumpIfNot(a, elseStart)
                    out[skipElseIdx] = Instr.Jump(out.size)
                }
                is RepeatAction -> {
                    val slot = nextSlot++
                    out += Instr.LoopInit(a, slot)
                    val checkIdx = out.size; out += Instr.LoopCheck(slot, -1)
                    emit(a.actions)
                    out += Instr.LoopNext(slot, checkIdx)
                    out[checkIdx] = Instr.LoopCheck(slot, out.size)
                }
                is WaitAction -> out += Instr.Wait(a)
                StopRoutineAction -> out += Instr.Halt(a)
                else -> out += Instr.Do(a)
            }
        }
        emit(actions)
        return out
    }
}

/**
 * Whether re-running an action after an interruption is harmless. Actions with external or
 * user-visible side effects are never repeated automatically.
 */
fun Action.isIdempotent(): Boolean = when (this) {
    is SetSettingAction, is SetVariableAction, is ActivateModeAction, is DeactivateModeAction -> true
    is HttpAction -> method == HttpMethod.GET
    else -> false // notify, launch/open, timer, toggle mode, math, POST, run routine
}

@Serializable
data class RunProgram(val routineId: Long, val name: String, val actions: List<Action>, val stopOnFailure: Boolean)

@Serializable
enum class RunStatus { RUNNING, WAITING }

/** Persisted state of an in-progress routine run (table `active_runs`). */
@Serializable
data class RunState(
    val runId: String,
    val program: RunProgram,
    val trigger: String,
    val startTime: Long,
    val branch: String,
    val conditionTrace: List<String> = emptyList(),
    val manual: Boolean = false,
    val depth: Int = 0,
    val chainDepth: Int = 0,
    val callStack: List<Long> = emptyList(),
    var pc: Int = 0,
    val slots: MutableMap<Int, Int> = mutableMapOf(),
    val steps: MutableList<StepLog> = mutableListOf(),
    var status: RunStatus = RunStatus.RUNNING,
    var resumeAt: Long? = null,
    /** Set while a non-idempotent action is executing; if we die here its outcome is unknown. */
    var inFlightPc: Int? = null,
    var cancelRequested: Boolean = false,
    var stopped: Boolean = false,
    var interruptions: Int = 0,
    var updatedAt: Long = 0,
)

interface RunStore {
    suspend fun save(s: RunState)
    suspend fun load(runId: String): RunState?
    suspend fun all(): List<RunState>
    suspend fun delete(runId: String)
}

/** Schedules wake-ups for persisted waits and the crash watchdog (AlarmManager on Android). */
interface RunScheduler {
    fun scheduleResume(runId: String, atMillis: Long, exact: Boolean)
    fun cancelResume(runId: String)

    object None : RunScheduler {
        override fun scheduleResume(runId: String, atMillis: Long, exact: Boolean) = Unit
        override fun cancelResume(runId: String) = Unit
    }
}

class InMemoryRunStore : RunStore {
    private val map = java.util.concurrent.ConcurrentHashMap<String, String>()
    override suspend fun save(s: RunState) { map[s.runId] = AutomationJson.encodeToString(RunState.serializer(), s) }
    override suspend fun load(runId: String) = map[runId]?.let { AutomationJson.decodeFromString(RunState.serializer(), it) }
    override suspend fun all() = map.values.map { AutomationJson.decodeFromString(RunState.serializer(), it) }
    override suspend fun delete(runId: String) { map.remove(runId) }
}
