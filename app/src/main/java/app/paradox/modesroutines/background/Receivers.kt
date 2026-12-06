package app.paradox.modesroutines.background

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import app.paradox.modesroutines.Graph
import app.paradox.modesroutines.core.automation.EventType
import app.paradox.modesroutines.core.automation.TriggerEvent
import app.paradox.modesroutines.core.common.AppPermission
import app.paradox.modesroutines.core.device.Notifier
import app.paradox.modesroutines.core.permissions.PermissionCenter
import app.paradox.modesroutines.core.automation.requiredPermissions
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Runs [block] in the app scope while keeping the broadcast alive (goAsync) for up to ~9 s. */
private fun BroadcastReceiver.async(block: suspend () -> Unit) {
    val pending = goAsync()
    Graph.scope.launch {
        try { withTimeoutOrNull(9_000) { block() } } finally { pending.finish() }
    }
}

/** Boot / update / clock changes: restore registrations, re-evaluate modes, check permissions. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Graph.init(context)
        async {
            Graph.modeService.recoverAndReconcile(intent.action?.substringAfterLast('.') ?: "Boot")
            Graph.modeService.restoreNotifications()
            Graph.scope.launch { Graph.engine.recoverRuns("after ${intent.action?.substringAfterLast('.') ?: "boot"}") }
            TriggerRegistry.sync(context)
            PermissionMonitor.check(context)
            if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == "android.intent.action.QUICKBOOT_POWERON") {
                Graph.dispatch(TriggerEvent(EventType.BOOT))
            }
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val target = intent.getStringExtra("target") ?: return
        context.getSharedPreferences("alarms", Context.MODE_PRIVATE).edit().remove(target).apply()
        // Routines may wait for minutes: run them in the app scope, never inside the short goAsync window.
        if (target.startsWith("run:")) {
            Graph.scope.launch { Graph.engine.resume(target.removePrefix("run:"), "alarm") }
            return
        }
        Graph.dispatch(TriggerEvent(EventType.ALARM, mapOf("target" to target)))
        async { TriggerRegistry.sync(context) } // schedule the next occurrence
    }
    companion object { const val ACTION = "app.paradox.modesroutines.ALARM" }
}

/** Bluetooth ACL broadcasts are exempt from implicit-broadcast limits, so no service is needed. */
class BluetoothReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val connected = when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> true
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> false
            else -> return
        }
        val canName = Build.VERSION.SDK_INT < 31 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        @Suppress("DEPRECATION")
        val device: BluetoothDevice? = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        val name = if (canName) runCatching { device?.name }.getOrNull() else null
        val key = name ?: device?.address ?: "unknown"
        val rt = Graph.runtime
        rt.connectedBluetooth = if (connected) rt.connectedBluetooth + key else rt.connectedBluetooth - key
        Graph.dispatch(TriggerEvent(if (connected) EventType.BLUETOOTH_CONNECTED else EventType.BLUETOOTH_DISCONNECTED,
            buildMap { name?.let { put("name", it) } }))
    }
}

/** "Turn off" button on the active-mode notification. */
class ModeActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("modeId", -1)
        if (intent.action == ACTION_DEACTIVATE && id > 0) async { Graph.modeService.deactivate(id, "Notification button", 0) }
    }
    companion object { const val ACTION_DEACTIVATE = "app.paradox.modesroutines.DEACTIVATE_MODE" }
}

/**
 * Notification trigger. Content is matched in memory only and is never stored, logged or uploaded.
 * Does nothing unless at least one enabled routine uses a notification trigger.
 */
class EventNotificationListener : NotificationListenerService() {
    /** The system can unbind listeners (e.g. after an update or low memory); ask to be rebound. */
    override fun onListenerDisconnected() {
        runCatching { requestRebind(ComponentName(this, EventNotificationListener::class.java)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!TriggerRegistry.notificationTriggersActive || sbn.packageName == packageName || sbn.isOngoing) return
        val extras = sbn.notification.extras
        val text = listOfNotNull(extras.getCharSequence("android.title"), extras.getCharSequence("android.text"),
            extras.getCharSequence("android.bigText")).joinToString(" ")
        Graph.dispatch(TriggerEvent(EventType.NOTIFICATION, mapOf("package" to sbn.packageName), sensitiveText = text))
    }
}

/** Quick Settings tile toggling the mode chosen in Settings (default: highest-priority mode). */
class ModeTileService : TileService() {
    override fun onStartListening() = refresh()

    override fun onClick() {
        Graph.scope.launch {
            val id = resolveModeId() ?: return@launch
            Graph.modeService.toggle(id, "Quick Settings tile", 0)
            refresh()
        }
    }

    private suspend fun resolveModeId(): Long? {
        val modes = Graph.repo.allModes().filter { it.enabled }
        return modes.firstOrNull { it.id == Graph.prefs.tileModeId }?.id ?: modes.firstOrNull()?.id
    }

    private fun refresh() {
        Graph.scope.launch {
            val id = resolveModeId()
            val mode = id?.let { Graph.repo.getMode(it) }
            val tile = qsTile ?: return@launch
            tile.label = mode?.name ?: "No modes"
            tile.state = when { mode == null -> Tile.STATE_UNAVAILABLE; mode.active -> Tile.STATE_ACTIVE; else -> Tile.STATE_INACTIVE }
            if (Build.VERSION.SDK_INT >= 29) tile.subtitle = if (mode?.active == true) "On" else "Off"
            tile.updateTile()
        }
    }
}

object TileUpdater {
    fun request(ctx: Context) = runCatching {
        TileService.requestListeningState(ctx, ComponentName(ctx, ModeTileService::class.java))
    }
}

/** Detects permissions revoked since the last check and warns about affected automations. */
object PermissionMonitor {
    suspend fun check(ctx: Context) {
        val now = PermissionCenter.snapshot(ctx)
        val before = Graph.repo.permissionStates().associate { it.permissionId to it.granted }
        val revoked = now.filter { (p, granted) -> !granted && before[p.name] == true }.keys
        now.forEach { (p, g) -> Graph.repo.savePermissionState(p.name, g) }
        // Any permission change can change which listeners may run: reconcile registrations.
        if (now.any { (p, g) -> before[p.name] != null && before[p.name] != g }) TriggerRegistry.sync(ctx)
        if (revoked.isEmpty()) return
        val affected = Graph.repo.enabledRoutines().filter { r -> r.requiredPermissions().any { it in revoked } }
        val modes = Graph.repo.allModes().filter { m -> m.config.requiredPermissions().any { it in revoked } }
        if (affected.isEmpty() && modes.isEmpty()) return
        Notifier.alert(ctx, "revoked", "Permission revoked: ${revoked.joinToString { it.title }}",
            "Affected: " + (affected.map { it.name } + modes.map { "${it.name} (mode)" }).joinToString() +
                ". Open Permission Center to fix.")
    }

    fun missingFor(ctx: Context, perms: Set<AppPermission>) =
        perms.filter { PermissionCenter.isApplicable(it) && !PermissionCenter.isGranted(ctx, it) }
}
