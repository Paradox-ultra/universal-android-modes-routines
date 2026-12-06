package app.paradox.modesroutines

import android.content.Context
import android.os.ParcelFileDescriptor
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.paradox.modesroutines.background.AlarmScheduler
import app.paradox.modesroutines.core.common.*
import app.paradox.modesroutines.core.device.AndroidSettingsDevice
import app.paradox.modesroutines.core.device.SecretStore
import app.paradox.modesroutines.core.automation.ExecStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instrumentation.targetContext

    private fun shell(cmd: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(cmd)).use { it.readBytes() }

    private fun allowWriteSettings(allow: Boolean) {
        shell("appops set ${ctx.packageName} WRITE_SETTINGS ${if (allow) "allow" else "deny"}")
        val end = System.currentTimeMillis() + 5_000
        while (Settings.System.canWrite(ctx) != allow && System.currentTimeMillis() < end) Thread.sleep(50)
        assertEquals(allow, Settings.System.canWrite(ctx))
    }

    @Test fun settingsWriteReadBackAndRestoreExactly() {
        allowWriteSettings(true)
        val d = AndroidSettingsDevice(ctx)
        val original = d.readRaw(SettingKey.BRIGHTNESS)!!
        try {
            assertTrue(d.write(SettingKey.BRIGHTNESS, 35) is ActionResult.Success)
            assertTrue(d.matches(SettingKey.BRIGHTNESS, d.read(SettingKey.BRIGHTNESS)!!, 35))
        } finally { d.writeRaw(SettingKey.BRIGHTNESS, original) }
        assertEquals(original, d.readRaw(SettingKey.BRIGHTNESS))
    }

    @Test fun revokedPermissionIsReportedAndChangesNothing() {
        val d = AndroidSettingsDevice(ctx)
        val before = d.readRaw(SettingKey.BRIGHTNESS)
        allowWriteSettings(false)
        try {
            val r = d.write(SettingKey.BRIGHTNESS, 5)
            assertEquals(AppPermission.WRITE_SETTINGS, (r as ActionResult.Failure).permission)
            assertEquals(before, d.readRaw(SettingKey.BRIGHTNESS))
        } finally { allowWriteSettings(true) }
    }

    @Test fun secretsAreEncryptedAndUnreadableDataIsTreatedAsMissing() {
        val store = SecretStore(ctx); val prefs = ctx.getSharedPreferences("secrets", Context.MODE_PRIVATE)
        try {
            store.put("itest", "plain-secret-value")
            assertEquals("plain-secret-value", store.get("itest"))
            val raw = prefs.getString("itest", "")!!
            assertFalse(raw.contains("plain-secret-value"))
            // Same effect as an invalidated Keystore key: the ciphertext can no longer be authenticated.
            prefs.edit().putString("itest", raw.reversed()).commit()
            assertNull(store.get("itest"))
            assertEquals("itest", store.resolve("Bearer {{secret:itest}}").second)
        } finally { store.delete("itest") }
    }

    @Test fun secretVariableValueNeverReachesTheDatabase() = runBlocking {
        val secret = "itest-secret-4711"
        val id = Graph.repo.saveRoutine(Routine(name = "itest", enabled = false, actions = listOf(
            BranchAction(ConditionGroup(), listOf(SetVariableAction("itest_var", secret, secret = true))))))
        try {
            assertFalse(Graph.db.routines().get(id)!!.actionsJson.contains(secret))
            val report = Graph.engine.run(Graph.repo.getRoutine(id)!!, "itest", manual = true)
            assertEquals(ExecStatus.SUCCESS, report.status)
            assertEquals(secret, Graph.variables.get("itest_var"))
            assertNull(Graph.repo.get("itest_var"))
        } finally {
            Graph.repo.deleteRoutine(id); Graph.secrets.delete(SecretStore.VAR_PREFIX + "itest_var"); Graph.sweepSecrets()
        }
    }

    /** Plain http to the emulator's host alias must be blocked by policy, not by a platform cleartext error. */
    @Test fun localNetworkIsBlockedUnlessAllowed() = runBlocking {
        val r = Graph.performer.perform(HttpAction(url = "http://10.0.2.2:9/"), Graph.variables)
        assertTrue((r as ActionResult.Failure).reason.startsWith("Blocked"))
    }

    @Test fun alarmSyncRemovesStaleTriggersButKeepsPersistedRuns() {
        val future = System.currentTimeMillis() + 3_600_000
        try {
            AlarmScheduler.scheduleOneShot(ctx, "r:999999:0", future)
            AlarmScheduler.scheduleOneShot(ctx, "run:itest", future)
            AlarmScheduler.sync(ctx, mapOf("r:999998:0" to TimeTrigger(7, 0)))
            val keys = AlarmScheduler.scheduled(ctx).keys
            assertFalse("r:999999:0" in keys)
            assertTrue("run:itest" in keys)
            assertTrue("r:999998:0" in keys)
        } finally { listOf("r:999999:0", "r:999998:0", "run:itest").forEach { AlarmScheduler.cancel(ctx, it) } }
    }
}
