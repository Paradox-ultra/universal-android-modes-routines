package app.paradox.modesroutines

import app.paradox.modesroutines.core.automation.*
import app.paradox.modesroutines.core.common.*
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class RoutineEngineTest {

    private class Env(routines: List<Routine>, modes: List<ModeDef> = emptyList(), var now: Long = 1_000_000) {
        val ctx = FakeContext()
        val history = mutableListOf<ExecutionReport>()
        val performed = mutableListOf<Action>()
        val vars = mutableMapOf<String, String>()
        val routineMap = routines.associateBy { it.id }.toMutableMap()
        val modeStore = FakeModeStore(modes)
        val device = FakeDevice(mapOf(SettingKey.BRIGHTNESS to 70))
        val manager = ModeStateManager(modeStore, device)
        var nextResults = ArrayDeque<ActionResult>()

        val store = object : RoutineStore {
            override suspend fun enabledRoutines() = routineMap.values.filter { it.enabled }
            override suspend fun getRoutine(id: Long) = routineMap[id]
            override suspend fun markRun(id: Long, at: Long) { routineMap[id]?.let { routineMap[id] = it.copy(lastRunAt = at) } }
            override suspend fun enabledModes() = modeStore.allModes()
        }
        val varStore = object : VariableStore {
            override suspend fun get(name: String) = vars[name]
            override suspend fun set(name: String, value: String) { vars[name] = value }
        }
        val performer = object : ActionPerformer {
            override suspend fun perform(action: Action, vars: VariableStore): ActionResult {
                performed += action
                return nextResults.removeFirstOrNull() ?: ActionResult.Success("done")
            }
        }
        val modeCtl = object : ModeController {
            override suspend fun activate(id: Long, reason: String, chainDepth: Int) = manager.activate(id)
            override suspend fun deactivate(id: Long, reason: String, chainDepth: Int) = manager.deactivate(id)
            override suspend fun toggle(id: Long, reason: String, chainDepth: Int) = manager.toggle(id)
        }
        val engine = RoutineEngine(store, object : HistoryStore { override suspend fun record(report: ExecutionReport) { history += report } },
            varStore, performer, modeCtl, { ctx.also { c -> c.vars.clear(); c.vars.putAll(vars) } }, clock = { now },
            retry = RetryPolicy(maxRetries = 2, backoffMillis = 10))
    }

    private val notify = NotifyAction("t", "x")

    @Test fun triggerMatchingRunsOnlyMatchingRoutines() = runTest {
        val env = Env(listOf(
            Routine(1, "wifi", triggers = listOf(WifiTrigger(true, "College")), actions = listOf(notify)),
            Routine(2, "power", triggers = listOf(PowerTrigger(true)), actions = listOf(notify)),
            Routine(3, "disabled", enabled = false, triggers = listOf(WifiTrigger(true)), actions = listOf(notify)),
        ))
        val reports = env.engine.dispatch(TriggerEvent(EventType.WIFI_CONNECTED, mapOf("ssid" to "college")))
        assertEquals(listOf("wifi"), reports.map { it.routineName })
        assertEquals(ExecStatus.SUCCESS, reports[0].status)
    }

    @Test fun batteryCrossingOnlyFiresOnce() = runTest {
        val env = Env(listOf(Routine(1, "low", triggers = listOf(BatteryLevelTrigger(30, true)), actions = listOf(notify))))
        assertEquals(1, env.engine.dispatch(TriggerEvent(EventType.BATTERY_LEVEL, mapOf("level" to "29", "previous" to "30"))).size)
        assertEquals(0, env.engine.dispatch(TriggerEvent(EventType.BATTERY_LEVEL, mapOf("level" to "28", "previous" to "29"))).size)
    }

    @Test fun conditionsSelectThenOrElse() = runTest {
        val r = Routine(1, "r", triggers = listOf(PowerTrigger(true)),
            condition = ConditionGroup(children = listOf(ChargingCondition(true))),
            actions = listOf(SetVariableAction("b", "then")), elseActions = listOf(SetVariableAction("b", "else")))
        val env = Env(listOf(r))
        env.engine.dispatch(TriggerEvent(EventType.POWER_CONNECTED))
        assertEquals("else", env.vars["b"])
        env.ctx.isCharging = true; env.now += 10_000
        env.engine.dispatch(TriggerEvent(EventType.POWER_CONNECTED))
        assertEquals("then", env.vars["b"])
    }

    @Test fun conditionsNotMetWithoutElseIsSkipped() = runTest {
        val env = Env(listOf(Routine(1, "r", triggers = listOf(PowerTrigger(true)),
            condition = ConditionGroup(children = listOf(ChargingCondition(true))), actions = listOf(notify))))
        val rep = env.engine.dispatch(TriggerEvent(EventType.POWER_CONNECTED)).single()
        assertEquals(ExecStatus.SKIPPED, rep.status)
        assertTrue(env.performed.isEmpty())
    }

    @Test fun cooldownBlocksRepeatedRuns() = runTest {
        val env = Env(listOf(Routine(1, "r", triggers = listOf(ScreenTrigger(true)), actions = listOf(notify), cooldownSeconds = 60)))
        env.engine.dispatch(TriggerEvent(EventType.SCREEN_ON))
        env.now += 30_000
        assertEquals(ExecStatus.SKIPPED, env.engine.dispatch(TriggerEvent(EventType.SCREEN_ON)).single().status)
        env.now += 31_000
        assertEquals(ExecStatus.SUCCESS, env.engine.dispatch(TriggerEvent(EventType.SCREEN_ON)).single().status)
        assertEquals(2, env.performed.size)
    }

    @Test fun duplicateTriggerWhileRunningIsIgnored() = runTest {
        val env = Env(listOf(Routine(1, "slow", triggers = listOf(ScreenTrigger(true)), actions = listOf(WaitAction(10), notify))))
        val first = async { env.engine.dispatch(TriggerEvent(EventType.SCREEN_ON)) }
        advanceTimeBy(1_000)
        val second = env.engine.dispatch(TriggerEvent(EventType.SCREEN_ON)).single()
        assertEquals(ExecStatus.SKIPPED, second.status)
        assertTrue(second.error!!.contains("Already running"))
        assertEquals(ExecStatus.SUCCESS, first.await().single().status)
        assertEquals(1, env.performed.size)
    }

    @Test fun cancellationStopsRoutine() = runTest {
        val env = Env(listOf(Routine(1, "slow", triggers = listOf(ScreenTrigger(true)), actions = listOf(WaitAction(100), notify))))
        val job = async { runCatching { env.engine.dispatch(TriggerEvent(EventType.SCREEN_ON)) } }
        advanceTimeBy(1_000)
        assertTrue(env.engine.cancel(1))
        job.await()
        assertTrue(env.performed.isEmpty())
        assertEquals(ExecStatus.CANCELLED, env.history.last().status)
    }

    @Test fun transientFailuresAreRetried() = runTest {
        val env = Env(listOf(Routine(1, "http", actions = listOf(HttpAction(url = "https://x")))))
        env.nextResults.addAll(listOf(ActionResult.Failure("net", transient = true), ActionResult.Success("200")))
        val rep = env.engine.run(env.routineMap[1]!!, "test", manual = true)
        assertEquals(ExecStatus.SUCCESS, rep.status)
        assertEquals(2, rep.steps.single().attempts)
    }

    @Test fun permanentFailureIsReportedWithFix() = runTest {
        val env = Env(listOf(Routine(1, "dnd", actions = listOf(SetSettingAction(SettingKey.DND, 1), notify))))
        env.nextResults.add(ActionResult.Failure("Permission denied", "Grant DND access", AppPermission.NOTIFICATION_POLICY))
        val rep = env.engine.run(env.routineMap[1]!!, "test", manual = true)
        assertEquals(ExecStatus.PARTIAL, rep.status)
        assertEquals("Grant DND access", rep.steps[0].suggestedFix)
        assertEquals(StepStatus.SUCCESS, rep.steps[1].status)
    }

    @Test fun stopOnFailureHaltsSequence() = runTest {
        val env = Env(listOf(Routine(1, "r", actions = listOf(notify, notify), stopOnFailure = true)))
        env.nextResults.add(ActionResult.Failure("boom"))
        val rep = env.engine.run(env.routineMap[1]!!, "t", manual = true)
        assertEquals(1, rep.steps.size); assertEquals(ExecStatus.FAILED, rep.status)
    }

    @Test fun branchRepeatMathAndStop() = runTest {
        val env = Env(listOf(Routine(1, "r", actions = listOf(
            RepeatAction(3, listOf(MathAction("n", MathOp.ADD, 2.0))),
            BranchAction(ConditionGroup(children = listOf(VariableCondition("n", Compare.EQUAL, "6"))),
                thenActions = listOf(SetVariableAction("ok", "yes"), StopRoutineAction), elseActions = listOf(SetVariableAction("ok", "no"))),
            SetVariableAction("after", "should not run"),
        ))))
        env.engine.run(env.routineMap[1]!!, "t", manual = true)
        assertEquals("6", env.vars["n"]); assertEquals("yes", env.vars["ok"]); assertNull(env.vars["after"])
    }

    @Test fun activateModeActionAndModeTriggers() = runTest {
        val m = mode(5, 50, SettingKey.BRIGHTNESS to 10, triggersOn = listOf(WifiTrigger(true, "Home")))
        val env = Env(listOf(Routine(1, "r", actions = listOf(ActivateModeAction(5)))), listOf(m))
        env.engine.run(env.routineMap[1]!!, "t", manual = true)
        assertEquals(10, env.device.values[SettingKey.BRIGHTNESS])
        env.manager.deactivate(5)
        assertEquals(70, env.device.values[SettingKey.BRIGHTNESS])
        env.engine.dispatch(TriggerEvent(EventType.WIFI_CONNECTED, mapOf("ssid" to "Home")))
        assertTrue(env.modeStore.modes[5]!!.active)
    }

    @Test fun nestedRoutineLimitAndSelfCall() = runTest {
        val env = Env(listOf(Routine(1, "self", actions = listOf(RunRoutineAction(1)))))
        val rep = env.engine.run(env.routineMap[1]!!, "t", manual = true)
        assertEquals(StepStatus.FAILED, rep.steps.single().status)
    }

    @Test fun alarmTriggerTargetsOwner() = runTest {
        val env = Env(listOf(Routine(7, "a", triggers = listOf(TimeTrigger(7, 0)), actions = listOf(notify)),
            Routine(8, "b", triggers = listOf(TimeTrigger(7, 0)), actions = listOf(notify))))
        val reps = env.engine.dispatch(TriggerEvent(EventType.ALARM, mapOf("target" to TriggerKeys.routine(8, 0))))
        assertEquals(listOf("b"), reps.map { it.routineName })
    }

    @Test fun nextFireRespectsDays() {
        val fri = LocalDateTime.of(2026, 12, 11, 8, 0)
        assertEquals(LocalDateTime.of(2026, 12, 14, 7, 0), TimeTrigger(7, 0, WEEKDAYS).nextFire(fri))
        assertEquals(LocalDateTime.of(2026, 12, 11, 9, 0), TimeTrigger(9, 0).nextFire(fri))
        assertEquals(LocalDateTime.of(2026, 12, 12, 8, 0), TimeTrigger(8, 0).nextFire(fri))
    }

    @Test fun chainDepthLimitStopsLoops() = runTest {
        val env = Env(listOf(Routine(1, "r", triggers = listOf(ScreenTrigger(true)), actions = listOf(notify))))
        assertTrue(env.engine.dispatch(TriggerEvent(EventType.SCREEN_ON, chainDepth = 99)).isEmpty())
    }
}
