package app.paradox.modesroutines.core.automation

import app.paradox.modesroutines.core.common.*
import java.text.DateFormat
import java.util.Date

/** Resolves ids to display names for human-readable descriptions. */
interface NameLookup {
    fun modeName(id: Long): String
    fun routineName(id: Long): String

    companion object {
        val Ids = object : NameLookup {
            override fun modeName(id: Long) = "mode #$id"
            override fun routineName(id: Long) = "routine #$id"
        }
    }
}

fun Trigger.describe(n: NameLookup = NameLookup.Ids): String = when (this) {
    is TimeTrigger -> "At ${formatMinutes(hour * 60 + minute)}, ${formatDays(days)}"
    is DateTimeTrigger -> "On ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMillis))}"
    is IntervalTrigger -> "Every $minutes min"
    is BatteryLevelTrigger -> "Battery ${if (below) "drops below" else "reaches"} $percent%"
    is PowerTrigger -> if (connected) "Charger connected" else "Charger disconnected"
    BatteryFullTrigger -> "Battery fully charged"
    is WifiTrigger -> (if (connected) "Connected to " else "Disconnected from ") +
        (if (ssid.isNullOrBlank()) "any Wi-Fi" else "Wi-Fi \"$ssid\"")
    is BluetoothTrigger -> (if (connected) "Bluetooth connected" else "Bluetooth disconnected") +
        (if (deviceName.isNullOrBlank()) "" else ": $deviceName")
    is ScreenTrigger -> if (on) "Screen turns on" else "Screen turns off"
    UnlockTrigger -> "Device unlocked"
    BootTrigger -> "Device starts"
    is HeadsetTrigger -> if (connected) "Wired headset connected" else "Wired headset disconnected"
    is NotificationTrigger -> buildString {
        append("Notification")
        if (!packageName.isNullOrBlank()) append(" from $packageName")
        if (!keyword.isNullOrBlank()) append(" containing \"$keyword\"")
    }
    is ModeChangeTrigger -> "${n.modeName(modeId)} ${if (activated) "activated" else "deactivated"}"
}

fun Condition.describe(n: NameLookup = NameLookup.Ids): String = when (this) {
    is ConditionGroup -> {
        val inner = if (children.isEmpty()) "always" else children.mapIndexed { i, c ->
            if (c is ConditionGroup) "(${c.describe(n)})" else if (i == 0) c.describe(n) else c.describe(n).lowerFirst()
        }.joinToString(" ${op.name.lowercase()} ")
        if (negate) "not ($inner)" else inner
    }
    is BatteryCondition -> "Battery ${op.symbol} $percent%"
    is TimeRangeCondition -> "Time between ${formatMinutes(startMinute)} and ${formatMinutes(endMinute)}"
    is DaysCondition -> "Day is ${formatDays(days)}"
    is ChargingCondition -> if (charging) "Phone is charging" else "Phone is not charging"
    is WifiCondition -> (if (connected) "Connected to " else "Not connected to ") +
        (if (ssid.isNullOrBlank()) "Wi-Fi" else "\"$ssid\"")
    is BluetoothCondition -> (if (connected) "Bluetooth connected" else "No Bluetooth connected") +
        (if (deviceName.isNullOrBlank()) "" else ": $deviceName")
    is HeadphonesCondition -> if (connected) "Headphones connected" else "Headphones not connected"
    is MobileDataCondition -> if (connected) "On mobile data" else "Not on mobile data"
    is ModeCondition -> "${n.modeName(modeId)} is ${if (active) "active" else "not active"}"
    is VariableCondition -> "{$name} ${op.symbol} $value"
}

fun Action.describe(n: NameLookup = NameLookup.Ids): String = when (this) {
    is SetSettingAction -> "Set ${key.label.lowercase()} to ${key.format(value)}"
    is LaunchAppAction -> "Open ${label ?: packageName}"
    is OpenUrlAction -> "Open $url"
    is OpenSettingsAction -> "Open ${panel.label} settings"
    is NavigateAction -> "Navigate to $destination"
    is NotifyAction -> "Notify: $title"
    is StartTimerAction -> "Start ${seconds / 60} min timer${if (label.isNotBlank()) " ($label)" else ""}"
    is ActivateModeAction -> "Activate ${n.modeName(modeId)}"
    is DeactivateModeAction -> "Deactivate ${n.modeName(modeId)}"
    is ToggleModeAction -> "Toggle ${n.modeName(modeId)}"
    is WaitAction -> "Wait ${if (seconds >= 60) "${seconds / 60} min" + (if (seconds % 60 > 0) " ${seconds % 60} s" else "") else "$seconds s"}"
    is SetVariableAction -> if (secret) "Set secret {$name}" else "Set {$name} = $value"
    is MathAction -> "{$name} ${op.symbol}= ${operand.toString().removeSuffix(".0")}"
    is HttpAction -> "HTTP ${method.name} $url"
    is RunRoutineAction -> "Run ${n.routineName(routineId)}"
    StopRoutineAction -> "Stop this routine"
    is BranchAction -> "If ${condition.describe(n)} → ${thenActions.size} / else ${elseActions.size} actions"
    is RepeatAction -> "Repeat $times× (${actions.size} actions)"
}

