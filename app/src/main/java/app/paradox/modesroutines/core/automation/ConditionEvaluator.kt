package app.paradox.modesroutines.core.automation

import app.paradox.modesroutines.core.common.*
import java.time.LocalDateTime

/** Read-only view of device state used by conditions. Implementations should compute values lazily. */
interface ConditionContext {
    val now: LocalDateTime
    val batteryPercent: Int
    val isCharging: Boolean
    val wifiConnected: Boolean
    val wifiSsid: String?
    val cellularConnected: Boolean
    val headphonesConnected: Boolean
    val connectedBluetooth: Set<String>
    val activeModeIds: Set<Long>
    fun variable(name: String): String?
}

object ConditionEvaluator {

    fun evaluate(c: Condition, ctx: ConditionContext): Boolean = evaluate(c, ctx, null)

    /** Evaluates and records a line per leaf condition for diagnostics. */
    fun evaluateWithTrace(c: Condition, ctx: ConditionContext, n: NameLookup = NameLookup.Ids): Pair<Boolean, List<String>> {
        val trace = mutableListOf<String>()
        val result = evaluate(c, ctx, Tracer(trace, n))
        return result to trace
    }

    private class Tracer(val lines: MutableList<String>, val n: NameLookup)

    private fun evaluate(c: Condition, ctx: ConditionContext, t: Tracer?): Boolean {
        if (c is ConditionGroup) {
            val result = when {
                c.children.isEmpty() -> true
                c.op == LogicOp.AND -> c.children.all { evaluate(it, ctx, t) }
                else -> c.children.any { evaluate(it, ctx, t) }
            }
            return if (c.negate) !result else result
        }
        val r = leaf(c, ctx)
        t?.lines?.add("${if (r) "✓" else "✗"} ${c.describe(t.n)}")
        return r
    }

    private fun leaf(c: Condition, ctx: ConditionContext): Boolean = when (c) {
        is ConditionGroup -> error("handled above")
        is BatteryCondition -> compareNumbers(ctx.batteryPercent.toDouble(), c.op, c.percent.toDouble())
        is TimeRangeCondition -> inTimeRange(ctx.now.hour * 60 + ctx.now.minute, c.startMinute, c.endMinute)
        is DaysCondition -> daysMatch(c.days, ctx.now.dayOfWeek)
        is ChargingCondition -> ctx.isCharging == c.charging
        is WifiCondition -> {
            val match = ctx.wifiConnected && (c.ssid.isNullOrBlank() || ctx.wifiSsid.equals(c.ssid.trim(), ignoreCase = true))
            if (c.connected) match else !match
        }
        is BluetoothCondition -> {
            val match = if (c.deviceName.isNullOrBlank()) ctx.connectedBluetooth.isNotEmpty()
            else ctx.connectedBluetooth.any { it.contains(c.deviceName.trim(), ignoreCase = true) }
            if (c.connected) match else !match
        }
        is HeadphonesCondition -> ctx.headphonesConnected == c.connected
        is MobileDataCondition -> ctx.cellularConnected == c.connected
        is ModeCondition -> (c.modeId in ctx.activeModeIds) == c.active
        is VariableCondition -> {
            val v = ctx.variable(c.name)
            val a = v?.toDoubleOrNull(); val b = c.value.toDoubleOrNull()
            if (a != null && b != null) compareNumbers(a, c.op, b)
            else when (c.op) {
                Compare.EQUAL -> v == c.value
                Compare.NOT_EQUAL -> v != c.value
                Compare.LESS -> v != null && v < c.value
                Compare.GREATER -> v != null && v > c.value
            }
        }
    }

    fun inTimeRange(minute: Int, start: Int, end: Int): Boolean = when {
        start == end -> true
        start < end -> minute in start until end
        else -> minute >= start || minute < end
    }

    private fun compareNumbers(a: Double, op: Compare, b: Double) = when (op) {
        Compare.LESS -> a < b
        Compare.GREATER -> a > b
        Compare.EQUAL -> a == b
        Compare.NOT_EQUAL -> a != b
    }
}
