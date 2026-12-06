package app.paradox.modesroutines

import app.paradox.modesroutines.core.automation.describe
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

    // ---------------------------------------------------------------- P0-05

    @Test fun secretVariablesAreStrippedFromExports() {
        val r = Routine(1, "r", actions = listOf(
            SetVariableAction("token", "s3cr3t-value", secret = true),
            BranchAction(ConditionGroup(), listOf(SetVariableAction("inner", "also-secret", secret = true))),
            SetVariableAction("plain", "visible")))
        val json = ImportExport.exportRoutine(r, emptyList())
        assertFalse(json.contains("s3cr3t-value"))
        assertFalse(json.contains("also-secret"))
        assertTrue(json.contains("visible"))
        val review = ImportExport.review(ImportExport.parseRoutine(json).getOrThrow(), emptyList())
        assertTrue(review.warnings.any { "secret variables" in it })
    }

    @Test fun historyIsRedacted() {
        val report = app.paradox.modesroutines.core.automation.ExecutionReport(
            1, "r", "t", 0, 0, app.paradox.modesroutines.core.automation.ExecStatus.FAILED,
            steps = listOf(app.paradox.modesroutines.core.automation.StepLog("HTTP POST", app.paradox.modesroutines.core.automation.StepStatus.FAILED,
                "401 for Bearer abcd1234token", "check abcd1234token", at = 0)),
            error = "HTTP POST: 401 for Bearer abcd1234token")
        val red = app.paradox.modesroutines.core.automation.Redactor.redact(report, listOf("abcd1234token", "abc"))
        val text = red.toString()
        assertFalse(text.contains("abcd1234token"))
        assertTrue(text.contains("••••"))
        assertTrue(red.steps.single().message.contains("Bearer ••••"))
    }

    @Test fun describeNeverShowsSecretValue() {
        val d = SetVariableAction("token", "hunter2xx", secret = true).describe()
        assertFalse(d.contains("hunter2xx"))
    }

    // ---------------------------------------------------------------- P1-06

    @Test fun malformedTruncatedAndOversizedImportsFailSafely() {
        val good = AutomationJson.encodeToString(RoutineExport.serializer(), Templates.all.first().export)
        assertTrue(ImportExport.parseRoutine(good).isSuccess)
        assertTrue(ImportExport.parseRoutine(good.dropLast(20)).isFailure) // truncated
        assertTrue(ImportExport.parseRoutine("").isFailure)
        val huge = """{"name":"x","description":"${"a".repeat(600_000)}"}"""
        assertEquals("File is too large (max 512 KB)", ImportExport.parseRoutine(huge).exceptionOrNull()?.message)
        val deep = "[".repeat(10_000) + "]".repeat(10_000)
        assertEquals("File is nested too deeply", ImportExport.parseRoutine(deep).exceptionOrNull()?.message)
    }

    @Test fun structuralLimitsAndVersionAreEnforced() {
        var a: Action = NotifyAction("t", "x")
        repeat(12) { a = BranchAction(ConditionGroup(), listOf(a)) }
        val deep = RoutineExport(name = "deep", actions = listOf(a))
        assertTrue(ImportExport.validate(deep)!!.contains("nested too deeply"))
        val many = RoutineExport(name = "many", actions = List(501) { WaitAction(1) })
        assertTrue(ImportExport.validate(many)!!.contains("Too many actions"))
        val future = RoutineExport(formatVersion = 99, name = "future")
        assertTrue(ImportExport.validate(future)!!.contains("newer app version"))
        assertNull(ImportExport.validate(Templates.all.first().export))
    }

    @Test fun backupsAreValidatedAndCarryNoSecrets() {
        val r = Routine(1, "r", actions = listOf(SetVariableAction("k", "topsecretvalue", secret = true)))
        val json = ImportExport.exportBackup(listOf(r), emptyList())
        assertFalse(json.contains("topsecretvalue"))
        assertTrue(ImportExport.parseBackup(json).isSuccess)
        assertTrue(ImportExport.parseBackup(json.replace("\"formatVersion\": 1", "\"formatVersion\": 7")).isFailure)
    }

    @Test fun flattenIncludesNestedActions() {
        val a = listOf(BranchAction(ConditionGroup(), listOf(NotifyAction("a", "b")), listOf(RepeatAction(2, listOf(WaitAction(1))))))
        assertEquals(4, a.flattenActions().size)
    }
}
