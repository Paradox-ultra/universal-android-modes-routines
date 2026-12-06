package app.paradox.modesroutines.core.common

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Shared JSON configuration for persisted automation definitions and import/export. */
val AutomationJson: Json = Json {
    classDiscriminator = "type"
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = false
}

val PrettyJson: Json = Json(AutomationJson) { prettyPrint = true }

/** Device settings a mode or action can change. Values are normalised integers (see [format]). */
@Serializable
enum class SettingKey(val label: String, val min: Int, val max: Int, val step: Int = 1) {
    BRIGHTNESS("Brightness", 0, 100),
    AUTO_BRIGHTNESS("Adaptive brightness", 0, 1),
    SCREEN_TIMEOUT("Screen timeout", 15, 1800, 15),
    MEDIA_VOLUME("Media volume", 0, 100),
    RING_VOLUME("Ring volume", 0, 100),
    NOTIFICATION_VOLUME("Notification volume", 0, 100),
    ALARM_VOLUME("Alarm volume", 0, 100),
    RINGER_MODE("Ringer mode", 0, 2),
    DND("Do Not Disturb", 0, 3);

    val isChoice: Boolean get() = this == AUTO_BRIGHTNESS || this == RINGER_MODE || this == DND

    fun choices(): List<Pair<Int, String>> = when (this) {
        AUTO_BRIGHTNESS -> listOf(0 to "Off", 1 to "On")
        RINGER_MODE -> listOf(2 to "Normal", 1 to "Vibrate", 0 to "Silent")
        DND -> listOf(0 to "Off", 1 to "Priority only", 3 to "Alarms only", 2 to "Total silence")
        else -> emptyList()
    }

    fun format(v: Int): String = when (this) {
        AUTO_BRIGHTNESS, RINGER_MODE, DND -> choices().firstOrNull { it.first == v }?.second ?: v.toString()
        SCREEN_TIMEOUT -> if (v >= 60) "${v / 60} min${if (v % 60 != 0) " ${v % 60} s" else ""}" else "$v s"
        else -> "$v%"
    }

    fun defaultValue(): Int = when (this) {
        AUTO_BRIGHTNESS -> 0
        RINGER_MODE -> 1
        DND -> 1
        SCREEN_TIMEOUT -> 60
        else -> 50
    }
}

@Serializable
data class ModeConfig(
    val settings: Map<SettingKey, Int> = emptyMap(),
    val launchPackage: String? = null,
    val showNotification: Boolean = true,
    val autoDeactivateMinutes: Int? = null,
    val activationTriggers: List<Trigger> = emptyList(),
    val deactivationTriggers: List<Trigger> = emptyList(),
)

data class ModeDef(
    val id: Long,
    val name: String,
    val description: String,
    val icon: String,
    val color: Long,
    val priority: Int,
    val enabled: Boolean,
    val config: ModeConfig,
    val active: Boolean,
    val activatedAt: Long?,
)

// ---------------------------------------------------------------- Triggers (WHEN)

@Serializable
sealed class Trigger

/** days: bitmask, bit0 = Monday … bit6 = Sunday; 0 means every day. */
@Serializable @SerialName("time")
data class TimeTrigger(val hour: Int, val minute: Int, val days: Int = 0) : Trigger()

@Serializable @SerialName("date_time")
data class DateTimeTrigger(val epochMillis: Long) : Trigger()

@Serializable @SerialName("interval")
data class IntervalTrigger(val minutes: Int) : Trigger()

@Serializable @SerialName("battery_level")
data class BatteryLevelTrigger(val percent: Int, val below: Boolean) : Trigger()

@Serializable @SerialName("power")
data class PowerTrigger(val connected: Boolean) : Trigger()

@Serializable @SerialName("battery_full")
data object BatteryFullTrigger : Trigger()

@Serializable @SerialName("wifi")
data class WifiTrigger(val connected: Boolean, val ssid: String? = null) : Trigger()

@Serializable @SerialName("bluetooth")
data class BluetoothTrigger(val connected: Boolean, val deviceName: String? = null) : Trigger()

@Serializable @SerialName("screen")
data class ScreenTrigger(val on: Boolean) : Trigger()

@Serializable @SerialName("unlock")
data object UnlockTrigger : Trigger()

@Serializable @SerialName("boot")
data object BootTrigger : Trigger()

@Serializable @SerialName("headset")
data class HeadsetTrigger(val connected: Boolean) : Trigger()

@Serializable @SerialName("notification")
data class NotificationTrigger(val packageName: String? = null, val keyword: String? = null) : Trigger()

@Serializable @SerialName("mode_change")
data class ModeChangeTrigger(val modeId: Long, val activated: Boolean) : Trigger()

// ---------------------------------------------------------------- Conditions (IF)

@Serializable
enum class LogicOp { AND, OR }

