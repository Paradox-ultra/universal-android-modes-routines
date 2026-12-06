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

        val written = mutableListOf<Pair<SettingKey, Int>>()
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
            val baseline = if (owner != null) owner.previousValue else device.readRaw(key)
            when (val r = device.write(key, value)) {
                is ActionResult.Success -> {
                    if (owner != null) store.upsertRecord(owner.copy(applied = false))
                    store.upsertRecord(SettingRecord(id, key, baseline, value, applied = true))
                    written += key to value
                    applied += "${key.label} → ${key.format(value)}" +
                        (ownerMode?.let { " (overrides \"${it.name}\")" } ?: "")
                }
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
                failures += ActionResult.Failure(
                    "${key.label}: reverted by the system after being applied (now ${key.format(now)})",
                    "Another setting in this mode or the system overrode it; check DND/ringer combinations",
                )
            }
        }
        store.setActive(id, true, clock())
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
        // Mark inactive first: if we crash mid-way, recover() finishes the restoration.
        store.setActive(id, false, null)
        val active = store.activeModes().filter { it.id != id }.associateBy { it.id }

        val applied = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val failures = mutableListOf<ActionResult.Failure>()

        for (r in mine) {
            if (!r.applied) continue
            val current = device.read(r.key)
            val untouched = current == null || device.matches(r.key, current, r.desiredValue)
            if (!untouched) {
                skipped += "${r.key.label}: changed manually to ${r.key.format(current!!)}, left as is"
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
        store.deleteRecords(id)
        return ModeChangeReport(id, name, false, true, applied, skipped, failures)
    }
}
