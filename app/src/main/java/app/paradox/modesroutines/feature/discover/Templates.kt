package app.paradox.modesroutines.feature.discover

import app.paradox.modesroutines.core.automation.WEEKDAYS
import app.paradox.modesroutines.core.automation.WEEKENDS
import app.paradox.modesroutines.core.common.*

/** Built-in mode presets. Users can edit everything after creating one. */
object ModePresets {
    data class Preset(val name: String, val description: String, val icon: String, val color: Long, val priority: Int, val config: ModeConfig)

    val all = listOf(
        Preset("Sleep", "Dim screen, silence interruptions", "bedtime", 0xFF4A80D9, 80, ModeConfig(
            settings = mapOf(SettingKey.BRIGHTNESS to 10, SettingKey.DND to 3, SettingKey.MEDIA_VOLUME to 15,
                SettingKey.SCREEN_TIMEOUT to 30),
            activationTriggers = listOf(TimeTrigger(23, 0)), deactivationTriggers = listOf(TimeTrigger(7, 0)),
        )),
        Preset("College", "Vibrate, priority DND, readable brightness", "school", 0xFF3F958A, 60, ModeConfig(
            settings = mapOf(SettingKey.RINGER_MODE to 1, SettingKey.BRIGHTNESS to 45, SettingKey.DND to 1),
        )),
        Preset("Work", "Priority-only notifications", "work", 0xFF7C828C, 50, ModeConfig(
            settings = mapOf(SettingKey.DND to 1, SettingKey.BRIGHTNESS to 55, SettingKey.RINGER_MODE to 1),
        )),
        Preset("Gaming", "No interruptions, louder media", "gaming", 0xFFB96A47, 70, ModeConfig(
            settings = mapOf(SettingKey.DND to 1, SettingKey.BRIGHTNESS to 85, SettingKey.MEDIA_VOLUME to 70, SettingKey.SCREEN_TIMEOUT to 600),
        )),
        Preset("Driving", "Louder media, priority calls only", "car", 0xFF3E8BC2, 90, ModeConfig(
            settings = mapOf(SettingKey.DND to 1, SettingKey.MEDIA_VOLUME to 65),
            activationTriggers = listOf(BluetoothTrigger(true, "car")),
            deactivationTriggers = listOf(BluetoothTrigger(false, "car")),
        )),
        Preset("Power saving", "Lower brightness and shorter timeout", "battery", 0xFF5F9450, 40, ModeConfig(
            settings = mapOf(SettingKey.BRIGHTNESS to 25, SettingKey.AUTO_BRIGHTNESS to 0, SettingKey.SCREEN_TIMEOUT to 30),
        )),
    )
}

data class Template(val id: String, val category: String, val export: RoutineExport, val note: String = "")

/** Local Discover catalogue. A public marketplace backend is a later phase. */
object Templates {
    val categories = listOf("Productivity", "Battery optimization", "Gaming", "Education", "Driving", "Sleep",
        "Privacy", "Connectivity", "Smart home", "Entertainment")

    private fun t(id: String, cat: String, name: String, desc: String, triggers: List<Trigger>, actions: List<Action>,
                  condition: ConditionGroup = ConditionGroup(), elseActions: List<Action> = emptyList(), cooldown: Int = 0, note: String = "") =
        Template(id, cat, RoutineExport(name = name, description = desc, category = cat, triggers = triggers, condition = condition,
            actions = actions, elseActions = elseActions, cooldownSeconds = cooldown), note)

