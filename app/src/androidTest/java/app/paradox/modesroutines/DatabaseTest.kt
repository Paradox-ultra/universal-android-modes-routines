package app.paradox.modesroutines

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.paradox.modesroutines.core.automation.*
import app.paradox.modesroutines.core.common.*
import app.paradox.modesroutines.core.database.AppDatabase
import app.paradox.modesroutines.core.database.Repository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule val helper = MigrationTestHelper(instrumentation, AppDatabase::class.java)

    @Test fun migration1To2KeepsModesAndRoutines() {
        val name = "migration-test.db"
        helper.createDatabase(name, 1).use { db ->
            db.execSQL("INSERT INTO modes (id,name,description,icon,color,priority,enabled,configJson,active,createdAt,updatedAt) VALUES (1,'Sleep','','x',0,50,1,'{}',0,1,1)")
            db.execSQL("INSERT INTO routines (id,name,description,enabled,triggersJson,conditionJson,actionsJson,elseActionsJson,cooldownSeconds,priority,stopOnFailure,createdAt,updatedAt) VALUES (7,'R','',1,'[]','{}','[]','[]',0,0,0,1,1)")
        }
        helper.runMigrationsAndValidate(name, 2, true, AppDatabase.MIGRATION_1_2).use { db ->
            db.query("SELECT name FROM modes WHERE id=1").use { assertTrue(it.moveToFirst()); assertEquals("Sleep", it.getString(0)) }
            db.query("SELECT name FROM routines WHERE id=7").use { assertTrue(it.moveToFirst()); assertEquals("R", it.getString(0)) }
            db.query("SELECT COUNT(*) FROM active_runs").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        }
    }

    @Test fun runStateAndRoutinesRoundTripThroughRoom() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(instrumentation.targetContext, AppDatabase::class.java).build()
        try {
            val repo = Repository(db)
            val actions = listOf(NotifyAction("a", "b"), WaitAction(60), BranchAction(ConditionGroup(), listOf(SetSettingAction(SettingKey.DND, 1))))
            val id = repo.saveRoutine(Routine(name = "r", triggers = listOf(PowerTrigger(true)), actions = actions))
            assertEquals(actions, repo.getRoutine(id)!!.actions)
            val s = RunState("run-1", RunProgram(id, "r", actions, false), "t", 1, "THEN", pc = 1, slots = mutableMapOf(0 to 3),
                status = RunStatus.WAITING, resumeAt = 99)
            repo.runStore.save(s)
            assertEquals(s, repo.runStore.load("run-1"))
            repo.runStore.delete("run-1")
            assertTrue(repo.runStore.all().isEmpty())
        } finally { db.close() }
    }
}
