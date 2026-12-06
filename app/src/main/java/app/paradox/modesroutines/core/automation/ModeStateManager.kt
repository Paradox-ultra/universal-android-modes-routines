package app.paradox.modesroutines.core.automation

import app.paradox.modesroutines.core.common.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Reads and writes device settings in normalised units (see [SettingKey]). */
interface SettingsDevice {
    fun read(key: SettingKey): Int?
    fun write(key: SettingKey, value: Int): ActionResult

    /** True if [current] is what the device reports after writing [desired] (accounts for rounding). */
    fun matches(key: SettingKey, current: Int, desired: Int): Boolean = current == desired

    /**
     * Device-native value (e.g. raw brightness 0..255/4095, volume step index) used for the restore
     * baseline so restoring is lossless. Defaults to the normalised value.
     */
    fun readRaw(key: SettingKey): Int? = read(key)
    fun writeRaw(key: SettingKey, raw: Int): ActionResult = write(key, raw)
}

/**
 * One row per (mode, setting). [applied] = this mode currently owns the setting on the device.
 * [previousValue] = the user's value before any mode touched the setting (the restore baseline).
 * [desiredValue] = what this mode wants; kept for suppressed (lower-priority) modes so ownership can be handed over.
 */
data class SettingRecord(
    val modeId: Long,
    val key: SettingKey,
    val previousValue: Int?,
    val desiredValue: Int,
    val applied: Boolean,
)

interface ModeStateStore {
    suspend fun getMode(id: Long): ModeDef?
    suspend fun activeModes(): List<ModeDef>
    suspend fun allModes(): List<ModeDef>
    suspend fun setActive(id: Long, active: Boolean, at: Long?)
    suspend fun records(): List<SettingRecord>
    suspend fun upsertRecord(r: SettingRecord)
    suspend fun deleteRecords(modeId: Long)
}

data class ModeChangeReport(
    val modeId: Long,
    val modeName: String,
    val activated: Boolean,
    val changed: Boolean,
    val applied: List<String> = emptyList(),
    val skipped: List<String> = emptyList(),
    val failures: List<ActionResult.Failure> = emptyList(),
) {
    val ok get() = failures.isEmpty()
}

/**
 * Centralised Mode State Manager.
 *
 * Guarantees:
 * - Only one mode owns a setting at a time; the highest priority active mode wins (ties: most recent).
 * - The pre-mode baseline is remembered once and handed along when ownership changes.
 * - On deactivation a setting is restored only if the device still shows the value the mode applied,
 *   so newer manual changes by the user are never overwritten.
 * - State is persisted step by step; [recover] repairs half-finished transitions after a crash or reboot.
 */
