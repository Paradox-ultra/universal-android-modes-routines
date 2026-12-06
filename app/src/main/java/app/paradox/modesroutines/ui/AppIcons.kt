package app.paradox.modesroutines.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector
import app.paradox.modesroutines.core.common.*

/** Rounded Material icons used throughout the app. Modes store a key from [modeIcons]. */
object AppIcons {

    val modeIcons: List<Pair<String, ImageVector>> = listOf(
        "bedtime" to Icons.Rounded.Bedtime,
        "school" to Icons.Rounded.School,
        "work" to Icons.Rounded.Work,
        "gaming" to Icons.Rounded.SportsEsports,
        "car" to Icons.Rounded.DirectionsCar,
        "battery" to Icons.Rounded.BatterySaver,
        "home" to Icons.Rounded.Home,
        "fitness" to Icons.Rounded.FitnessCenter,
        "library" to Icons.Rounded.LocalLibrary,
        "headphones" to Icons.Rounded.Headphones,
        "coffee" to Icons.Rounded.LocalCafe,
        "flight" to Icons.Rounded.Flight,
        "calm" to Icons.Rounded.SelfImprovement,
        "movie" to Icons.Rounded.Movie,
        "quiet" to Icons.Rounded.NotificationsOff,
        "spa" to Icons.Rounded.Spa,
    )

    /** Modes created by v0.1.0-alpha stored emoji; map them to the matching icon. */
    private val legacyEmoji = mapOf(
        "🌙" to "bedtime", "🎓" to "school", "💼" to "work", "🎮" to "gaming", "🚗" to "car", "🔋" to "battery",
        "🏠" to "home", "🏃" to "fitness", "📚" to "library", "🎧" to "headphones", "☕" to "coffee", "✈️" to "flight",
        "🧘" to "calm", "🎬" to "movie", "🔕" to "quiet", "⭐" to "spa",
    )

    fun normalizeModeIcon(key: String): String = legacyEmoji[key] ?: key.takeIf { k -> modeIcons.any { it.first == k } } ?: "spa"

    fun mode(key: String): ImageVector = modeIcons.firstOrNull { it.first == normalizeModeIcon(key) }?.second ?: Icons.Rounded.Spa

    fun trigger(t: Trigger): ImageVector = when (t) {
        is TimeTrigger -> Icons.Rounded.Schedule
        is DateTimeTrigger -> Icons.Rounded.Event
        is IntervalTrigger -> Icons.Rounded.Autorenew
        is BatteryLevelTrigger -> if (t.below) Icons.Rounded.BatteryAlert else Icons.Rounded.BatteryStd
        is PowerTrigger -> if (t.connected) Icons.Rounded.Power else Icons.Rounded.PowerOff
        BatteryFullTrigger -> Icons.Rounded.BatteryChargingFull
        is WifiTrigger -> if (t.connected) Icons.Rounded.Wifi else Icons.Rounded.WifiOff
        is BluetoothTrigger -> if (t.connected) Icons.Rounded.BluetoothConnected else Icons.Rounded.BluetoothDisabled
        is ScreenTrigger -> if (t.on) Icons.Rounded.LightMode else Icons.Rounded.DarkMode
        UnlockTrigger -> Icons.Rounded.LockOpen
        BootTrigger -> Icons.Rounded.RestartAlt
        is HeadsetTrigger -> Icons.Rounded.Headset
        is NotificationTrigger -> Icons.Rounded.NotificationsActive
        is ModeChangeTrigger -> Icons.Rounded.Tune
    }

    fun condition(c: Condition): ImageVector = when (c) {
        is ConditionGroup -> Icons.Rounded.AccountTree
        is BatteryCondition -> Icons.Rounded.BatteryStd
        is TimeRangeCondition -> Icons.Rounded.Schedule
        is DaysCondition -> Icons.Rounded.CalendarMonth
        is ChargingCondition -> Icons.Rounded.Power
        is WifiCondition -> Icons.Rounded.Wifi
        is BluetoothCondition -> Icons.Rounded.Bluetooth
        is HeadphonesCondition -> Icons.Rounded.Headphones
        is MobileDataCondition -> Icons.Rounded.SignalCellularAlt
        is ModeCondition -> Icons.Rounded.Tune
        is VariableCondition -> Icons.Rounded.DataObject
    }

    fun setting(k: SettingKey): ImageVector = when (k) {
        SettingKey.BRIGHTNESS -> Icons.Rounded.BrightnessMedium
        SettingKey.AUTO_BRIGHTNESS -> Icons.Rounded.BrightnessAuto
        SettingKey.SCREEN_TIMEOUT -> Icons.Rounded.Timer
        SettingKey.MEDIA_VOLUME -> Icons.Rounded.MusicNote
        SettingKey.RING_VOLUME -> Icons.Rounded.RingVolume
        SettingKey.NOTIFICATION_VOLUME -> Icons.Rounded.NotificationsActive
        SettingKey.ALARM_VOLUME -> Icons.Rounded.Alarm
        SettingKey.RINGER_MODE -> Icons.Rounded.Vibration
        SettingKey.DND -> Icons.Rounded.DoNotDisturbOn
    }

    fun action(a: Action): ImageVector = when (a) {
        is SetSettingAction -> setting(a.key)
        is LaunchAppAction -> Icons.Rounded.Apps
        is OpenUrlAction -> Icons.Rounded.Link
        is OpenSettingsAction -> Icons.Rounded.Settings
        is NavigateAction -> Icons.Rounded.Navigation
        is NotifyAction -> Icons.Rounded.Notifications
        is StartTimerAction -> Icons.Rounded.HourglassTop
        is ActivateModeAction -> Icons.Rounded.ToggleOn
        is DeactivateModeAction -> Icons.Rounded.ToggleOff
        is ToggleModeAction -> Icons.Rounded.SwapHoriz
        is WaitAction -> Icons.Rounded.HourglassEmpty
        is SetVariableAction -> Icons.Rounded.DataObject
        is MathAction -> Icons.Rounded.Calculate
        is HttpAction -> Icons.Rounded.Http
        is RunRoutineAction -> Icons.Rounded.PlayCircle
        StopRoutineAction -> Icons.Rounded.StopCircle
        is BranchAction -> Icons.Rounded.AltRoute
        is RepeatAction -> Icons.Rounded.Repeat
    }

    fun permission(p: AppPermission): ImageVector = when (p) {
        AppPermission.POST_NOTIFICATIONS -> Icons.Rounded.Notifications
        AppPermission.WRITE_SETTINGS -> Icons.Rounded.BrightnessMedium
        AppPermission.NOTIFICATION_POLICY -> Icons.Rounded.DoNotDisturbOn
        AppPermission.NOTIFICATION_LISTENER -> Icons.Rounded.NotificationsActive
        AppPermission.EXACT_ALARMS -> Icons.Rounded.Alarm
        AppPermission.FINE_LOCATION -> Icons.Rounded.LocationOn
        AppPermission.BACKGROUND_LOCATION -> Icons.Rounded.MyLocation
        AppPermission.BLUETOOTH_CONNECT -> Icons.Rounded.Bluetooth
        AppPermission.BATTERY_UNRESTRICTED -> Icons.Rounded.BatteryChargingFull
    }
}
