package app.paradox.modesroutines

import app.paradox.modesroutines.core.automation.*
import app.paradox.modesroutines.core.common.*
import java.time.LocalDateTime

class FakeContext(
    override var now: LocalDateTime = LocalDateTime.of(2026, 12, 7, 12, 0), // Monday
    override var batteryPercent: Int = 50,
    override var isCharging: Boolean = false,
    override var wifiConnected: Boolean = false,
    override var wifiSsid: String? = null,
    override var cellularConnected: Boolean = false,
    override var headphonesConnected: Boolean = false,
    override var connectedBluetooth: Set<String> = emptySet(),
    override var activeModeIds: Set<Long> = emptySet(),
    val vars: MutableMap<String, String> = mutableMapOf(),
) : ConditionContext {
    override fun variable(name: String) = vars[name]
}

/** In-memory device; can be told to deny a setting (simulating a missing permission) for failure-path tests. */
class FakeDevice(initial: Map<SettingKey, Int> = emptyMap()) : SettingsDevice {
    val values = initial.toMutableMap()
    val denied = mutableSetOf<SettingKey>()
    val unreadable = mutableSetOf<SettingKey>()
    val writes = mutableListOf<Pair<SettingKey, Int>>()
    /** Side effects after a write, e.g. Android turning DND off when the ringer mode changes. */
    val sideEffects = mutableMapOf<SettingKey, (FakeDevice) -> Unit>()
    override fun read(key: SettingKey) = if (key in unreadable) null else values[key]
    override fun write(key: SettingKey, value: Int): ActionResult {
        if (key in denied) return ActionResult.Failure("Permission denied", "Grant it", AppPermission.WRITE_SETTINGS)
        values[key] = value; writes += key to value
        sideEffects[key]?.invoke(this)
        return ActionResult.Success("ok")
    }
}

class FakeModeStore(modes: List<ModeDef>) : ModeStateStore {
    val modes = modes.associateBy { it.id }.toMutableMap()
    val records = mutableMapOf<Pair<Long, SettingKey>, SettingRecord>()
    private var t = 0L
    /** Simulated storage failure (e.g. disk full) for upserts / active-flag updates. */
    var failUpsert = false
    var failSetActive = false
    override suspend fun getMode(id: Long) = modes[id]
    override suspend fun activeModes() = modes.values.filter { it.active }
    override suspend fun allModes() = modes.values.toList()
    override suspend fun setActive(id: Long, active: Boolean, at: Long?) {
        if (failSetActive) throw java.io.IOException("disk full")
        modes[id]?.let { modes[id] = it.copy(active = active, activatedAt = if (active) ++t else null) }
    }
    override suspend fun records() = records.values.toList()
    override suspend fun upsertRecord(r: SettingRecord) { if (failUpsert) throw java.io.IOException("disk full"); records[r.modeId to r.key] = r }
    override suspend fun deleteRecords(modeId: Long) { records.keys.removeAll { it.first == modeId } }
}

fun mode(id: Long, priority: Int, vararg settings: Pair<SettingKey, Int>, triggersOn: List<Trigger> = emptyList()) =
    ModeDef(id, "M$id", "", "⭐", 0, priority, true, ModeConfig(settings.toMap(), activationTriggers = triggersOn), false, null)
