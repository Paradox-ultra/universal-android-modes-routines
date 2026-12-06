package app.paradox.modesroutines.feature.setup

import app.paradox.modesroutines.core.common.AppPermission
import app.paradox.modesroutines.core.common.AppPermission.*

/** What the user wants to automate. Only these choices decide which access the wizard explains. */
enum class SetupFeature(val title: String, val body: String, val defaultOn: Boolean, val needs: List<AppPermission>) {
    SETTINGS("Change display and sound", "Brightness, screen timeout, Do Not Disturb and ringer", true, listOf(WRITE_SETTINGS, NOTIFICATION_POLICY)),
    SCHEDULE("Run at set times", "For example at 11 PM or every weekday morning", true, listOf(EXACT_ALARMS)),
    BACKGROUND("Work in the background", "React while the app is closed and tell you the result", true, listOf(POST_NOTIFICATIONS, BATTERY_UNRESTRICTED)),
    WIFI("React to a certain Wi-Fi network", "For example when you arrive at home or college", false, listOf(FINE_LOCATION, BACKGROUND_LOCATION)),
    BLUETOOTH("React to Bluetooth devices", "For example your car or headphones", false, listOf(BLUETOOTH_CONNECT)),
    NOTIFICATIONS("React to notifications", "Start a routine when a certain notification arrives", false, listOf(NOTIFICATION_LISTENER)),
}

enum class SetupStatus(val label: String) {
    ENABLED("Enabled"), NOT_ENABLED("Not enabled"), RESTRICTED("Restricted by Android"), NOT_NEEDED("Not needed")
}

/** Plain-language explanation of one access type. */
data class SetupCopy(val title: String, val allows: String, val why: String, val ifSkipped: String, val button: String)

/** Wizard position. Stored as text so an interrupted setup resumes at the same place. */
sealed class SetupStage(val key: String) {
    data object Welcome : SetupStage("welcome")
    data object Features : SetupStage("features")
    data class Access(val permission: AppPermission) : SetupStage("access:${permission.name}")
    data object Summary : SetupStage("summary")
    data object Done : SetupStage("done")

    companion object {
        fun parse(key: String?): SetupStage = when {
            key == null || key == "welcome" -> Welcome
            key == "features" -> Features
            key == "summary" -> Summary
            key == "done" -> Done
            key.startsWith("access:") -> AppPermission.entries.firstOrNull { it.name == key.removePrefix("access:") }?.let { Access(it) } ?: Features
            else -> Welcome
        }
    }
}

/** Pure wizard logic. Access state always comes from Android through [granted], never from wizard progress. */
object SetupPlan {
    private val order = listOf(POST_NOTIFICATIONS, WRITE_SETTINGS, NOTIFICATION_POLICY, EXACT_ALARMS, FINE_LOCATION, BACKGROUND_LOCATION,
        BLUETOOTH_CONNECT, NOTIFICATION_LISTENER, BATTERY_UNRESTRICTED)

    val defaultFeatures: Set<SetupFeature> = SetupFeature.entries.filter { it.defaultOn }.toSet()

    fun steps(features: Set<SetupFeature>, applicable: (AppPermission) -> Boolean): List<AppPermission> {
        val wanted = features.flatMap { it.needs }.toSet()
        return order.filter { it in wanted && applicable(it) }
    }

    /** Background location only makes sense once location itself is allowed. */
    private fun relevant(p: AppPermission, granted: Map<AppPermission, Boolean>) = p != BACKGROUND_LOCATION || granted[FINE_LOCATION] == true

    /** Steps still to show; access that is already on is skipped. */
    fun pending(steps: List<AppPermission>, granted: Map<AppPermission, Boolean>) = steps.filter { granted[it] != true && relevant(it, granted) }

    fun next(steps: List<AppPermission>, current: AppPermission?, granted: Map<AppPermission, Boolean>): SetupStage {
        val rest = if (current == null) steps else steps.drop(steps.indexOf(current) + 1)
        return pending(rest, granted).firstOrNull()?.let { SetupStage.Access(it) } ?: SetupStage.Summary
    }

    fun previous(steps: List<AppPermission>, stage: SetupStage): SetupStage? = when (stage) {
        SetupStage.Welcome, SetupStage.Done -> null
        SetupStage.Features -> SetupStage.Welcome
        is SetupStage.Access -> steps.getOrNull(steps.indexOf(stage.permission) - 1)?.let { SetupStage.Access(it) } ?: SetupStage.Features
        SetupStage.Summary -> SetupStage.Features
    }

    fun status(p: AppPermission, granted: Map<AppPermission, Boolean>, restricted: Boolean): SetupStatus = when {
        granted[p] == true -> SetupStatus.ENABLED
        !relevant(p, granted) || p !in granted -> SetupStatus.NOT_NEEDED
        restricted -> SetupStatus.RESTRICTED
        else -> SetupStatus.NOT_ENABLED
    }

    fun ready(f: SetupFeature, granted: Map<AppPermission, Boolean>) = f.needs.all { it !in granted || granted[it] == true }

    fun copy(p: AppPermission): SetupCopy = when (p) {
        POST_NOTIFICATIONS -> SetupCopy("Notifications", "Show notifications from this app.",
            "So you can see when a mode is on, turn it off quickly, and know if a routine fails.",
            "Modes and routines still run, but you won't be told about them.", "Allow")
        WRITE_SETTINGS -> SetupCopy("Change system settings", "Change the screen's brightness and timeout.",
            "Android asks you to switch this on yourself before an app can change these settings.",
            "Modes and routines can't change brightness or screen timeout.", "Open settings")
        NOTIFICATION_POLICY -> SetupCopy("Do Not Disturb", "Turn Do Not Disturb on and off and change the ringer.",
            "A Sleep mode, for example, needs this to keep your phone quiet.",
            "Modes and routines can't change Do Not Disturb or the ringer.", "Open settings")
        EXACT_ALARMS -> SetupCopy("Alarms and reminders", "Start routines at an exact time.",
            "Without it, Android may group alarms together to save battery.",
            "Timed routines still run, but can be several minutes late.", "Open settings")
        FINE_LOCATION -> SetupCopy("Wi-Fi network name", "Let the app see the name of the Wi-Fi network you're on.",
            "Android treats Wi-Fi names as location information, so it asks for location permission. The app doesn't use GPS or record where you are.",
            "Routines can react to any Wi-Fi, but not to a certain network.", "Allow")
        BACKGROUND_LOCATION -> SetupCopy("Wi-Fi name in the background", "See the Wi-Fi name while the app is closed.",
            "Choose \"Allow all the time\" under Permissions › Location. It's still only used for the Wi-Fi name.",
            "Routines for a certain Wi-Fi network only work while the app is open.", "Open settings")
        BLUETOOTH_CONNECT -> SetupCopy("Nearby devices", "See which Bluetooth device connects.",
            "So a routine can tell your car from your headphones.",
            "Routines can't react to Bluetooth devices.", "Allow")
        NOTIFICATION_LISTENER -> SetupCopy("Notification access", "Read notifications as they arrive.",
            "To check whether one matches a routine. Notification text is checked on your phone and is never saved or sent anywhere.",
            "Routines can't react to notifications.", "Open settings")
        BATTERY_UNRESTRICTED -> SetupCopy("Background battery use", "Keep running when the phone wants to save battery.",
            "Some phones stop background apps. In the list that opens, find Modes & Routines and choose not to optimise it.",
            "Everything works, but your phone may delay or miss some routines.", "Open settings")
    }
}