class ModeStateManager(
    private val store: ModeStateStore,
    private val device: SettingsDevice,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    suspend fun activate(id: Long): ModeChangeReport = mutex.withLock { activateLocked(id) }

    suspend fun deactivate(id: Long): ModeChangeReport = mutex.withLock { deactivateLocked(id, forceInactive = false) }

    suspend fun toggle(id: Long): ModeChangeReport = mutex.withLock {
        val mode = store.getMode(id)
        if (mode?.active == true) deactivateLocked(id, false) else activateLocked(id)
    }

    /** Restores settings for modes that have records but are not marked active (interrupted deactivation). */
    suspend fun recover(): List<ModeChangeReport> = mutex.withLock {
        val active = store.activeModes().map { it.id }.toSet()
        store.records().map { it.modeId }.distinct().filter { it !in active }
            .map { deactivateLocked(it, forceInactive = true) }
    }


    /**
     * Startup/boot reconciliation: compares ownership records of active modes with the real device.
     * A setting that no longer shows the mode's value was changed by the user, Android or another app,
     * so ownership is released and it will never be "restored" over that change.
     */
    suspend fun reconcile(): List<ReconcileDecision> = mutex.withLock {
        val active = store.activeModes().associateBy { it.id }
        val decisions = mutableListOf<ReconcileDecision>()
        for (r in store.records()) {
            val mode = active[r.modeId] ?: continue
            if (!r.applied) continue
            val current = device.read(r.key)
            when {
                current == null -> decisions += ReconcileDecision(mode.name, r.key, ReconcileAction.UNREADABLE,
                    "${r.key.label} could not be read; it will not be restored automatically")
                // Android forces the ringer silent while DND is in alarms-only/total silence: not an external change.
                r.key == SettingKey.RINGER_MODE && current == 0 && device.read(SettingKey.DND).let { it == 2 || it == 3 } ->
                    decisions += ReconcileDecision(mode.name, r.key, ReconcileAction.KEPT, "Ringer silenced by Do Not Disturb")
                !device.matches(r.key, current, r.desiredValue) -> {
                    store.upsertRecord(r.copy(applied = false, previousValue = null))
                    decisions += ReconcileDecision(mode.name, r.key, ReconcileAction.RELEASED,
                        "${r.key.label} is now ${r.key.format(current)} (changed outside the mode); ownership released")
                }
                else -> decisions += ReconcileDecision(mode.name, r.key, ReconcileAction.KEPT, "${r.key.label} still ${r.key.format(current)}")
            }
        }
        decisions
    }

    private suspend fun activateLocked(id: Long): ModeChangeReport {
        val mode = store.getMode(id)
            ?: return ModeChangeReport(id, "Unknown mode", true, false, failures = listOf(ActionResult.Failure("Mode no longer exists")))
        if (mode.active) return ModeChangeReport(id, mode.name, true, false, skipped = listOf("Already active"))
        if (!mode.enabled) return ModeChangeReport(id, mode.name, true, false, skipped = listOf("Mode is disabled"))

        val active = store.activeModes().associateBy { it.id }
        val records = store.records()
        val applied = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val failures = mutableListOf<ActionResult.Failure>()
        // Device writes made in this activation, for rollback if persisting state fails.
        val undo = mutableListOf<Pair<SettingKey, Int?>>()
        val written = mutableListOf<Pair<SettingKey, Int>>()

        try {
            // Fixed order (enum order): ringer mode is applied before DND, because changing the ringer
            // can switch Do Not Disturb off on many Android versions.
            for ((key, value) in mode.config.settings.entries.sortedBy { it.key.ordinal }.map { it.key to it.value }) {
                val owner = records.firstOrNull { it.key == key && it.applied && it.modeId in active }
                val ownerMode = owner?.let { active[it.modeId] }
                if (ownerMode != null && ownerMode.priority > mode.priority) {
                    store.upsertRecord(SettingRecord(id, key, null, value, applied = false))
                    skipped += "${key.label}: kept by higher-priority mode \"${ownerMode.name}\""
                    continue
                }
                val rawBefore = device.readRaw(key)
                val baseline = if (owner != null) owner.previousValue else rawBefore
                when (val r = device.write(key, value)) {
                    is ActionResult.Success -> {
                        undo += key to rawBefore
                        if (owner != null) store.upsertRecord(owner.copy(applied = false))
                        store.upsertRecord(SettingRecord(id, key, baseline, value, applied = true))
                        written += key to value
                        applied += "${key.label} → ${key.format(value)}" + (ownerMode?.let { " (overrides \"${it.name}\")" } ?: "")
                    }
                    // A failed write never creates ownership.
                    is ActionResult.Failure -> failures += r.copy(reason = "${key.label}: ${r.reason}")
                    is ActionResult.Skipped -> skipped += "${key.label}: ${r.reason}"
                }
            }
            // Post-verification: a later write (or the system) may have undone an earlier one.
            for ((key, value) in written) {
                val now = device.read(key) ?: continue
                val dnd = mode.config.settings[SettingKey.DND]
                if (key == SettingKey.RINGER_MODE && (dnd == 2 || dnd == 3) && now == 0) {
                    skipped += "Ringer mode: Android keeps the ringer silent while DND is in ${SettingKey.DND.format(dnd)}"
                    continue
                }
                if (!device.matches(key, now, value)) {
                    applied.removeAll { it.startsWith("${key.label} →") }
                    // Not actually applied: release ownership so nothing is "restored" later.
                    store.records().firstOrNull { it.modeId == id && it.key == key }?.let { store.upsertRecord(it.copy(applied = false, previousValue = null)) }
                    failures += ActionResult.Failure(
                        "${key.label}: reverted by the system after being applied (now ${key.format(now)})",
                        "Another setting in this mode or the system overrode it; check DND/ringer combinations",
                    )
                }
            }
            store.setActive(id, true, clock())
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // Storage failed after device writes: undo them so device state and records stay consistent.
            undo.asReversed().forEach { (k, raw) -> if (raw != null) device.writeRaw(k, raw) }
            runCatching { store.deleteRecords(id) }
            runCatching { store.setActive(id, false, null) }
            return ModeChangeReport(id, mode.name, true, false, failures = listOf(ActionResult.Failure(
                "Could not save mode state (${e.javaClass.simpleName}); ${undo.size} change(s) rolled back", "Try again; free up storage if the phone is full")))
        }
        return ModeChangeReport(id, mode.name, true, true, applied, skipped, failures)
    }

    private suspend fun deactivateLocked(id: Long, forceInactive: Boolean): ModeChangeReport {
        val mode = store.getMode(id)
        val name = mode?.name ?: "Deleted mode"
        if (!forceInactive && mode?.active != true) return ModeChangeReport(id, name, false, false, skipped = listOf("Not active"))

        val records = store.records()
        // Restore in reverse order of application (LIFO): DND is lifted before the ringer is checked,
        // because Android forces the ringer to silent while DND is in alarms-only/total-silence.
        val mine = records.filter { it.modeId == id }.sortedByDescending { it.key.ordinal }
        // Mark inactive first: if we crash mid-way, recover() finishes the restoration. Restoring is
        // idempotent: a value already restored no longer matches the mode's value and is left alone.
        try {
            store.setActive(id, false, null)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            return ModeChangeReport(id, name, false, false, failures = listOf(ActionResult.Failure(
                "Could not save mode state (${e.javaClass.simpleName}); nothing was changed", "Try again")))
        }
        val active = store.activeModes().filter { it.id != id }.associateBy { it.id }

        val applied = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val failures = mutableListOf<ActionResult.Failure>()

        for (r in mine) {
            if (!r.applied) continue
            val current = device.read(r.key)
            if (current == null) {
                skipped += "${r.key.label}: could not be read, left as is"
                continue
            }
            if (!device.matches(r.key, current, r.desiredValue)) {
                skipped += "${r.key.label}: changed manually to ${r.key.format(current)}, left as is"
                continue
            }
            val successor = records
                .filter { it.key == r.key && it.modeId != id && it.modeId in active }
                .maxWithOrNull(compareBy({ active.getValue(it.modeId).priority }, { active.getValue(it.modeId).activatedAt ?: 0L }))
            val target = successor?.desiredValue ?: r.previousValue
            if (target == null) {
                skipped += "${r.key.label}: previous value unknown, left as is"
                continue
            }
            val res = if (successor != null) device.write(r.key, target) else device.writeRaw(r.key, target)
            when (res) {
                is ActionResult.Success -> {
                    if (successor != null) {
                        store.upsertRecord(successor.copy(applied = true, previousValue = r.previousValue))
                        applied += "${r.key.label} → ${r.key.format(target)} (now from \"${active.getValue(successor.modeId).name}\")"
                    } else {
                        applied += "${r.key.label} restored" + (device.read(r.key)?.let { " to ${r.key.format(it)}" } ?: "")
                    }
                }
                is ActionResult.Failure -> failures += res.copy(reason = "Restore ${r.key.label}: ${res.reason}")
                is ActionResult.Skipped -> skipped += "${r.key.label}: ${res.reason}"
            }
        }
        runCatching { store.deleteRecords(id) } // if this fails, recover() retries; restoring is idempotent
        return ModeChangeReport(id, name, false, true, applied, skipped, failures)
    }
}

enum class ReconcileAction { KEPT, RELEASED, UNREADABLE }

data class ReconcileDecision(val modeName: String, val key: SettingKey, val action: ReconcileAction, val message: String)