package app.paradox.modesroutines.core.automation

import app.paradox.modesroutines.core.common.*
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime

enum class EventType {
    ALARM, BATTERY_LEVEL, POWER_CONNECTED, POWER_DISCONNECTED, BATTERY_FULL,
    WIFI_CONNECTED, WIFI_DISCONNECTED, BLUETOOTH_CONNECTED, BLUETOOTH_DISCONNECTED,
    SCREEN_ON, SCREEN_OFF, USER_PRESENT, BOOT, HEADSET_CONNECTED, HEADSET_DISCONNECTED,
    NOTIFICATION, MODE_ACTIVATED, MODE_DEACTIVATED, MANUAL,
}

/**
 * An event delivered by a platform listener. [sensitiveText] (notification content) is kept in memory
 * only for keyword matching and is never written to history or logs.
 */
data class TriggerEvent(
    val type: EventType,
    val data: Map<String, String> = emptyMap(),
    val sensitiveText: String? = null,
    val chainDepth: Int = 0,
) {
    fun int(key: String): Int? = data[key]?.toIntOrNull()

    fun describe(): String = when (type) {
        EventType.ALARM -> "Scheduled time reached"
        EventType.BATTERY_LEVEL -> "Battery changed to ${data["level"]}%"
        EventType.WIFI_CONNECTED -> "Connected to Wi-Fi${data["ssid"]?.let { " \"$it\"" } ?: ""}"
        EventType.WIFI_DISCONNECTED -> "Disconnected from Wi-Fi${data["ssid"]?.let { " \"$it\"" } ?: ""}"
        EventType.BLUETOOTH_CONNECTED -> "Bluetooth connected${data["name"]?.let { ": $it" } ?: ""}"
        EventType.BLUETOOTH_DISCONNECTED -> "Bluetooth disconnected${data["name"]?.let { ": $it" } ?: ""}"
        EventType.NOTIFICATION -> "Notification from ${data["package"] ?: "an app"}"
        EventType.MODE_ACTIVATED -> "Mode activated: ${data["modeName"] ?: data["modeId"]}"
        EventType.MODE_DEACTIVATED -> "Mode deactivated: ${data["modeName"] ?: data["modeId"]}"
        else -> type.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}

/** Key identifying which owner (routine or mode) and which trigger slot a scheduled alarm belongs to. */
object TriggerKeys {
    fun routine(routineId: Long, index: Int) = "r:$routineId:$index"
    fun modeOn(modeId: Long, index: Int) = "m:$modeId:a:$index"
    fun modeOff(modeId: Long, index: Int) = "m:$modeId:d:$index"
    fun autoOff(modeId: Long) = "auto:$modeId"
}

fun Trigger.matches(e: TriggerEvent, ownerKey: String): Boolean = when (this) {
    is TimeTrigger, is DateTimeTrigger, is IntervalTrigger -> e.type == EventType.ALARM && e.data["target"] == ownerKey
    is BatteryLevelTrigger -> {
        val level = e.int("level"); val prev = e.int("previous")
        e.type == EventType.BATTERY_LEVEL && level != null && prev != null &&
            if (below) prev >= percent && level < percent else prev < percent && level >= percent
    }
    is PowerTrigger -> e.type == if (connected) EventType.POWER_CONNECTED else EventType.POWER_DISCONNECTED
    BatteryFullTrigger -> e.type == EventType.BATTERY_FULL
    is WifiTrigger -> e.type == (if (connected) EventType.WIFI_CONNECTED else EventType.WIFI_DISCONNECTED) &&
        (ssid.isNullOrBlank() || e.data["ssid"].equals(ssid.trim(), ignoreCase = true))
    is BluetoothTrigger -> e.type == (if (connected) EventType.BLUETOOTH_CONNECTED else EventType.BLUETOOTH_DISCONNECTED) &&
        (deviceName.isNullOrBlank() || e.data["name"]?.contains(deviceName.trim(), ignoreCase = true) == true)
    is ScreenTrigger -> e.type == if (on) EventType.SCREEN_ON else EventType.SCREEN_OFF
    UnlockTrigger -> e.type == EventType.USER_PRESENT
    BootTrigger -> e.type == EventType.BOOT
    is HeadsetTrigger -> e.type == if (connected) EventType.HEADSET_CONNECTED else EventType.HEADSET_DISCONNECTED
    is NotificationTrigger -> e.type == EventType.NOTIFICATION &&
        (packageName.isNullOrBlank() || e.data["package"] == packageName.trim()) &&
        (keyword.isNullOrBlank() || e.sensitiveText?.contains(keyword.trim(), ignoreCase = true) == true)
    is ModeChangeTrigger -> e.type == (if (activated) EventType.MODE_ACTIVATED else EventType.MODE_DEACTIVATED) &&
        e.data["modeId"] == modeId.toString()
}

/** How a trigger is detected on Android; used for registration and for the battery/engine screen. */
enum class TriggerMechanism(val label: String) {
    ALARM("AlarmManager (scheduled)"),
    LISTENER_SERVICE("Event listener service (dynamic receivers)"),
    MANIFEST_BROADCAST("System broadcast (no service needed)"),
    NOTIFICATION_LISTENER("Notification listener"),
    INTERNAL("Inside the app"),
}

fun Trigger.mechanism(): TriggerMechanism = when (this) {
    is TimeTrigger, is DateTimeTrigger, is IntervalTrigger -> TriggerMechanism.ALARM
    is BatteryLevelTrigger, is PowerTrigger, BatteryFullTrigger, is WifiTrigger, is ScreenTrigger,
    UnlockTrigger, is HeadsetTrigger -> TriggerMechanism.LISTENER_SERVICE
    is BluetoothTrigger, BootTrigger -> TriggerMechanism.MANIFEST_BROADCAST
    is NotificationTrigger -> TriggerMechanism.NOTIFICATION_LISTENER
    is ModeChangeTrigger -> TriggerMechanism.INTERNAL
}

private fun dayBit(d: DayOfWeek) = 1 shl (d.value - 1)

fun daysMatch(mask: Int, d: DayOfWeek) = mask == 0 || (mask and dayBit(d)) != 0

/** Next local time a [TimeTrigger] fires strictly after [from]. */
fun TimeTrigger.nextFire(from: LocalDateTime): LocalDateTime {
    val time = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
    var candidate = from.toLocalDate().atTime(time)
    if (!candidate.isAfter(from)) candidate = candidate.plusDays(1)
    repeat(8) {
        if (daysMatch(days, candidate.dayOfWeek)) return candidate
        candidate = candidate.plusDays(1)
    }
    return candidate
}

const val WEEKDAYS = 0b0011111
const val WEEKENDS = 0b1100000

fun formatDays(mask: Int): String = when (mask) {
    0, 0b1111111 -> "every day"
    WEEKDAYS -> "weekdays"
    WEEKENDS -> "weekends"
    else -> DayOfWeek.entries.filter { mask and dayBit(it) != 0 }
        .joinToString(", ") { it.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }
}

fun formatMinutes(m: Int): String = "%02d:%02d".format((m / 60) % 24, m % 60)
