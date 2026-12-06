package app.paradox.modesroutines.core.database

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "modes")
data class ModeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val icon: String,
    val color: Long,
    val priority: Int,
    val enabled: Boolean = true,
    val configJson: String,
    val active: Boolean = false,
    val activatedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "routines")
data class RoutineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val enabled: Boolean,
    val triggersJson: String,
    val conditionJson: String,
    val actionsJson: String,
    val elseActionsJson: String,
    val cooldownSeconds: Int,
    val priority: Int,
    val stopOnFailure: Boolean,
    val lastRunAt: Long?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "executions", indices = [Index("routineId"), Index("startTime")])
data class ExecutionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routineId: Long?,
    val routineName: String,
    val trigger: String,
    val startTime: Long,
    val endTime: Long,
    val status: String,
    val error: String?,
    val detailsJson: String,
)

/** Which mode changed which setting, and what to restore. See ModeStateManager. */
@Entity(tableName = "mode_setting_records", primaryKeys = ["modeId", "settingKey"])
data class ModeSettingRecordEntity(
    val modeId: Long,
    val settingKey: String,
    val previousValue: Int?,
    val desiredValue: Int,
    val applied: Boolean,
    val updatedAt: Long,
)

@Entity(tableName = "variables")
data class VariableEntity(@PrimaryKey val name: String, val value: String, val updatedAt: Long)

/** In-progress routine runs, checkpointed for process-death recovery (schema v2). */
@Entity(tableName = "active_runs")
data class ActiveRunEntity(
    @PrimaryKey val runId: String,
    val routineId: Long,
    val status: String,
    val resumeAt: Long?,
    val updatedAt: Long,
    val stateJson: String,
)

@Dao
interface ActiveRunDao {
    @Query("SELECT * FROM active_runs") suspend fun getAll(): List<ActiveRunEntity>
    @Query("SELECT * FROM active_runs WHERE runId = :id") suspend fun get(id: String): ActiveRunEntity?
    @Query("SELECT COUNT(*) FROM active_runs") fun observeCount(): Flow<Int>
    @Query("SELECT * FROM active_runs") fun observeAll(): Flow<List<ActiveRunEntity>>
    @Upsert suspend fun upsert(e: ActiveRunEntity)
    @Query("DELETE FROM active_runs WHERE runId = :id") suspend fun delete(id: String)
}

@Entity(tableName = "permission_states")
data class PermissionStateEntity(@PrimaryKey val permissionId: String, val granted: Boolean, val lastChecked: Long)

@Dao
interface ModeDao {
    @Query("SELECT * FROM modes ORDER BY priority DESC, name") fun observeAll(): Flow<List<ModeEntity>>
    @Query("SELECT * FROM modes ORDER BY priority DESC, name") suspend fun getAll(): List<ModeEntity>
    @Query("SELECT * FROM modes WHERE id = :id") suspend fun get(id: Long): ModeEntity?
    @Query("SELECT * FROM modes WHERE active = 1") suspend fun getActive(): List<ModeEntity>
    @Insert suspend fun insert(e: ModeEntity): Long
    @Update suspend fun update(e: ModeEntity)
    @Query("DELETE FROM modes WHERE id = :id") suspend fun delete(id: Long)
    @Query("UPDATE modes SET active = :active, activatedAt = :at WHERE id = :id") suspend fun setActive(id: Long, active: Boolean, at: Long?)
    @Query("SELECT COUNT(*) FROM modes") suspend fun count(): Int
}

@Dao
interface RoutineDao {
    @Query("SELECT * FROM routines ORDER BY priority DESC, name") fun observeAll(): Flow<List<RoutineEntity>>
    @Query("SELECT * FROM routines ORDER BY priority DESC, name") suspend fun getAll(): List<RoutineEntity>
    @Query("SELECT * FROM routines WHERE enabled = 1") suspend fun getEnabled(): List<RoutineEntity>
    @Query("SELECT * FROM routines WHERE id = :id") suspend fun get(id: Long): RoutineEntity?
    @Insert suspend fun insert(e: RoutineEntity): Long
    @Update suspend fun update(e: RoutineEntity)
    @Query("DELETE FROM routines WHERE id = :id") suspend fun delete(id: Long)
    @Query("UPDATE routines SET enabled = :enabled, updatedAt = :at WHERE id = :id") suspend fun setEnabled(id: Long, enabled: Boolean, at: Long)
    @Query("UPDATE routines SET lastRunAt = :at WHERE id = :id") suspend fun markRun(id: Long, at: Long)
}

@Dao
interface ExecutionDao {
    @Query("SELECT * FROM executions ORDER BY startTime DESC LIMIT :limit") fun observeRecent(limit: Int): Flow<List<ExecutionEntity>>
    @Query("SELECT * FROM executions WHERE id = :id") fun observe(id: Long): Flow<ExecutionEntity?>
    @Query("SELECT * FROM executions WHERE routineId = :routineId AND status = 'SUCCESS' ORDER BY startTime DESC LIMIT 1")
    suspend fun lastSuccess(routineId: Long): ExecutionEntity?
    @Insert suspend fun insert(e: ExecutionEntity): Long
    @Query("DELETE FROM executions WHERE id NOT IN (SELECT id FROM executions ORDER BY startTime DESC LIMIT :keep)") suspend fun trim(keep: Int)
    @Query("DELETE FROM executions") suspend fun clear()
}

@Dao
interface ModeRecordDao {
    @Query("SELECT * FROM mode_setting_records") suspend fun getAll(): List<ModeSettingRecordEntity>
    @Upsert suspend fun upsert(e: ModeSettingRecordEntity)
    @Query("DELETE FROM mode_setting_records WHERE modeId = :modeId") suspend fun deleteFor(modeId: Long)
}

@Dao
interface VariableDao {
    @Query("SELECT * FROM variables ORDER BY name") fun observeAll(): Flow<List<VariableEntity>>
    @Query("SELECT value FROM variables WHERE name = :name") suspend fun get(name: String): String?
    @Upsert suspend fun upsert(e: VariableEntity)
    @Query("DELETE FROM variables WHERE name = :name") suspend fun delete(name: String)
}

@Dao
interface PermissionStateDao {
    @Query("SELECT * FROM permission_states") suspend fun getAll(): List<PermissionStateEntity>
    @Upsert suspend fun upsert(e: PermissionStateEntity)
}

@Database(
    entities = [ModeEntity::class, RoutineEntity::class, ExecutionEntity::class, ModeSettingRecordEntity::class,
        VariableEntity::class, PermissionStateEntity::class, ActiveRunEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun modes(): ModeDao
    abstract fun routines(): RoutineDao
    abstract fun executions(): ExecutionDao
    abstract fun modeRecords(): ModeRecordDao
    abstract fun variables(): VariableDao
    abstract fun permissions(): PermissionStateDao
    abstract fun activeRuns(): ActiveRunDao

    companion object {
        const val NAME = "modes_routines.db"

        /** Add explicit Migration objects here for every schema change. Destructive fallback is intentionally not used. */
        /** v1 → v2: persistent routine runs. */
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `active_runs` (`runId` TEXT NOT NULL, `routineId` INTEGER NOT NULL, `status` TEXT NOT NULL, `resumeAt` INTEGER, `updatedAt` INTEGER NOT NULL, `stateJson` TEXT NOT NULL, PRIMARY KEY(`runId`))")
            }
        }

        val MIGRATIONS: Array<androidx.room.migration.Migration> = arrayOf(MIGRATION_1_2)

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
