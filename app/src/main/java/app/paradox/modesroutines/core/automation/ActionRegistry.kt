package app.paradox.modesroutines.core.automation

import app.paradox.modesroutines.core.common.*

enum class ActionCategory(val label: String) {
    DEVICE("Device control"), APPS("Apps & links"), SYSTEM("System settings"),
    AUTOMATION("Automation"), ADVANCED("Advanced"),
}

enum class CapabilityStatus(val label: String) {
    SUPPORTED("Supported"),
    SUPPORTED_WITH_PERMISSION("Supported with permission"),
    SUPPORTED_SHIZUKU("Supported through Shizuku"),
    SUPPORTED_ROOT("Supported with root"),
    RESTRICTED("Restricted by Android"),
    UNSUPPORTED("Unsupported on this device"),
    NOT_VERIFIED("Compatibility not verified"),
}

/**
 * Registry entry describing an action type. Execution lives in the ActionPerformer; this
 * metadata drives the builder UI, permission checks and the compatibility screen.
 */
data class ActionDescriptor(
    val id: String,
    val displayName: String,
    val category: ActionCategory,
    val description: String,
    val permissions: Set<AppPermission> = emptySet(),
    val minSdk: Int = 29,
    val oemNotes: String = "",
    val rollback: String = "None",
    val template: () -> Action,
)

/** Features users commonly expect that ordinary apps cannot perform; shown honestly with alternatives. */
data class RestrictedFeature(val name: String, val reason: String, val alternative: String, val panel: SettingsPanel? = null)

object ActionRegistry {

    val all: List<ActionDescriptor> = listOf(
        ActionDescriptor("set_brightness", "Set brightness", ActionCategory.DEVICE,
            "Sets screen brightness (disables adaptive brightness first if needed).",
            setOf(AppPermission.WRITE_SETTINGS),
            oemNotes = "Brightness curves differ by OEM; the percentage is mapped onto the device's maximum.",
            rollback = "Restored by modes when deactivated") { SetSettingAction(SettingKey.BRIGHTNESS, 40) },
        ActionDescriptor("set_auto_brightness", "Adaptive brightness", ActionCategory.DEVICE,
            "Turns adaptive brightness on or off.", setOf(AppPermission.WRITE_SETTINGS),
            rollback = "Restored by modes") { SetSettingAction(SettingKey.AUTO_BRIGHTNESS, 1) },
        ActionDescriptor("set_timeout", "Screen timeout", ActionCategory.DEVICE,
            "Sets the screen-off timeout.", setOf(AppPermission.WRITE_SETTINGS),
            oemNotes = "Some OEM skins only offer fixed timeout steps in their own UI but accept any value.",
            rollback = "Restored by modes") { SetSettingAction(SettingKey.SCREEN_TIMEOUT, 60) },
        ActionDescriptor("set_media_volume", "Media volume", ActionCategory.DEVICE,
            "Sets media volume.", rollback = "Restored by modes") { SetSettingAction(SettingKey.MEDIA_VOLUME, 40) },
        ActionDescriptor("set_ring_volume", "Ring volume", ActionCategory.DEVICE,
            "Sets ringtone volume.", oemNotes = "Blocked while Do Not Disturb is on unless DND access is granted.",
            rollback = "Restored by modes") { SetSettingAction(SettingKey.RING_VOLUME, 60) },
        ActionDescriptor("set_notification_volume", "Notification volume", ActionCategory.DEVICE,
            "Sets notification volume.", oemNotes = "On many devices notification volume is linked to ring volume.",
            rollback = "Restored by modes") { SetSettingAction(SettingKey.NOTIFICATION_VOLUME, 60) },
        ActionDescriptor("set_alarm_volume", "Alarm volume", ActionCategory.DEVICE,
            "Sets alarm volume.", rollback = "Restored by modes") { SetSettingAction(SettingKey.ALARM_VOLUME, 70) },
        ActionDescriptor("set_ringer", "Ringer mode", ActionCategory.DEVICE,
            "Normal, vibrate or silent.", setOf(AppPermission.NOTIFICATION_POLICY),
            oemNotes = "Silent mode requires Do Not Disturb access on Android 7+.",
            rollback = "Restored by modes") { SetSettingAction(SettingKey.RINGER_MODE, 1) },
        ActionDescriptor("set_dnd", "Do Not Disturb", ActionCategory.DEVICE,
            "Off, priority only, alarms only or total silence.", setOf(AppPermission.NOTIFICATION_POLICY),
            oemNotes = "Exceptions (allowed contacts/apps) are configured in the system DND settings.",
            rollback = "Restored by modes") { SetSettingAction(SettingKey.DND, 1) },
        ActionDescriptor("launch_app", "Open app", ActionCategory.APPS,
            "Launches an installed app.",
            oemNotes = "Android blocks background activity starts; when the app is not in the foreground a tap-to-open notification is shown instead.") { LaunchAppAction("") },
        ActionDescriptor("open_url", "Open link", ActionCategory.APPS, "Opens a URL in the default handler.",
            oemNotes = "Same background-start limitation as Open app.") { OpenUrlAction("https://") },
        ActionDescriptor("navigate", "Start navigation", ActionCategory.APPS, "Opens the maps app with a destination.",
            oemNotes = "Uses a standard geo: intent; works with any installed maps app.") { NavigateAction("") },
        ActionDescriptor("start_timer", "Start timer", ActionCategory.APPS, "Starts a countdown in the clock app.",
            oemNotes = "Needs a clock app that handles SET_TIMER (most do).") { StartTimerAction(600) },
        ActionDescriptor("notify", "Show notification", ActionCategory.APPS, "Posts a local notification.",
            setOf(AppPermission.POST_NOTIFICATIONS)) { NotifyAction("Routine", "Done") },
        ActionDescriptor("open_settings", "Open system settings", ActionCategory.SYSTEM,
            "Opens a settings screen or panel (Wi-Fi, Bluetooth, sound, display, battery, location…).") { OpenSettingsAction(SettingsPanel.WIFI) },
        ActionDescriptor("activate_mode", "Activate mode", ActionCategory.AUTOMATION, "Activates a mode.",
            rollback = "Deactivate restores settings") { ActivateModeAction(0) },
        ActionDescriptor("deactivate_mode", "Deactivate mode", ActionCategory.AUTOMATION, "Deactivates a mode and restores settings.") { DeactivateModeAction(0) },
        ActionDescriptor("toggle_mode", "Toggle mode", ActionCategory.AUTOMATION, "Switches a mode on or off.") { ToggleModeAction(0) },
        ActionDescriptor("wait", "Wait", ActionCategory.AUTOMATION, "Pauses before the next action (max 6 h).",
            oemNotes = "Waits of 10 s or more are saved and resume if Android stops the app; a run resumed far too late is marked interrupted.") { WaitAction(30) },
        ActionDescriptor("branch", "If / else branch", ActionCategory.AUTOMATION, "Runs different actions depending on a condition.") {
            BranchAction(ConditionGroup(children = listOf(ChargingCondition(true))))
        },
        ActionDescriptor("repeat", "Repeat", ActionCategory.AUTOMATION, "Repeats a block of actions.") { RepeatAction(2) },
        ActionDescriptor("run_routine", "Run routine", ActionCategory.AUTOMATION, "Runs another routine (max nesting 3).") { RunRoutineAction(0) },
        ActionDescriptor("stop_routine", "Stop routine", ActionCategory.AUTOMATION, "Stops this routine.") { StopRoutineAction },
        ActionDescriptor("set_variable", "Set variable", ActionCategory.AUTOMATION, "Stores a value in a variable.") { SetVariableAction("counter", "0") },
        ActionDescriptor("math", "Math on variable", ActionCategory.AUTOMATION, "Adds, subtracts, multiplies or divides a numeric variable.") { MathAction("counter", MathOp.ADD, 1.0) },
        ActionDescriptor("http", "HTTP request / webhook", ActionCategory.ADVANCED,
            "GET or POST with headers and a JSON body. Use {{secret:name}} to insert stored secrets.",
            oemNotes = "Requires network; retried twice on network errors.") { HttpAction(url = "https://") },
    )