@Serializable
enum class Compare(val symbol: String) { LESS("<"), GREATER(">"), EQUAL("="), NOT_EQUAL("≠") }

@Serializable
sealed class Condition

@Serializable @SerialName("group")
data class ConditionGroup(
    val op: LogicOp = LogicOp.AND,
    val negate: Boolean = false,
    val children: List<Condition> = emptyList(),
) : Condition()

@Serializable @SerialName("battery")
data class BatteryCondition(val op: Compare, val percent: Int) : Condition()

/** Minutes after midnight. If start > end the range wraps past midnight. */
@Serializable @SerialName("time_range")
data class TimeRangeCondition(val startMinute: Int, val endMinute: Int) : Condition()

@Serializable @SerialName("days")
data class DaysCondition(val days: Int) : Condition()

@Serializable @SerialName("charging")
data class ChargingCondition(val charging: Boolean) : Condition()

@Serializable @SerialName("wifi")
data class WifiCondition(val connected: Boolean, val ssid: String? = null) : Condition()

@Serializable @SerialName("bluetooth")
data class BluetoothCondition(val connected: Boolean, val deviceName: String? = null) : Condition()

@Serializable @SerialName("headphones")
data class HeadphonesCondition(val connected: Boolean) : Condition()

@Serializable @SerialName("mobile_data")
data class MobileDataCondition(val connected: Boolean) : Condition()

@Serializable @SerialName("mode")
data class ModeCondition(val modeId: Long, val active: Boolean) : Condition()

@Serializable @SerialName("variable")
data class VariableCondition(val name: String, val op: Compare, val value: String) : Condition()

// ---------------------------------------------------------------- Actions (THEN / ELSE)

@Serializable
enum class SettingsPanel(val label: String) {
    WIFI("Wi-Fi"), BLUETOOTH("Bluetooth"), INTERNET("Internet / mobile data"), AIRPLANE("Airplane mode"),
    SOUND("Sound"), VOLUME("Volume panel"), DISPLAY("Display"), BATTERY("Battery saver"),
    LOCATION("Location"), ACCESSIBILITY("Accessibility"), NFC("NFC"), APPS("Apps"),
}

@Serializable
enum class MathOp(val symbol: String) { ADD("+"), SUBTRACT("−"), MULTIPLY("×"), DIVIDE("÷") }

@Serializable
enum class HttpMethod { GET, POST }

@Serializable
sealed class Action

@Serializable @SerialName("set_setting")
data class SetSettingAction(val key: SettingKey, val value: Int) : Action()

@Serializable @SerialName("launch_app")
data class LaunchAppAction(val packageName: String, val label: String? = null) : Action()

@Serializable @SerialName("open_url")
data class OpenUrlAction(val url: String) : Action()

@Serializable @SerialName("open_settings")
data class OpenSettingsAction(val panel: SettingsPanel) : Action()

@Serializable @SerialName("navigate")
data class NavigateAction(val destination: String) : Action()

@Serializable @SerialName("notify")
data class NotifyAction(val title: String, val text: String) : Action()

@Serializable @SerialName("start_timer")
data class StartTimerAction(val seconds: Int, val label: String = "") : Action()

@Serializable @SerialName("activate_mode")
data class ActivateModeAction(val modeId: Long) : Action()

@Serializable @SerialName("deactivate_mode")
data class DeactivateModeAction(val modeId: Long) : Action()

@Serializable @SerialName("toggle_mode")
data class ToggleModeAction(val modeId: Long) : Action()

@Serializable @SerialName("wait")
data class WaitAction(val seconds: Int) : Action()

@Serializable @SerialName("set_variable")
data class SetVariableAction(
    val name: String,
    val value: String,
    /** Secret values are Keystore-encrypted, masked in history and stripped from exports. */
    val secret: Boolean = false,
) : Action()

@Serializable @SerialName("math")
data class MathAction(val name: String, val op: MathOp, val operand: Double) : Action()

@Serializable @SerialName("http")
data class HttpAction(
    val method: HttpMethod = HttpMethod.GET,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val timeoutSeconds: Int = 15,
    /** Permit RFC 1918 / ULA destinations (e.g. a home-automation hub). Loopback/link-local are never allowed. */
    val allowLocalNetwork: Boolean = false,
    /** Store the (truncated) response body in {http_body}. Off by default to avoid keeping sensitive data. */
    val saveResponse: Boolean = false,
) : Action()

@Serializable @SerialName("run_routine")
data class RunRoutineAction(val routineId: Long) : Action()

@Serializable @SerialName("stop_routine")
data object StopRoutineAction : Action()

@Serializable @SerialName("branch")
data class BranchAction(
    val condition: Condition,
    val thenActions: List<Action> = emptyList(),
    val elseActions: List<Action> = emptyList(),
) : Action()

