package app.paradox.modesroutines

import app.paradox.modesroutines.core.automation.flattenActions
import app.paradox.modesroutines.core.common.*
import app.paradox.modesroutines.feature.discover.ImportExport
import app.paradox.modesroutines.feature.discover.Templates
import org.junit.Assert.*
import org.junit.Test

class SerializationAndImportTest {

    @Test fun everyTemplateRoundTrips() {
        Templates.all.forEach { t ->
            val json = AutomationJson.encodeToString(RoutineExport.serializer(), t.export)
            assertEquals(t.export, AutomationJson.decodeFromString(RoutineExport.serializer(), json))
        }
    }

    @Test fun modeConfigWithEnumMapRoundTrips() {
        val c = ModeConfig(mapOf(SettingKey.BRIGHTNESS to 10, SettingKey.DND to 3), "com.x", true, 30,
            listOf(TimeTrigger(23, 0)), listOf(BluetoothTrigger(false, "car")))
        assertEquals(c, AutomationJson.decodeFromString(ModeConfig.serializer(), AutomationJson.encodeToString(ModeConfig.serializer(), c)))
    }

    @Test fun unknownFieldsAreIgnoredAndBadJsonFails() {
        val ok = """{"name":"x","futureField":1,"actions":[{"type":"wait","seconds":5}]}"""
        assertTrue(ImportExport.parseRoutine(ok).isSuccess)
        assertTrue(ImportExport.parseRoutine("{not json").isFailure)
        assertTrue(ImportExport.parseRoutine("""{"name":"x","actions":[{"type":"run_shell","cmd":"rm"}]}""").isFailure)
    }

    @Test fun reviewSurfacesNetworkAndRelinksModesByName() {
        val export = RoutineExport(
            name = "r", triggers = listOf(PowerTrigger(true)),
            actions = listOf(ActivateModeAction(99), HttpAction(HttpMethod.POST, "http://example.invalid/hook"), RunRoutineAction(4)),
            modeNames = mapOf(99L to "Sleep"),
        )
        val local = listOf(mode(12, 50).copy(name = "sleep"))
        val r = ImportExport.review(export, local)
        assertEquals(12L, (r.routine.actions[0] as ActivateModeAction).modeId)
        assertEquals(0L, (r.routine.actions[2] as RunRoutineAction).routineId)
        assertEquals(listOf("POST http://example.invalid/hook"), r.networkRequests)
        assertTrue(r.warnings.any { "unencrypted" in it })
        assertFalse(r.routine.enabled)
        assertTrue(r.unresolvedModes.isEmpty())
        assertTrue(ImportExport.review(export, emptyList()).unresolvedModes.contains("Sleep"))
    }

    @Test fun flattenIncludesNestedActions() {
        val a = listOf(BranchAction(ConditionGroup(), listOf(NotifyAction("a", "b")), listOf(RepeatAction(2, listOf(WaitAction(1))))))
        assertEquals(4, a.flattenActions().size)
    }
}
