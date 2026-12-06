package app.paradox.modesroutines.core.permissions

import android.Manifest
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.paradox.modesroutines.background.EventNotificationListener
import app.paradox.modesroutines.core.common.AppPermission

/** Live permission checks. Nothing here is cached or hard-coded as granted. */
object PermissionCenter {

    /** Runtime permission string(s) to request in-app, or null for special access granted in system settings. */
    fun runtimePermissions(p: AppPermission): Array<String>? = when (p) {
        AppPermission.POST_NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else null
        AppPermission.FINE_LOCATION -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        AppPermission.BLUETOOTH_CONNECT -> if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_CONNECT) else null
        // Android 11+ requires background location to be granted from the settings page, Android 10 allows a dialog.
        AppPermission.BACKGROUND_LOCATION -> if (Build.VERSION.SDK_INT == 29) arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else null
        else -> null
    }

    fun isApplicable(p: AppPermission): Boolean = when (p) {
        AppPermission.POST_NOTIFICATIONS -> true
        AppPermission.EXACT_ALARMS -> Build.VERSION.SDK_INT >= 31
        AppPermission.BLUETOOTH_CONNECT -> Build.VERSION.SDK_INT >= 31
        else -> true
    }

    fun isGranted(ctx: Context, p: AppPermission): Boolean = when (p) {
        AppPermission.POST_NOTIFICATIONS -> NotificationManagerCompat.from(ctx).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 || granted(ctx, Manifest.permission.POST_NOTIFICATIONS))
        AppPermission.WRITE_SETTINGS -> Settings.System.canWrite(ctx)
        AppPermission.NOTIFICATION_POLICY -> ctx.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        AppPermission.NOTIFICATION_LISTENER -> NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
        AppPermission.EXACT_ALARMS -> Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        AppPermission.FINE_LOCATION -> granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
        AppPermission.BACKGROUND_LOCATION -> granted(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        AppPermission.BLUETOOTH_CONNECT -> Build.VERSION.SDK_INT < 31 || granted(ctx, Manifest.permission.BLUETOOTH_CONNECT)
        AppPermission.BATTERY_UNRESTRICTED -> ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    }

    private fun granted(ctx: Context, perm: String) =
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    /** System settings screen where the user grants or revokes [p]. */
    fun settingsIntent(ctx: Context, p: AppPermission): Intent {
        val pkg = Uri.parse("package:${ctx.packageName}")
        val i = when (p) {
            AppPermission.WRITE_SETTINGS -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkg)
            AppPermission.NOTIFICATION_POLICY -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            AppPermission.NOTIFICATION_LISTENER -> if (Build.VERSION.SDK_INT >= 30) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(ctx, EventNotificationListener::class.java).flattenToString(),
                )
            } else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            AppPermission.EXACT_ALARMS -> if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)
            else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
            AppPermission.POST_NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            AppPermission.BATTERY_UNRESTRICTED -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
        }
        return i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Android won't show the dialog again: it was shown before and no rationale is offered any more. */
    fun dialogExhausted(askedBefore: Boolean, showsRationale: Boolean) = askedBefore && !showsRationale

    fun openSettings(ctx: Context, p: AppPermission) {
        runCatching { ctx.startActivity(settingsIntent(ctx, p)) }.onFailure {
            // Some manufacturers remove individual settings pages; the app's own page always exists.
            runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    /** Android 13+ can block notification access for apps installed outside a store until the user allows it. */
    fun isRestricted(ctx: Context, p: AppPermission): Boolean = p == AppPermission.NOTIFICATION_LISTENER && Build.VERSION.SDK_INT >= 33 && !isGranted(ctx, p) &&
        runCatching {
            val mode = ctx.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow("android:access_restricted_settings", ctx.applicationInfo.uid, ctx.packageName)
            mode == AppOpsManager.MODE_IGNORED || mode == AppOpsManager.MODE_ERRORED
        }.getOrDefault(false)

    fun snapshot(ctx: Context): Map<AppPermission, Boolean> =
        AppPermission.entries.filter { isApplicable(it) }.associateWith { isGranted(ctx, it) }
}
