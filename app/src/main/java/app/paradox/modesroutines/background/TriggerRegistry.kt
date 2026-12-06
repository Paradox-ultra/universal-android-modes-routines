package app.paradox.modesroutines.background

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import app.paradox.modesroutines.Graph
import app.paradox.modesroutines.core.device.Notifier
import app.paradox.modesroutines.core.automation.*
import app.paradox.modesroutines.core.common.*
import java.time.LocalDateTime
import java.time.ZoneId

/** Wakes persisted routine runs (long waits and the crash watchdog). */
class AlarmRunScheduler(private val ctx: Context) : RunScheduler {
    override fun scheduleResume(runId: String, atMillis: Long, exact: Boolean) = AlarmScheduler.scheduleOneShot(ctx, "run:$runId", atMillis, exact)
    override fun cancelResume(runId: String) = AlarmScheduler.cancel(ctx, "run:$runId")
}

/** Schedules time-based triggers with AlarmManager. Exact when permitted, otherwise inexact (documented degradation). */
object AlarmScheduler {
    private const val PREFS = "alarms"

    private fun pending(ctx: Context, key: String, flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        ctx, key.hashCode(), Intent(ctx, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION).putExtra("target", key),
        flags or PendingIntent.FLAG_IMMUTABLE,
    )

    fun canExact(ctx: Context) = Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun scheduleOneShot(ctx: Context, key: String, atMillis: Long, exact: Boolean = true) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pending(ctx, key, PendingIntent.FLAG_UPDATE_CURRENT)!!
        try {
            if (exact && canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
        }
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().putLong(key, atMillis).apply()
    }

    fun cancel(ctx: Context, key: String) {
        pending(ctx, key, PendingIntent.FLAG_NO_CREATE)?.let { ctx.getSystemService(AlarmManager::class.java).cancel(it); it.cancel() }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(key).apply()
    }

    fun scheduled(ctx: Context): Map<String, Long> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()

    fun nextFireMillis(t: Trigger, now: LocalDateTime = LocalDateTime.now()): Long? {
        val zone = ZoneId.systemDefault()
        return when (t) {
            is TimeTrigger -> t.nextFire(now).atZone(zone).toInstant().toEpochMilli()
            is DateTimeTrigger -> t.epochMillis.takeIf { it > System.currentTimeMillis() }
            is IntervalTrigger -> System.currentTimeMillis() + t.minutes.coerceAtLeast(1) * 60_000L
            else -> null
        }
    }

    /** Re-creates alarms for every enabled time-based trigger; removes stale ones. */
    fun sync(ctx: Context, wanted: Map<String, Trigger>) {
        val existing = scheduled(ctx)
        existing.keys.filter { !it.startsWith("auto:") && !it.startsWith("run:") && it !in wanted }.forEach { cancel(ctx, it) }
        for ((key, trigger) in wanted) {
            // Keep a still-pending interval alarm instead of pushing it forward on every sync.
            val prev = existing[key]
            if (trigger is IntervalTrigger && prev != null && prev > System.currentTimeMillis()) continue
            val at = nextFireMillis(trigger) ?: run { cancel(ctx, key); null } ?: continue
            scheduleOneShot(ctx, key, at)
        }
    }
}

/**
 * Trigger Registry: inspects all enabled routines/modes and registers exactly the platform listeners needed.
 * Nothing runs in the background when no automation needs it.
 */
object TriggerRegistry {
    @Volatile var notificationTriggersActive = false
        private set
    @Volatile var listenerTriggerCount = 0
        private set
    /** Last foreground-service start failure (shown in Battery & engine health), or null. */
    @Volatile var serviceStartError: String? = null
        private set
    @Volatile var lastSync: Long = 0
        private set

    suspend fun owners(): List<Pair<String, Trigger>> {
        val repo = Graph.repo
        val r = repo.enabledRoutines().flatMap { rt -> rt.triggers.mapIndexed { i, t -> TriggerKeys.routine(rt.id, i) to t } }
        val m = repo.enabledModes().flatMap { md ->
            md.config.activationTriggers.mapIndexed { i, t -> TriggerKeys.modeOn(md.id, i) to t } +
                md.config.deactivationTriggers.mapIndexed { i, t -> TriggerKeys.modeOff(md.id, i) to t }
        }
        return r + m
    }

    suspend fun sync(ctx: Context) {
        val all = owners()
        AlarmScheduler.sync(ctx, all.filter { it.second.mechanism() == TriggerMechanism.ALARM }.toMap())
        notificationTriggersActive = all.any { it.second is NotificationTrigger }
        listenerTriggerCount = all.count { it.second.mechanism() == TriggerMechanism.LISTENER_SERVICE }
        val intent = Intent(ctx, TriggerService::class.java)
        if (listenerTriggerCount > 0) {
            runCatching { ContextCompat.startForegroundService(ctx, intent) }
                .onSuccess { serviceStartError = null }
                .onFailure {
                    // e.g. ForegroundServiceStartNotAllowedException when started from the background.
                    serviceStartError = "${it.javaClass.simpleName}: ${it.message ?: "start refused"}"
                    android.util.Log.w("TriggerRegistry", "Cannot start listener service: $serviceStartError")
                    Notifier.alert(ctx, "fgs", "Event triggers paused",
                        "Android did not allow the trigger listener to start. Open the app once to resume screen, charger, battery, headset and Wi-Fi triggers.")
                }
        } else {
            ctx.stopService(intent)
            serviceStartError = null
        }
        lastSync = System.currentTimeMillis()
        Graph.names.refresh()
    }
}
