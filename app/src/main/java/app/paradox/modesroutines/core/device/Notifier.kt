package app.paradox.modesroutines.core.device

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.paradox.modesroutines.MainActivity
import app.paradox.modesroutines.R
import app.paradox.modesroutines.background.ModeActionReceiver
import app.paradox.modesroutines.core.common.AppPermission
import app.paradox.modesroutines.core.common.ModeDef
import app.paradox.modesroutines.core.permissions.PermissionCenter

object Notifier {
    const val CH_MODES = "modes"
    const val CH_ROUTINES = "routines"
    const val CH_ALERTS = "alerts"
    const val CH_SERVICE = "listener"
    const val ID_SERVICE = 1
    private const val ID_ALERT_BASE = 1000
    private const val ID_MODE_BASE = 2000
    private const val ID_USER_BASE = 3000

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(listOf(
            NotificationChannel(CH_MODES, "Active modes", NotificationManager.IMPORTANCE_LOW).apply { description = "Shows which mode is active, with a quick off button" },
            NotificationChannel(CH_ROUTINES, "Routine notifications", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Notifications posted by your routines" },
            NotificationChannel(CH_ALERTS, "Failures & permission warnings", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_SERVICE, "Trigger listener", NotificationManager.IMPORTANCE_MIN).apply { description = "Required by Android while event triggers are being watched" },
        ))
    }

    fun canPost(ctx: Context) = PermissionCenter.isGranted(ctx, AppPermission.POST_NOTIFICATIONS)

    private fun openApp(ctx: Context, requestCode: Int = 0): PendingIntent = PendingIntent.getActivity(
        ctx, requestCode, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    @SuppressLint("MissingPermission")
    private fun post(ctx: Context, id: Int, n: android.app.Notification): Boolean {
        if (!canPost(ctx)) return false
        return runCatching { NotificationManagerCompat.from(ctx).notify(id, n); true }.getOrDefault(false)
    }

    fun userNotification(ctx: Context, title: String, text: String): Boolean {
        val id = ID_USER_BASE + ((title + text).hashCode() and 0xFFF)
        return post(ctx, id, NotificationCompat.Builder(ctx, CH_ROUTINES).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(ctx)).setAutoCancel(true).build())
    }

    /** Used when Android blocks a background activity start: the user taps to continue. */
    fun tapToOpen(ctx: Context, title: String, intent: Intent): Boolean {
        val code = (intent.toUri(0).hashCode() and 0xFFF)
        val pi = PendingIntent.getActivity(ctx, code, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return post(ctx, ID_USER_BASE + 0x1000 + code, NotificationCompat.Builder(ctx, CH_ROUTINES).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title).setContentText("Tap to open (Android blocks apps from opening screens in the background)")
            .setContentIntent(pi).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH).build())
    }

    fun alert(ctx: Context, key: String, title: String, text: String) {
        post(ctx, ID_ALERT_BASE + (key.hashCode() and 0x3FF), NotificationCompat.Builder(ctx, CH_ALERTS).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(ctx, 1)).setAutoCancel(true).build())
    }

    fun showMode(ctx: Context, mode: ModeDef) {
        val off = PendingIntent.getBroadcast(ctx, mode.id.toInt(),
            Intent(ctx, ModeActionReceiver::class.java).setAction(ModeActionReceiver.ACTION_DEACTIVATE).putExtra("modeId", mode.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        post(ctx, ID_MODE_BASE + mode.id.toInt(), NotificationCompat.Builder(ctx, CH_MODES).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("${mode.icon} ${mode.name} is on")
            .setContentText(mode.description.ifBlank { "Tap to manage modes" })
            .setOngoing(true).setSilent(true).setContentIntent(openApp(ctx, 2))
            .addAction(0, "Turn off", off).build())
    }

    fun hideMode(ctx: Context, modeId: Long) = NotificationManagerCompat.from(ctx).cancel(ID_MODE_BASE + modeId.toInt())

    fun serviceNotification(ctx: Context, watching: Int) = NotificationCompat.Builder(ctx, CH_SERVICE)
        .setSmallIcon(R.drawable.ic_stat).setContentTitle("Watching $watching automation trigger${if (watching == 1) "" else "s"}")
        .setContentText("Needed by Android to react to screen, battery, charger, Wi-Fi and headset events")
        .setOngoing(true).setSilent(true).setContentIntent(openApp(ctx, 3))
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).build()
}
