package app.paradox.modesroutines

import app.paradox.modesroutines.core.automation.*
import app.paradox.modesroutines.core.common.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class ConditionEvaluatorTest {
    private fun eval(c: Condition, ctx: FakeContext = FakeContext()) = ConditionEvaluator.evaluate(c, ctx)

    @Test fun emptyGroupIsTrue() {
        assertTrue(eval(ConditionGroup(LogicOp.AND)))
        assertTrue(eval(ConditionGroup(LogicOp.OR)))
        assertFalse(eval(ConditionGroup(negate = true)))
    }

    @Test fun specExampleLowBatteryNightNotCharging() {
        val c = ConditionGroup(LogicOp.AND, children = listOf(
            BatteryCondition(Compare.LESS, 30), TimeRangeCondition(22 * 60, 7 * 60), ChargingCondition(false)))
        val night = LocalDateTime.of(2026, 12, 7, 23, 30)
        assertTrue(eval(c, FakeContext(now = night, batteryPercent = 20)))
        assertFalse(eval(c, FakeContext(now = night, batteryPercent = 40)))
        assertFalse(eval(c, FakeContext(now = night, batteryPercent = 20, isCharging = true)))
        assertFalse(eval(c, FakeContext(now = LocalDateTime.of(2026, 12, 7, 12, 0), batteryPercent = 20)))
    }

    @Test fun orAndNotAndNesting() {
        val inner = ConditionGroup(LogicOp.OR, children = listOf(HeadphonesCondition(true), BluetoothCondition(true, "car")))
        val c = ConditionGroup(LogicOp.AND, children = listOf(inner, ConditionGroup(negate = true, children = listOf(ChargingCondition(true)))))
        assertFalse(eval(c))
        assertTrue(eval(c, FakeContext(headphonesConnected = true)))
        assertTrue(eval(c, FakeContext(connectedBluetooth = setOf("My Car Kit"))))
        assertFalse(eval(c, FakeContext(headphonesConnected = true, isCharging = true)))
    }

    @Test fun timeRangeWrapsMidnight() {
        assertTrue(ConditionEvaluator.inTimeRange(23 * 60, 22 * 60, 7 * 60))
        assertTrue(ConditionEvaluator.inTimeRange(6 * 60 + 59, 22 * 60, 7 * 60))
        assertFalse(ConditionEvaluator.inTimeRange(7 * 60, 22 * 60, 7 * 60))
        assertTrue(ConditionEvaluator.inTimeRange(8 * 60, 8 * 60, 17 * 60))
        assertFalse(ConditionEvaluator.inTimeRange(17 * 60, 8 * 60, 17 * 60))
    }

    @Test fun daysOfWeek() {
        val monday = FakeContext(now = LocalDateTime.of(2026, 12, 7, 9, 0))
        val sunday = FakeContext(now = LocalDateTime.of(2026, 12, 13, 9, 0))
        assertTrue(eval(DaysCondition(WEEKDAYS), monday)); assertFalse(eval(DaysCondition(WEEKDAYS), sunday))
        assertTrue(eval(DaysCondition(WEEKENDS), sunday)); assertTrue(eval(DaysCondition(0), sunday))
    }

    @Test fun wifiSsidCaseInsensitiveAndNegation() {
        val ctx = FakeContext(wifiConnected = true, wifiSsid = "College-WiFi")
        assertTrue(eval(WifiCondition(true, "college-wifi"), ctx))
        assertFalse(eval(WifiCondition(true, "Home"), ctx))
        assertTrue(eval(WifiCondition(false, "Home"), ctx))
        assertTrue(eval(WifiCondition(true), ctx))
    }

    @Test fun variablesNumericAndText() {
        val ctx = FakeContext(vars = mutableMapOf("n" to "10", "s" to "abc"))
        assertTrue(eval(VariableCondition("n", Compare.GREATER, "9"), ctx))
        assertFalse(eval(VariableCondition("n", Compare.LESS, "9"), ctx))
        assertTrue(eval(VariableCondition("s", Compare.EQUAL, "abc"), ctx))
        assertTrue(eval(VariableCondition("missing", Compare.NOT_EQUAL, "x"), ctx))
    }

    @Test fun modeCondition() {
        assertTrue(eval(ModeCondition(3, true), FakeContext(activeModeIds = setOf(3))))
        assertTrue(eval(ModeCondition(3, false), FakeContext()))
    }

    @Test fun traceListsLeaves() {
        val (ok, trace) = ConditionEvaluator.evaluateWithTrace(
            ConditionGroup(children = listOf(ChargingCondition(true), BatteryCondition(Compare.GREATER, 10))), FakeContext())
        assertFalse(ok)
        assertEquals(1, trace.size) // AND short-circuits after the first false
        assertTrue(trace[0].startsWith("✗"))
    }
}
