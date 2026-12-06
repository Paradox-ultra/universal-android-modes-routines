package app.paradox.modesroutines

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.paradox.modesroutines.core.common.*
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Not a test: seeds the app's real database for the manual process-death check in docs/TESTING.md.
 * Runs only with `-e seed true`.
 */
@RunWith(AndroidJUnit4::class)
class RecoverySeed {
    @Test fun seedRecoveryRoutine() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("seed") == "true")
        Graph.repo.allRoutines().forEach { Graph.repo.deleteRoutine(it.id) }
        Graph.repo.saveRoutine(Routine(
            name = "Recovery check", triggers = listOf(PowerTrigger(true)),
            actions = listOf(SetSettingAction(SettingKey.BRIGHTNESS, 30), MathAction("recovery_count", MathOp.ADD, 1.0), WaitAction(60),
                SetSettingAction(SettingKey.BRIGHTNESS, 80), NotifyAction("Recovery check", "count {recovery_count}")),
        ))
        Unit
    }
}