private fun String.lowerFirst() = if (length > 1 && this[1].isUpperCase()) this else replaceFirstChar { it.lowercase() }

/** One readable sentence: "When charger connected, set brightness to 60%". */
fun Routine.summary(n: NameLookup = NameLookup.Ids): String {
    val whenText = if (triggers.isEmpty()) "When you run it" else triggers.joinToString(" or ") { it.describe(n).lowerFirst() }.let {
        if (triggers.first() is TimeTrigger || triggers.first() is DateTimeTrigger || triggers.first() is IntervalTrigger) it.replaceFirstChar(Char::uppercase) else "When $it"
    }
    fun list(a: List<Action>) = if (a.isEmpty()) "do nothing" else a.joinToString(", ") { it.describe(n).lowerFirst() }
    return buildString {
        append(whenText)
        if (condition.children.isNotEmpty()) append(", if ${condition.describe(n).lowerFirst()}")
        append(": ${list(actions)}")
        if (elseActions.isNotEmpty()) append(". Otherwise: ${list(elseActions)}")
    }
}

// ---------------------------------------------------------------- Permission requirements

fun Trigger.requiredPermissions(): Set<AppPermission> = when (this) {
    is TimeTrigger, is DateTimeTrigger -> setOf(AppPermission.EXACT_ALARMS)
    is WifiTrigger -> if (ssid.isNullOrBlank()) emptySet() else setOf(AppPermission.FINE_LOCATION, AppPermission.BACKGROUND_LOCATION)
    is BluetoothTrigger -> setOf(AppPermission.BLUETOOTH_CONNECT)
    is NotificationTrigger -> setOf(AppPermission.NOTIFICATION_LISTENER)
    is BatteryLevelTrigger, is PowerTrigger, BatteryFullTrigger, is ScreenTrigger, UnlockTrigger, is HeadsetTrigger ->
        setOf(AppPermission.POST_NOTIFICATIONS) // listener service must show its notification
    else -> emptySet()
}

fun Condition.requiredPermissions(): Set<AppPermission> = when (this) {
    is ConditionGroup -> children.flatMap { it.requiredPermissions() }.toSet()
    is WifiCondition -> if (ssid.isNullOrBlank()) emptySet() else setOf(AppPermission.FINE_LOCATION)
    is BluetoothCondition -> setOf(AppPermission.BLUETOOTH_CONNECT)
    else -> emptySet()
}

fun SettingKey.requiredPermissions(): Set<AppPermission> = when (this) {
    SettingKey.BRIGHTNESS, SettingKey.AUTO_BRIGHTNESS, SettingKey.SCREEN_TIMEOUT -> setOf(AppPermission.WRITE_SETTINGS)
    SettingKey.DND, SettingKey.RINGER_MODE -> setOf(AppPermission.NOTIFICATION_POLICY)
    else -> emptySet()
}

fun Action.requiredPermissions(): Set<AppPermission> = when (this) {
    is SetSettingAction -> key.requiredPermissions()
    is NotifyAction -> setOf(AppPermission.POST_NOTIFICATIONS)
    is BranchAction -> condition.requiredPermissions() + (thenActions + elseActions).flatMap { it.requiredPermissions() }
    is RepeatAction -> actions.flatMap { it.requiredPermissions() }.toSet()
    else -> emptySet()
}

fun Routine.requiredPermissions(): Set<AppPermission> =
    triggers.flatMap { it.requiredPermissions() }.toSet() + condition.requiredPermissions() +
        (actions + elseActions).flatMap { it.requiredPermissions() }

fun ModeConfig.requiredPermissions(): Set<AppPermission> =
    settings.keys.flatMap { it.requiredPermissions() }.toSet() +
        (activationTriggers + deactivationTriggers).flatMap { it.requiredPermissions() } +
        (if (showNotification) setOf(AppPermission.POST_NOTIFICATIONS) else emptySet())

/** Flattens nested branch/repeat actions, e.g. for import review. */
fun List<Action>.flattenActions(): List<Action> = flatMap { a ->
    when (a) {
        is BranchAction -> listOf(a) + (a.thenActions + a.elseActions).flattenActions()
        is RepeatAction -> listOf(a) + a.actions.flattenActions()
        else -> listOf(a)
    }
}
