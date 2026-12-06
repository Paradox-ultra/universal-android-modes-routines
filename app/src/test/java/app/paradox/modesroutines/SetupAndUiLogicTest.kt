package app.paradox.modesroutines

import app.paradox.modesroutines.core.automation.summary
import app.paradox.modesroutines.core.common.*
import app.paradox.modesroutines.core.common.AppPermission.*
import app.paradox.modesroutines.core.permissions.PermissionCenter
import app.paradox.modesroutines.feature.modes.modeConflicts
import app.paradox.modesroutines.feature.routines.needsEnableWarning
import app.paradox.modesroutines.feature.setup.*
import org.junit.Assert.*
import org.junit.Test

class SetupAndUiLogicTest {
    private val all: (AppPermission) -> Boolean = { true }
    private fun steps(vararg f: SetupFeature) = SetupPlan.steps(f.toSet(), all)

    @Test fun `default features never ask for location, bluetooth or notification access`() {
        val s = SetupPlan.steps(SetupPlan.defaultFeatures, all)
        assertTrue(s.none { it in setOf(FINE_LOCATION, BACKGROUND_LOCATION, BLUETOOTH_CONNECT, NOTIFICATION_LISTENER) })
    }

    @Test fun `only chosen features and access this phone has are asked for`() {
        assertEquals(listOf(BLUETOOTH_CONNECT), steps(SetupFeature.BLUETOOTH))
        assertEquals(emptyList<AppPermission>(), SetupPlan.steps(setOf(SetupFeature.BLUETOOTH)) { it != BLUETOOTH_CONNECT })
        assertEquals(emptyList<AppPermission>(), steps())
    }

    @Test fun `granted access is skipped and everything granted goes to the summary`() {
        val s = steps(SetupFeature.SETTINGS)
        assertEquals(SetupStage.Access(NOTIFICATION_POLICY), SetupPlan.next(s, null, mapOf(WRITE_SETTINGS to true, NOTIFICATION_POLICY to false)))
        assertEquals(SetupStage.Summary, SetupPlan.next(s, null, mapOf(WRITE_SETTINGS to true, NOTIFICATION_POLICY to true)))
    }

    @Test fun `skipping moves forward and never loops back`() {
        val s = SetupPlan.steps(SetupFeature.entries.toSet(), all)
        val none = AppPermission.entries.associateWith { false }
        var stage = SetupPlan.next(s, null, none)
        val seen = mutableListOf<AppPermission>()
        while (stage is SetupStage.Access) { assertFalse(stage.permission in seen); seen += stage.permission; stage = SetupPlan.next(s, stage.permission, none) }
        assertEquals(SetupStage.Summary, stage)
        assertFalse("background location is pointless without location", BACKGROUND_LOCATION in seen)
    }

    @Test fun `background location follows location`() {
        val s = steps(SetupFeature.WIFI)
        val g = mapOf(FINE_LOCATION to true, BACKGROUND_LOCATION to false)
        assertEquals(SetupStage.Access(BACKGROUND_LOCATION), SetupPlan.next(s, FINE_LOCATION, g))
        assertEquals(SetupStatus.NOT_NEEDED, SetupPlan.status(BACKGROUND_LOCATION, g + (FINE_LOCATION to false), false))
    }

    @Test fun `stage survives being saved and unknown values are safe`() {
        (listOf(SetupStage.Welcome, SetupStage.Features, SetupStage.Summary, SetupStage.Done) + AppPermission.entries.map { SetupStage.Access(it) })
            .forEach { assertEquals(it, SetupStage.parse(it.key)) }
        assertEquals(SetupStage.Features, SetupStage.parse("access:REMOVED"))
        assertEquals(SetupStage.Welcome, SetupStage.parse(null))
    }

    @Test fun `back steps out to welcome`() {
        val s = steps(SetupFeature.SETTINGS)
        assertEquals(SetupStage.Access(WRITE_SETTINGS), SetupPlan.previous(s, SetupStage.Access(NOTIFICATION_POLICY)))
        assertEquals(SetupStage.Features, SetupPlan.previous(s, SetupStage.Access(WRITE_SETTINGS)))
        assertNull(SetupPlan.previous(s, SetupStage.Welcome))
    }

    @Test fun `status comes from Android`() {
        assertEquals(SetupStatus.ENABLED, SetupPlan.status(NOTIFICATION_LISTENER, mapOf(NOTIFICATION_LISTENER to true), true))
        assertEquals(SetupStatus.RESTRICTED, SetupPlan.status(NOTIFICATION_LISTENER, mapOf(NOTIFICATION_LISTENER to false), true))
        assertEquals(SetupStatus.NOT_ENABLED, SetupPlan.status(NOTIFICATION_LISTENER, mapOf(NOTIFICATION_LISTENER to false), false))
        assertFalse(SetupPlan.ready(SetupFeature.SETTINGS, mapOf(WRITE_SETTINGS to true, NOTIFICATION_POLICY to false)))
    }

    @Test fun `settings open only when the dialog can no longer appear`() {
        assertFalse(PermissionCenter.dialogExhausted(askedBefore = false, showsRationale = false))
        assertFalse(PermissionCenter.dialogExhausted(askedBefore = true, showsRationale = true))
        assertTrue(PermissionCenter.dialogExhausted(askedBefore = true, showsRationale = false))
    }

    private fun mode(id: Long, name: String, priority: Int, active: Boolean, vararg s: Pair<SettingKey, Int>) =
        ModeDef(id, name, "", "spa", 0, priority, true, ModeConfig(mapOf(*s)), active, null)

    @Test fun `conflicts mention only modes that are on and differ`() {
        val sleep = mode(1, "Sleep", 50, false, SettingKey.BRIGHTNESS to 10)
        assertTrue(modeConflicts(sleep, listOf(mode(2, "Work", 90, true, SettingKey.BRIGHTNESS to 60))).single().contains("higher priority"))
        assertTrue(modeConflicts(sleep, listOf(mode(2, "Work", 10, true, SettingKey.BRIGHTNESS to 60))).single().contains("replaces"))
        assertEquals(emptyList<String>(), modeConflicts(sleep, listOf(mode(2, "Work", 90, false, SettingKey.BRIGHTNESS to 60), mode(3, "Same", 90, true, SettingKey.BRIGHTNESS to 10))))
    }

    @Test fun `routines that never ran or use the network are confirmed before turning on`() {
        val r = Routine(name = "x", actions = listOf(NotifyAction("a", "b")))
        assertTrue(needsEnableWarning(r))
        assertFalse(needsEnableWarning(r.copy(lastRunAt = 1)))
        assertTrue(needsEnableWarning(r.copy(lastRunAt = 1, elseActions = listOf(RepeatAction(2, listOf(HttpAction(HttpMethod.GET, "https://example.com")))))))
    }

    @Test fun `summary reads as a sentence`() {
        val r = Routine(name = "x", triggers = listOf(PowerTrigger(true)), actions = listOf(SetSettingAction(SettingKey.BRIGHTNESS, 60)))
        assertEquals("When charger connected: set brightness to 60%", r.summary())
        assertTrue(r.copy(triggers = listOf(TimeTrigger(23, 0))).summary().startsWith("At "))
    }
}
