package com.rudnam.routine.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.rudnam.routine.core.database.model.CheckEntity
import com.rudnam.routine.core.database.model.DayOffEntity
import com.rudnam.routine.core.database.model.DeletedRoutineEntity
import com.rudnam.routine.core.database.model.ItemEntity
import com.rudnam.routine.core.database.model.RoutineEntity
import com.rudnam.routine.core.database.model.SettingsEntity
import com.rudnam.routine.core.database.model.SyncStateEntity
import com.rudnam.routine.core.database.model.WeekdayChangeEntity

@Dao
interface RoutineDao {
    // ---------- Reading ----------

    @Query("SELECT * FROM settings WHERE id = 0")
    suspend fun settings(): SettingsEntity?

    /** The routines in use (not deleted). */
    @Query("SELECT * FROM routines WHERE archivedAt IS NULL ORDER BY startsAt, id")
    suspend fun routines(): List<RoutineEntity>

    /** Every routine, deleted ones too (History and syncing keep them). */
    @Query("SELECT * FROM routines ORDER BY startsAt, id")
    suspend fun allRoutines(): List<RoutineEntity>

    /** A routine in use. */
    @Query("SELECT * FROM routines WHERE id = :id AND archivedAt IS NULL")
    suspend fun routine(id: Long): RoutineEntity?

    @Query("SELECT * FROM routines WHERE uid = :uid")
    suspend fun routineByUid(uid: String): RoutineEntity?

    /** Every item, those taken out too (past days and the history keep them). */
    @Query("SELECT * FROM items ORDER BY position, id")
    suspend fun items(): List<ItemEntity>

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun item(id: Long): ItemEntity?

    @Query("SELECT * FROM items WHERE uid = :uid")
    suspend fun itemByUid(uid: String): ItemEntity?

    @Query("SELECT * FROM items WHERE routineId = :routineId AND archivedAt IS NULL ORDER BY position, id")
    suspend fun liveItems(routineId: Long): List<ItemEntity>

    @Query("SELECT * FROM checks WHERE day BETWEEN :from AND :to")
    suspend fun checks(from: String, to: String): List<CheckEntity>

    @Query("SELECT * FROM checks WHERE itemId = :itemId AND day = :day")
    suspend fun check(itemId: Long, day: String): CheckEntity?

    @Query("SELECT * FROM days_off WHERE day BETWEEN :from AND :to")
    suspend fun daysOff(from: String, to: String): List<DayOffEntity>

    @Query("SELECT * FROM days_off WHERE routineId = :routineId AND day = :day")
    suspend fun dayOff(routineId: Long, day: String): DayOffEntity?

    @Query("SELECT * FROM weekday_changes ORDER BY routineId, day")
    suspend fun weekdayChanges(): List<WeekdayChangeEntity>

    /** The first day anything was ticked or set aside, if any. */
    @Query("SELECT min(day) FROM (SELECT day FROM checks WHERE done UNION ALL SELECT day FROM days_off WHERE off)")
    suspend fun firstDay(): String?

    // ---------- Writing ----------

    @Upsert suspend fun upsertSettings(s: SettingsEntity)

    @Insert suspend fun insertRoutine(r: RoutineEntity): Long

    @Upsert suspend fun upsertRoutine(r: RoutineEntity)

    @Query("DELETE FROM routines WHERE id = :id")
    suspend fun deleteRoutine(id: Long)

    @Insert suspend fun insertItem(i: ItemEntity): Long

    @Upsert suspend fun upsertItem(i: ItemEntity)

    @Upsert suspend fun upsertCheck(c: CheckEntity)

    @Upsert suspend fun upsertDayOff(d: DayOffEntity)

    /** Of several changes on one day, the first keeps what it was before them. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addWeekdayChange(c: WeekdayChangeEntity)

    @Upsert suspend fun upsertWeekdayChange(c: WeekdayChangeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addDeleted(d: DeletedRoutineEntity)

    // ---------- Syncing ----------

    @Query("SELECT * FROM routines WHERE dirty") suspend fun dirtyRoutines(): List<RoutineEntity>

    @Query("SELECT * FROM items WHERE dirty") suspend fun dirtyItems(): List<ItemEntity>

    @Query("SELECT * FROM checks WHERE dirty") suspend fun dirtyChecks(): List<CheckEntity>

    @Query("SELECT * FROM days_off WHERE dirty") suspend fun dirtyDaysOff(): List<DayOffEntity>

    @Query("SELECT * FROM settings WHERE dirty") suspend fun dirtySettings(): SettingsEntity?

    @Query("SELECT * FROM deleted_routines") suspend fun deleted(): List<DeletedRoutineEntity>

    @Query("SELECT count(*) FROM routines WHERE dirty")
    suspend fun dirtyRoutineCount(): Int

    @Query(
        "SELECT (SELECT count(*) FROM routines WHERE dirty) + (SELECT count(*) FROM items WHERE dirty) + " +
            "(SELECT count(*) FROM checks WHERE dirty) + (SELECT count(*) FROM days_off WHERE dirty) + " +
            "(SELECT count(*) FROM settings WHERE dirty) + (SELECT count(*) FROM deleted_routines)",
    )
    suspend fun pendingCount(): Int

    // Sent: clean, unless changed again meanwhile (changedAt moved on).
    @Query("UPDATE routines SET dirty = 0 WHERE id = :id AND changedAt = :changedAt")
    suspend fun sentRoutine(id: Long, changedAt: Long)

    @Query("UPDATE items SET dirty = 0 WHERE id = :id AND changedAt = :changedAt")
    suspend fun sentItem(id: Long, changedAt: Long)

    @Query("UPDATE checks SET dirty = 0 WHERE itemId = :itemId AND day = :day AND changedAt = :changedAt")
    suspend fun sentCheck(itemId: Long, day: String, changedAt: Long)

    @Query("UPDATE days_off SET dirty = 0 WHERE routineId = :routineId AND day = :day AND changedAt = :changedAt")
    suspend fun sentDayOff(routineId: Long, day: String, changedAt: Long)

    @Query("UPDATE settings SET dirty = 0 WHERE changedAt = :changedAt")
    suspend fun sentSettings(changedAt: Long)

    @Query("DELETE FROM deleted_routines WHERE uid = :uid")
    suspend fun sentDeleted(uid: String)

    @Query("DELETE FROM routines WHERE uid = :uid")
    suspend fun deleteRoutineByUid(uid: String)

    @Query("SELECT rev FROM sync_state WHERE id = 0")
    suspend fun rev(): Long?

    @Upsert suspend fun setSyncState(s: SyncStateEntity)

    // ---------- Signing out ----------

    @Query("DELETE FROM routines") suspend fun clearRoutines()

    @Query("DELETE FROM settings") suspend fun clearSettings()

    @Query("DELETE FROM deleted_routines") suspend fun clearDeleted()

    @Query("DELETE FROM sync_state") suspend fun clearSyncState()
}
