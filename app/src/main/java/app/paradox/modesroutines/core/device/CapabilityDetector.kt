package app.paradox.modesroutines.core.device

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.provider.AlarmClock
import app.paradox.modesroutines.core.automation.ActionRegistry
import app.paradox.modesroutines.core.automation.CapabilityStatus
import app.paradox.modesroutines.core.permissions.PermissionCenter
import app.paradox.modesroutines.integrations.shizuku.ShizukuDetector

data class DeviceInfo(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val androidVersion: String,
    val sdk: Int,
)

data class CapabilityRow(
    val name: String,
    val category: String,
    val status: CapabilityStatus,
    val detail: String,
    val missingPermissions: List<String> = emptyList(),
)

/** Determines what this specific device can do using real API/feature checks, not just the manufacturer name. */
object CapabilityDetector {

    fun deviceInfo() = DeviceInfo(Build.MANUFACTURER, Build.BRAND, Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT)

    /** Live capability of one action type on this device (used by the routine editor). */
    fun forDescriptor(ctx: Context, d: app.paradox.modesroutines.core.automation.ActionDescriptor): CapabilityRow =
        actions(ctx).first { it.name == d.displayName }

    fun actions(ctx: Context): List<CapabilityRow> = ActionRegistry.all.map { d ->
        val missing = d.permissions.filter { PermissionCenter.isApplicable(it) && !PermissionCenter.isGranted(ctx, it) }
        val (unsupported, why) = when (d.id) {
            "start_timer" -> (Intent(AlarmClock.ACTION_SET_TIMER).resolveActivity(ctx.packageManager) == null) to "No clock app handles SET_TIMER"
            "navigate" -> (Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=test")).resolveActivity(ctx.packageManager) == null) to "No maps app installed"
            else -> false to ""
        }
        val status = when {
            Build.VERSION.SDK_INT < d.minSdk || unsupported -> CapabilityStatus.UNSUPPORTED
            d.permissions.isEmpty() -> CapabilityStatus.SUPPORTED
            else -> CapabilityStatus.SUPPORTED_WITH_PERMISSION
        }
        CapabilityRow(d.displayName, d.category.label, status,
            listOf(why, d.oemNotes).filter { it.isNotBlank() }.joinToString(" "),
            missing.map { it.title })
    } + ActionRegistry.restricted.map {
        CapabilityRow(it.name, "Restricted", CapabilityStatus.RESTRICTED, "${it.reason} Alternative: ${it.alternative}")
    }

    fun triggers(ctx: Context): List<CapabilityRow> {
        val sm = ctx.getSystemService(SensorManager::class.java)
        val pm = ctx.packageManager
        fun has(type: Int) = sm.getDefaultSensor(type) != null
        return listOf(
            CapabilityRow("Time / date / interval", "Triggers", CapabilityStatus.SUPPORTED, "AlarmManager; exact timing needs Alarms & reminders access."),
            CapabilityRow("Battery level / charging / full", "Triggers", CapabilityStatus.SUPPORTED, "Dynamic receivers in the listener service."),
            CapabilityRow("Wi-Fi connect / disconnect", "Triggers", CapabilityStatus.SUPPORTED_WITH_PERMISSION, "Network name requires location permission."),
            CapabilityRow("Bluetooth connect / disconnect", "Triggers",
                if (pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)) CapabilityStatus.SUPPORTED_WITH_PERMISSION else CapabilityStatus.UNSUPPORTED,
                "ACL broadcasts; device names need Nearby devices permission."),
            CapabilityRow("Screen on/off, unlock, headset", "Triggers", CapabilityStatus.SUPPORTED, "Dynamic receivers in the listener service."),
            CapabilityRow("Boot completed", "Triggers", CapabilityStatus.SUPPORTED, "Some OEMs require Autostart permission."),
            CapabilityRow("Notification received", "Triggers", CapabilityStatus.SUPPORTED_WITH_PERMISSION, "NotificationListenerService."),
            CapabilityRow("Location / geofence", "Triggers", CapabilityStatus.NOT_VERIFIED, "Not implemented in this build."),
            CapabilityRow("App opened (usage access)", "Triggers", CapabilityStatus.NOT_VERIFIED, "Not implemented in this build."),
            CapabilityRow("Sunrise / sunset", "Triggers", CapabilityStatus.NOT_VERIFIED, "Not implemented in this build."),
            CapabilityRow("Light sensor", "Sensors", if (has(Sensor.TYPE_LIGHT)) CapabilityStatus.NOT_VERIFIED else CapabilityStatus.UNSUPPORTED,
                if (has(Sensor.TYPE_LIGHT)) "Sensor present; trigger not implemented yet." else "No light sensor."),
            CapabilityRow("Proximity sensor", "Sensors", if (has(Sensor.TYPE_PROXIMITY)) CapabilityStatus.NOT_VERIFIED else CapabilityStatus.UNSUPPORTED,
                if (has(Sensor.TYPE_PROXIMITY)) "Sensor present; trigger not implemented yet." else "No proximity sensor."),
            CapabilityRow("Significant motion", "Sensors", if (has(Sensor.TYPE_SIGNIFICANT_MOTION)) CapabilityStatus.NOT_VERIFIED else CapabilityStatus.UNSUPPORTED,
                if (has(Sensor.TYPE_SIGNIFICANT_MOTION)) "Sensor present; trigger not implemented yet." else "No significant-motion sensor."),
        )
    }

    fun integrations(ctx: Context): List<CapabilityRow> {
        val shizuku = ShizukuDetector.status(ctx)
        return listOf(
            CapabilityRow("Shizuku", "Advanced", if (shizuku.installed) CapabilityStatus.NOT_VERIFIED else CapabilityStatus.UNSUPPORTED, shizuku.summary),
            CapabilityRow("Root", "Advanced", CapabilityStatus.NOT_VERIFIED, "Root integration is not implemented; the app never runs su."),
        )
    }

    /** Known OEM background-restriction guidance (advice only; actual battery-optimisation state is checked live). */
    fun oemGuidance(): String = when (Build.MANUFACTURER.lowercase()) {
        "xiaomi", "redmi", "poco" -> "MIUI/HyperOS: enable Autostart and set Battery saver to \"No restrictions\" for this app, and lock it in Recents."
        "oneplus", "oppo", "realme" -> "ColorOS/OxygenOS: allow Auto-launch and background activity; set battery to \"Unrestricted\"."
        "vivo", "iqoo" -> "Funtouch/OriginOS: allow Autostart and \"High background power consumption\"."
        "huawei", "honor" -> "Set app launch to \"Manage manually\" and enable auto-launch, secondary launch and run in background."
        "motorola", "google", "nothing", "sony", "asus", "lenovo" -> "Near-stock Android: setting battery usage to \"Unrestricted\" is usually enough."
        else -> "Set battery usage to \"Unrestricted\" and allow autostart if your device offers it."
    }
}