    val all = listOf(
        t("low-battery-night", "Battery optimization", "Low battery at night",
            "Dims the screen when battery drops below 30% at night while not charging",
            listOf(BatteryLevelTrigger(30, below = true)),
            listOf(SetSettingAction(SettingKey.BRIGHTNESS, 20), SetSettingAction(SettingKey.SCREEN_TIMEOUT, 30),
                NotifyAction("Battery saver routine", "Brightness lowered to save battery")),
            ConditionGroup(LogicOp.AND, children = listOf(TimeRangeCondition(22 * 60, 7 * 60), ChargingCondition(false)))),
        t("charging-bright", "Battery optimization", "Restore brightness when charging",
            "Brightness back to 60% when you plug in", listOf(PowerTrigger(true)), listOf(SetSettingAction(SettingKey.BRIGHTNESS, 60))),
        t("full-charge", "Battery optimization", "Unplug reminder",
            "Notifies when the battery is full", listOf(BatteryFullTrigger), listOf(NotifyAction("Battery full", "You can unplug now"))),
        t("college-wifi", "Education", "College on Wi-Fi",
            "Vibrate + priority DND on weekdays 8–17 when connected to your college Wi-Fi (edit the network name)",
            listOf(WifiTrigger(true, "College-WiFi")),
            listOf(SetSettingAction(SettingKey.RINGER_MODE, 1), SetSettingAction(SettingKey.BRIGHTNESS, 45),
                SetSettingAction(SettingKey.DND, 1), NotifyAction("College", "Quiet settings applied")),
            ConditionGroup(LogicOp.AND, children = listOf(DaysCondition(WEEKDAYS), TimeRangeCondition(8 * 60, 17 * 60))),
            note = "Needs location permission so Android reveals the Wi-Fi name."),
        t("study-timer", "Education", "Focus session",
            "Priority DND for 50 minutes, then turns it off", emptyList(),
            listOf(SetSettingAction(SettingKey.DND, 1), StartTimerAction(50 * 60, "Focus"), WaitAction(50 * 60),
                SetSettingAction(SettingKey.DND, 0), NotifyAction("Focus session done", "Take a break"))),
        t("bedtime", "Sleep", "Bedtime wind-down",
            "At 22:30 every day: dim, quieter media, alarms-only DND", listOf(TimeTrigger(22, 30)),
            listOf(SetSettingAction(SettingKey.BRIGHTNESS, 15), SetSettingAction(SettingKey.MEDIA_VOLUME, 20), SetSettingAction(SettingKey.DND, 3))),
        t("morning", "Sleep", "Good morning",
            "At 07:00 on weekdays: DND off, normal ringer", listOf(TimeTrigger(7, 0, WEEKDAYS)),
            listOf(SetSettingAction(SettingKey.DND, 0), SetSettingAction(SettingKey.RINGER_MODE, 2), SetSettingAction(SettingKey.BRIGHTNESS, 60))),
        t("headphones-music", "Entertainment", "Headphones → media volume",
            "Sets a comfortable media volume when wired headphones connect", listOf(HeadsetTrigger(true)),
            listOf(SetSettingAction(SettingKey.MEDIA_VOLUME, 35))),
        t("car-bluetooth", "Driving", "In the car",
            "When a Bluetooth device named \"car\" connects: louder media and open navigation",
            listOf(BluetoothTrigger(true, "car")),
            listOf(SetSettingAction(SettingKey.MEDIA_VOLUME, 70), NavigateAction("Home"))),
        t("weekend-sleep-in", "Sleep", "Weekend sleep-in",
            "Keeps DND on until 9:00 on weekends", listOf(TimeTrigger(9, 0, WEEKENDS)), listOf(SetSettingAction(SettingKey.DND, 0))),
        t("gaming-launch", "Gaming", "Game time",
            "Priority DND, high brightness and longer timeout (add an Open app action for your game)", emptyList(),
            listOf(SetSettingAction(SettingKey.DND, 1), SetSettingAction(SettingKey.BRIGHTNESS, 90), SetSettingAction(SettingKey.SCREEN_TIMEOUT, 600))),
        t("screen-off-quiet", "Privacy", "Mute media on screen off",
            "Lowers media volume when the screen turns off", listOf(ScreenTrigger(false)),
            listOf(SetSettingAction(SettingKey.MEDIA_VOLUME, 0)), cooldown = 30),
        t("wifi-lost", "Connectivity", "Wi-Fi lost alert",
            "Tells you when Wi-Fi disconnects and opens the Wi-Fi panel", listOf(WifiTrigger(false)),
            listOf(NotifyAction("Wi-Fi disconnected", "You're on mobile data now"), OpenSettingsAction(SettingsPanel.WIFI)), cooldown = 120),
        t("webhook-home", "Smart home", "Arrived home webhook",
            "Calls your home-automation webhook when you connect to home Wi-Fi (edit URL and network name)",
            listOf(WifiTrigger(true, "Home-WiFi")),
            listOf(HttpAction(HttpMethod.POST, "https://example.invalid/webhook", mapOf("Authorization" to "Bearer {{secret:home_token}}"),
                """{"event":"arrived"}""")),
            note = "Sends a network request. Store the token under Settings › Secrets as home_token."),
        t("count-unlocks", "Productivity", "Unlock counter",
            "Counts unlocks in a variable and warns after 50", listOf(UnlockTrigger),
            listOf(MathAction("unlocks", MathOp.ADD, 1.0),
                BranchAction(ConditionGroup(children = listOf(VariableCondition("unlocks", Compare.GREATER, "50"))),
                    listOf(NotifyAction("Screen time", "{unlocks} unlocks so far"), SetVariableAction("unlocks", "0"))))),
    )
}
