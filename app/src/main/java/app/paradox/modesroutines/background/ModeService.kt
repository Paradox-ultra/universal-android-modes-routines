package app.paradox.modesroutines.background

import android.content.Context
import android.content.Intent
import app.paradox.modesroutines.Graph
import app.paradox.modesroutines.core.automation.*
import app.paradox.modesroutines.core.common.ModeDef
import app.paradox.modesroutines.core.database.Repository
import app.paradox.modesroutines.core.device.Notifier
import app.paradox.modesroutines.integrations.standard.ForegroundTracker

/**
 * App-level wrapper around [ModeStateManager]: adds notifications, app launch, auto-deactivation alarms,
 * MODE_ACTIVATED/DEACTIVATED events, and an execution-history entry for each mode change.
 */
class ModeService(
    private val context: Context,
    private val repo: Repository,
    private val manager: ModeStateManager,
) : ModeController {

    override suspend fun activate(id: Long, reason: String, chainDepth: Int) = after(manager.activate(id), reason, chainDepth)
    override suspend fun deactivate(id: Long, reason: String, chainDepth: Int) = after(manager.deactivate(id), reason, chainDepth)
    override suspend fun toggle(id: Long, reason: String, chainDepth: Int) = after(manager.toggle(id), reason, chainDepth)

    private suspend fun after(r: ModeChangeReport, reason: String, chainDepth: Int): ModeChangeReport {
        if (!r.changed) return r
        val mode: ModeDef? = repo.getMode(r.modeId)
        if (r.activated && mode != null) {
            if (mode.config.showNotification) Notifier.showMode(context, mode)
            mode.config.autoDeactivateMinutes?.takeIf { it > 0 }?.let {
                AlarmScheduler.scheduleOneShot(context, TriggerKeys.autoOff(mode.id), System.currentTimeMillis() + it * 60_000L)
            }
            mode.config.launchPackage?.takeIf { it.isNotBlank() }?.let { pkg ->
                context.packageManager.getLaunchIntentForPackage(pkg)?.let { intent ->
                    if (ForegroundTracker.isForeground) runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    else Notifier.tapToOpen(context, "Open app for ${mode.name}", intent)
                }
            }
        } else {
            Notifier.hideMode(context, r.modeId)
            AlarmScheduler.cancel(context, TriggerKeys.autoOff(r.modeId))
        }
        val now = System.currentTimeMillis()
        val steps = r.applied.map { StepLog(it, StepStatus.SUCCESS, "Applied", at = now) } +
            r.skipped.map { StepLog(it, StepStatus.SKIPPED, "Skipped", at = now) } +
            r.failures.map { StepLog(it.reason, StepStatus.FAILED, it.reason, it.suggestedFix, at = now) }
        repo.record(ExecutionReport(
            routineId = null, routineName = "Mode: ${r.modeName} ${if (r.activated) "on" else "off"}", trigger = reason,
            startTime = now, endTime = now,
            status = when { r.failures.isEmpty() -> ExecStatus.SUCCESS; r.applied.isEmpty() -> ExecStatus.FAILED; else -> ExecStatus.PARTIAL },
            steps = steps, error = r.failures.firstOrNull()?.reason,
        ))
        TileUpdater.request(context)
        Graph.dispatch(TriggerEvent(
            if (r.activated) EventType.MODE_ACTIVATED else EventType.MODE_DEACTIVATED,
            mapOf("modeId" to r.modeId.toString(), "modeName" to r.modeName), chainDepth = chainDepth + 1,
        ))
        return r
    }

    /** Re-posts notifications for active modes (after reboot / app update). */
    suspend fun restoreNotifications() {
        repo.activeModes().filter { it.config.showNotification }.forEach { Notifier.showMode(context, it) }
    }
}