    fun descriptorFor(a: Action): ActionDescriptor? = all.firstOrNull { it.id == idOf(a) }

    fun idOf(a: Action): String = when (a) {
        is SetSettingAction -> when (a.key) {
            SettingKey.BRIGHTNESS -> "set_brightness"; SettingKey.AUTO_BRIGHTNESS -> "set_auto_brightness"
            SettingKey.SCREEN_TIMEOUT -> "set_timeout"; SettingKey.MEDIA_VOLUME -> "set_media_volume"
            SettingKey.RING_VOLUME -> "set_ring_volume"; SettingKey.NOTIFICATION_VOLUME -> "set_notification_volume"
            SettingKey.ALARM_VOLUME -> "set_alarm_volume"; SettingKey.RINGER_MODE -> "set_ringer"; SettingKey.DND -> "set_dnd"
        }
        is LaunchAppAction -> "launch_app"; is OpenUrlAction -> "open_url"; is NavigateAction -> "navigate"
        is StartTimerAction -> "start_timer"; is NotifyAction -> "notify"; is OpenSettingsAction -> "open_settings"
        is ActivateModeAction -> "activate_mode"; is DeactivateModeAction -> "deactivate_mode"; is ToggleModeAction -> "toggle_mode"
        is WaitAction -> "wait"; is BranchAction -> "branch"; is RepeatAction -> "repeat"; is RunRoutineAction -> "run_routine"
        StopRoutineAction -> "stop_routine"; is SetVariableAction -> "set_variable"; is MathAction -> "math"; is HttpAction -> "http"
    }

    val restricted: List<RestrictedFeature> = listOf(
        RestrictedFeature("Toggle Wi-Fi", "Since Android 10, apps cannot turn Wi-Fi on or off.", "Open the Wi-Fi panel (Open system settings › Wi-Fi).", SettingsPanel.WIFI),
        RestrictedFeature("Toggle Bluetooth", "Since Android 13, apps cannot enable/disable Bluetooth.", "Open Bluetooth settings.", SettingsPanel.BLUETOOTH),
        RestrictedFeature("Toggle mobile data", "Requires a privileged system permission.", "Open the Internet panel.", SettingsPanel.INTERNET),
        RestrictedFeature("Toggle airplane mode", "Requires WRITE_SECURE_SETTINGS (system/ADB only).", "Open airplane mode settings.", SettingsPanel.AIRPLANE),
        RestrictedFeature("Toggle location", "Requires WRITE_SECURE_SETTINGS.", "Open location settings.", SettingsPanel.LOCATION),
        RestrictedFeature("Grayscale / bedtime display", "Requires WRITE_SECURE_SETTINGS; OEM-specific.", "Open display or accessibility settings.", SettingsPanel.DISPLAY),
        RestrictedFeature("Battery saver on/off", "Requires a privileged permission.", "Open battery saver settings.", SettingsPanel.BATTERY),
    )
}
