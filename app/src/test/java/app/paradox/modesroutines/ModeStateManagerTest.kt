package app.paradox.modesroutines

import app.paradox.modesroutines.core.automation.ModeStateManager
import app.paradox.modesroutines.core.automation.ReconcileAction
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import app.paradox.modesroutines.core.automation.SettingsDevice
import app.paradox.modesroutines.core.common.ActionResult
import app.paradox.modesroutines.core.common.SettingKey
import app.paradox.modesroutines.core.common.SettingKey.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ModeStateManagerTest {

    @Test fun activateAppliesAndDeactivateRestores() = runTest {
        val dev = FakeDevice(mapOf(BRIGHTNESS to 70, DND to 0))
        val store = FakeModeStore(listOf(mode(1, 50, BRIGHTNESS to 10, DND to 3)))
        val m = ModeStateManager(store, dev)
        val r = m.activate(1)
        assertTrue(r.changed); assertTrue(r.ok)
        assertEquals(10, dev.values[BRIGHTNESS]); assertEquals(3, dev.values[DND])
        assertTrue(store.modes[1]!!.active)
        m.deactivate(1)
        assertEquals(70, dev.values[BRIGHTNESS]); assertEquals(0, dev.values[DND])
        assertFalse(store.modes[1]!!.active)
        assertTrue(store.records.isEmpty())
    }

    @Test fun manualChangeIsNotOverwritten() = runTest {
        val dev = FakeDevice(mapOf(BRIGHTNESS to 70))
        val store = FakeModeStore(listOf(mode(1, 50, BRIGHTNESS to 10)))
        val m = ModeStateManager(store, dev)
        m.activate(1)
        dev.values[BRIGHTNESS] = 55 // user moved the slider
        val r = m.deactivate(1)
        assertEquals(55, dev.values[BRIGHTNESS])
        assertTrue(r.skipped.any { "manually" in it })
    }

    @Test fun higherPriorityKeepsSettingAndHandsOverOnDeactivate() = runTest {
        val dev = FakeDevice(mapOf(BRIGHTNESS to 70))
        val store = FakeModeStore(listOf(mode(1, 80, BRIGHTNESS to 10), mode(2, 20, BRIGHTNESS to 40)))
        val m = ModeStateManager(store, dev)
        m.activate(1)
        val low = m.activate(2) // conflict: lower priority must not overwrite
        assertEquals(10, dev.values[BRIGHTNESS])
        assertTrue(low.skipped.any { "higher-priority" in it })
        m.deactivate(1) // ownership passes to mode 2
        assertEquals(40, dev.values[BRIGHTNESS])
        m.deactivate(2) // baseline restored
        assertEquals(70, dev.values[BRIGHTNESS])
    }

    @Test fun newerHigherPriorityOverridesAndRestoresPrevious() = runTest {
        val dev = FakeDevice(mapOf(MEDIA_VOLUME to 30))
        val store = FakeModeStore(listOf(mode(1, 10, MEDIA_VOLUME to 50), mode(2, 90, MEDIA_VOLUME to 80)))
        val m = ModeStateManager(store, dev)
        m.activate(1); assertEquals(50, dev.values[MEDIA_VOLUME])
        m.activate(2); assertEquals(80, dev.values[MEDIA_VOLUME])
        m.deactivate(2); assertEquals(50, dev.values[MEDIA_VOLUME])
        m.deactivate(1); assertEquals(30, dev.values[MEDIA_VOLUME])
    }

    @Test fun permissionFailureIsReportedNotHidden() = runTest {
        val dev = FakeDevice(mapOf(BRIGHTNESS to 70, MEDIA_VOLUME to 20)).apply { denied += BRIGHTNESS }
        val store = FakeModeStore(listOf(mode(1, 50, BRIGHTNESS to 10, MEDIA_VOLUME to 60)))
        val r = ModeStateManager(store, dev).activate(1)
        assertEquals(1, r.failures.size)
        assertTrue(r.failures[0].reason.contains("Brightness"))
        assertEquals(70, dev.values[BRIGHTNESS]); assertEquals(60, dev.values[MEDIA_VOLUME])
    }

    @Test fun recoverRestoresAfterInterruptedDeactivation() = runTest {
        val dev = FakeDevice(mapOf(BRIGHTNESS to 70))
        val store = FakeModeStore(listOf(mode(1, 50, BRIGHTNESS to 10)))
        val m = ModeStateManager(store, dev)
        m.activate(1)
        store.setActive(1, false, null) // simulate a crash right after marking inactive
        m.recover()
        assertEquals(70, dev.values[BRIGHTNESS])
        assertTrue(store.records.isEmpty())
    }

    /** Regression (found on the Android 17 emulator): changing the ringer turned DND back off. */
    @Test fun ringerIsAppliedBeforeDnd() = runTest {
        val dev = FakeDevice(mapOf(DND to 0, RINGER_MODE to 2)).apply { sideEffects[RINGER_MODE] = { it.values[DND] = 0 } }
        // Insertion order puts DND first, like the Sleep preset.
        val store = FakeModeStore(listOf(mode(1, 50, DND to 3, RINGER_MODE to 1)))
        val r = ModeStateManager(store, dev).activate(1)
        assertEquals(3, dev.values[DND]); assertEquals(1, dev.values[RINGER_MODE])
        assertTrue(r.ok)
    }

    @Test fun settingRevertedAfterApplyIsReportedAsFailure() = runTest {
        // Timeout write knocks brightness back: post-verification must catch it.
        val dev = FakeDevice(mapOf(BRIGHTNESS to 70, SCREEN_TIMEOUT to 60)).apply { sideEffects[SCREEN_TIMEOUT] = { it.values[BRIGHTNESS] = 70 } }
        val store = FakeModeStore(listOf(mode(1, 50, BRIGHTNESS to 10, SCREEN_TIMEOUT to 30)))
        val r = ModeStateManager(store, dev).activate(1)
        assertEquals(1, r.failures.size)
        assertTrue(r.failures[0].reason.contains("reverted"))
        assertTrue(r.applied.none { it.startsWith("Brightness") })
    }

    /** Models Android: DND alarms-only/none forces the ringer silent; lifting DND restores the last ringer. */
    private fun androidLikeDevice() = FakeDevice(mapOf(DND to 0, RINGER_MODE to 2)).apply {
        var external = 2
        sideEffects[RINGER_MODE] = { d -> external = d.values[RINGER_MODE]!!; if (d.values[DND] in 2..3) d.values[RINGER_MODE] = 0 }
        sideEffects[DND] = { d -> d.values[RINGER_MODE] = if (d.values[DND] in 2..3) 0 else external }
    }

    /** Regression (Android 17 emulator): ringer stayed on vibrate after the mode was turned off. */
    @Test fun dndAndRingerRestoreInReverseOrder() = runTest {
        val dev = androidLikeDevice()
        val store = FakeModeStore(listOf(mode(1, 50, DND to 3, RINGER_MODE to 1)))
        val m = ModeStateManager(store, dev)
        val on = m.activate(1)
        assertEquals(3, dev.values[DND]); assertEquals(0, dev.values[RINGER_MODE])
        assertTrue("expected platform behaviour is a note, not a failure", on.ok)
        m.deactivate(1)
        assertEquals(0, dev.values[DND]); assertEquals(2, dev.values[RINGER_MODE])
    }

    /** Baseline is kept in raw device units so restoring is lossless. */
    @Test fun restoreUsesRawBaseline() = runTest {
        val dev = object : SettingsDevice {
            var raw = 200 // 0..255
            override fun read(key: SettingKey) = Math.round(raw * 100f / 255)
            override fun write(key: SettingKey, value: Int): ActionResult { raw = Math.round(value * 255f / 100); return ActionResult.Success("") }
            override fun readRaw(key: SettingKey) = raw
            override fun writeRaw(key: SettingKey, raw: Int): ActionResult { this.raw = raw; return ActionResult.Success("") }
            override fun matches(key: SettingKey, current: Int, desired: Int) = kotlin.math.abs(current - desired) <= 2
        }
        val m = ModeStateManager(FakeModeStore(listOf(mode(1, 50, BRIGHTNESS to 10))), dev)
        m.activate(1); assertEquals(26, dev.raw)
        m.deactivate(1); assertEquals(200, dev.raw)
    }

    // ---------------------------------------------------------------- P0-03

    @Test fun reconcileReleasesSettingsChangedOutsideTheMode() = runTest {
        val dev = FakeDevice(mapOf(BRIGHTNESS to 70, MEDIA_VOLUME to 20))
        val store = FakeModeStore(listOf(mode(1, 50, BRIGHTNESS to 10, MEDIA_VOLUME to 60)))
        val m = ModeStateManager(store, dev)
        m.activate(1)
        dev.values[BRIGHTNESS] = 90 // changed while the app process was dead
        val decisions = m.reconcile()
        assertEquals(ReconcileAction.RELEASED, decisions.single { it.key == BRIGHTNESS }.action)
        assertEquals(ReconcileAction.KEPT, decisions.single { it.key == MEDIA_VOLUME }.action)
        m.deactivate(1)
        assertEquals(90, dev.values[BRIGHTNESS]) // never restored over the external change
        assertEquals(20, dev.values[MEDIA_VOLUME])
    }

    /** Regression (emulator): reconcile treated the DND-forced silent ringer as a manual change. */
    @Test fun reconcileKeepsRingerSilencedByDnd() = runTest {
        val dev = androidLikeDevice()
        val m = ModeStateManager(FakeModeStore(listOf(mode(1, 50, DND to 3, RINGER_MODE to 1))), dev)
        m.activate(1)
        assertEquals(ReconcileAction.KEPT, m.reconcile().single { it.key == RINGER_MODE }.action)
        m.deactivate(1)
        assertEquals(0, dev.values[DND]); assertEquals(2, dev.values[RINGER_MODE])
    }

    @Test fun unreadableSettingIsNotRestoredBlindly() = runTest {
        val dev = FakeDevice(mapOf(BRIGHTNESS to 70))
        val store = FakeModeStore(listOf(mode(1, 50, BRIGHTNESS to 10)))
        val m = ModeStateManager(store, dev)
        m.activate(1)
        dev.values[BRIGHTNESS] = 55; dev.unreadable += BRIGHTNESS
        val r = m.deactivate(1)
        assertEquals(55, dev.values[BRIGHTNESS])
        assertTrue(r.skipped.any { "could not be read" in it })
        assertEquals(ReconcileAction.UNREADABLE, run { m.activate(1); m.reconcile().single().action })
    }

    @Test fun storageFailureRollsBackDeviceWrites() = runTest {
        val dev = FakeDevice(mapOf(BRIGHTNESS to 70, DND to 0))
        val store = FakeModeStore(listOf(mode(1, 50, BRIGHTNESS to 10, DND to 1))).apply { failSetActive = true }
        val r = ModeStateManager(store, dev).activate(1)
        assertFalse(r.changed)
        assertTrue(r.failures.single().reason.contains("rolled back"))
        assertEquals(70, dev.values[BRIGHTNESS]); assertEquals(0, dev.values[DND])
        assertTrue(store.records.isEmpty())
        assertFalse(store.modes[1]!!.active)
    }

    @Test fun failedRecordWriteCreatesNoOwnership() = runTest {
        val dev = FakeDevice(mapOf(BRIGHTNESS to 70))
        val store = FakeModeStore(listOf(mode(1, 50, BRIGHTNESS to 10))).apply { failUpsert = true }
        val r = ModeStateManager(store, dev).activate(1)
        assertFalse(r.changed)
        assertEquals(70, dev.values[BRIGHTNESS])
        assertTrue(store.records.isEmpty())
    }

    @Test fun permissionRevokedBetweenActivationsNeverCreatesOwnership() = runTest {
        val dev = FakeDevice(mapOf(BRIGHTNESS to 70, MEDIA_VOLUME to 20))
        val store = FakeModeStore(listOf(mode(1, 50, BRIGHTNESS to 10), mode(2, 90, BRIGHTNESS to 40, MEDIA_VOLUME to 80)))
        val m = ModeStateManager(store, dev)
        m.activate(1)
        dev.denied += BRIGHTNESS // permission revoked
        val r = m.activate(2)
        assertEquals(1, r.failures.size)
        assertEquals(10, dev.values[BRIGHTNESS])
        assertNull(store.records[2L to BRIGHTNESS]?.takeIf { it.applied })
        assertTrue(store.records[1L to BRIGHTNESS]!!.applied) // mode 1 still owns it
    }

    @Test fun equalPriorityNewestWinsDeterministically() = runTest {
        val dev = FakeDevice(mapOf(BRIGHTNESS to 70))
        val store = FakeModeStore(listOf(mode(1, 50, BRIGHTNESS to 10), mode(2, 50, BRIGHTNESS to 40), mode(3, 50, BRIGHTNESS to 60)))
        val m = ModeStateManager(store, dev)
        m.activate(1); m.activate(2); m.activate(3)
        assertEquals(60, dev.values[BRIGHTNESS])
        m.deactivate(3); assertEquals(40, dev.values[BRIGHTNESS]) // most recent remaining
        m.deactivate(2); assertEquals(10, dev.values[BRIGHTNESS])
        m.deactivate(1); assertEquals(70, dev.values[BRIGHTNESS])
    }

    @Test fun concurrentTransitionsAreSerialized() = runTest {
        val dev = FakeDevice(mapOf(BRIGHTNESS to 70, MEDIA_VOLUME to 20))
        val modes = (1L..6L).map { mode(it, (it * 10).toInt(), BRIGHTNESS to (it * 10).toInt(), MEDIA_VOLUME to (it * 5).toInt()) }
        val store = FakeModeStore(modes)
        val m = ModeStateManager(store, dev)
        coroutineScope {
            (1L..6L).map { id -> async { m.toggle(id) } }.awaitAll()
            (1L..6L).map { id -> async { m.toggle(id) } }.awaitAll()
        }
        assertTrue(store.activeModes().isEmpty())
        assertEquals(70, dev.values[BRIGHTNESS]); assertEquals(20, dev.values[MEDIA_VOLUME])
        assertTrue(store.records.isEmpty())
    }

    @Test fun doubleActivationIsNoOp() = runTest {
        val dev = FakeDevice(mapOf(BRIGHTNESS to 70))
        val store = FakeModeStore(listOf(mode(1, 50, BRIGHTNESS to 10)))
        val m = ModeStateManager(store, dev)
        m.activate(1); val again = m.activate(1)
        assertFalse(again.changed)
        assertEquals(1, dev.writes.size)
    }
}