@Serializable @SerialName("repeat")
data class RepeatAction(val times: Int, val actions: List<Action> = emptyList()) : Action()

// ---------------------------------------------------------------- Routine

data class Routine(
    val id: Long = 0,
    val name: String,
    val description: String = "",
    val enabled: Boolean = true,
    val triggers: List<Trigger> = emptyList(),
    val condition: ConditionGroup = ConditionGroup(),
    val actions: List<Action> = emptyList(),
    val elseActions: List<Action> = emptyList(),
    val cooldownSeconds: Int = 0,
    val priority: Int = 0,
    val stopOnFailure: Boolean = false,
    val lastRunAt: Long? = null,
)

/** Portable exchange format. Mode references carry names so they can be re-linked on import. */
@Serializable
data class RoutineExport(
    val formatVersion: Int = 1,
    val name: String,
    val description: String = "",
    val category: String = "",
    val triggers: List<Trigger> = emptyList(),
    val condition: ConditionGroup = ConditionGroup(),
    val actions: List<Action> = emptyList(),
    val elseActions: List<Action> = emptyList(),
    val cooldownSeconds: Int = 0,
    val modeNames: Map<Long, String> = emptyMap(),
)

fun Routine.toExport(modeNames: Map<Long, String> = emptyMap(), category: String = "") = RoutineExport(
    name = name, description = description, category = category, triggers = triggers, condition = condition,
    actions = actions, elseActions = elseActions, cooldownSeconds = cooldownSeconds, modeNames = modeNames,
)

fun RoutineExport.toRoutine() = Routine(
    name = name, description = description, enabled = false, triggers = triggers, condition = condition,
    actions = actions, elseActions = elseActions, cooldownSeconds = cooldownSeconds,
)

// ---------------------------------------------------------------- Results

sealed class ActionResult {
    data class Success(val message: String) : ActionResult()
    data class Failure(
        val reason: String,
        val suggestedFix: String? = null,
        val permission: AppPermission? = null,
        val transient: Boolean = false,
    ) : ActionResult()
    data class Skipped(val reason: String) : ActionResult()
}

/** Special access and runtime permissions the app may ask for, each only when a feature needs it. */
enum class AppPermission(
    val title: String,
    val why: String,
    val feature: String,
    val dataAccessed: String,
    val howToRevoke: String,
) {
    POST_NOTIFICATIONS(
        "Notifications", "Show mode status, routine results and failure alerts.",
        "Notify action, active-mode notification, failure alerts", "None; only posts notifications.",
        "Settings › Apps › Modes & Routines › Notifications.",
    ),
    WRITE_SETTINGS(
        "Modify system settings", "Change brightness, adaptive brightness and screen timeout.",
        "Brightness / screen timeout actions and modes", "Writes display settings; reads their current values to restore them.",
        "Settings › Apps › Special app access › Modify system settings.",
    ),
    NOTIFICATION_POLICY(
        "Do Not Disturb access", "Turn Do Not Disturb on/off and switch to silent ringer mode.",
        "DND and ringer-mode actions and modes", "Reads and sets the interruption filter.",
        "Settings › Apps › Special app access › Do Not Disturb.",
    ),
    NOTIFICATION_LISTENER(
        "Notification access", "Start routines when a notification arrives.",
        "Notification trigger", "Notification package and text are matched in memory only and never stored or uploaded.",
        "Settings › Apps › Special app access › Notification access.",
    ),
    EXACT_ALARMS(
        "Alarms & reminders", "Run time-based routines at the exact minute.",
        "Time and date triggers", "None. Without it, time triggers may run a few minutes late.",
        "Settings › Apps › Special app access › Alarms & reminders.",
    ),
    FINE_LOCATION(
        "Location", "Android only reveals the Wi-Fi network name (SSID) to apps with location access.",
        "Wi-Fi network name triggers and conditions", "Current Wi-Fi SSID. No GPS position is requested or stored.",
        "Settings › Apps › Modes & Routines › Permissions › Location.",
    ),
    BACKGROUND_LOCATION(
        "Location all the time", "Needed to read the Wi-Fi name while the app is in the background.",
        "Wi-Fi name triggers while the app is closed", "Current Wi-Fi SSID only.",
        "Settings › Apps › Modes & Routines › Permissions › Location.",
    ),
    BLUETOOTH_CONNECT(
        "Nearby devices", "Detect which Bluetooth device connected.",
        "Bluetooth triggers and conditions", "Names of connected Bluetooth devices.",
        "Settings › Apps › Modes & Routines › Permissions › Nearby devices.",
    ),
    BATTERY_UNRESTRICTED(
        "Unrestricted battery use", "Some manufacturers stop background apps aggressively; this keeps triggers reliable.",
        "Background reliability of all triggers", "None.",
        "Settings › Apps › Modes & Routines › Battery.",
    ),
}
