package com.rudnam.routine.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rudnam.routine.core.database.dao.RoutineDao
import com.rudnam.routine.core.database.model.CheckEntity
import com.rudnam.routine.core.database.model.DayOffEntity
import com.rudnam.routine.core.database.model.DeletedRoutineEntity
import com.rudnam.routine.core.database.model.ItemEntity
import com.rudnam.routine.core.database.model.RoutineEntity
import com.rudnam.routine.core.database.model.SettingsEntity
import com.rudnam.routine.core.database.model.SyncStateEntity
import com.rudnam.routine.core.database.model.WeekdayChangeEntity

/**
 * The routines on the phone: what the app works from, with or without a
 * connection. Rows marked dirty are changes the server hasn't had yet;
 * signing out empties it all. Each version's schema is kept in schemas/
 * (exportSchema): a new version adds a migration rather than dropping
 * what's there, since what isn't sent yet lives only here.
 */
@Database(
    entities = [
        RoutineEntity::class, ItemEntity::class, CheckEntity::class, DayOffEntity::class,
        SettingsEntity::class, DeletedRoutineEntity::class, SyncStateEntity::class, WeekdayChangeEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class RoutineDatabase : RoomDatabase() {
    abstract fun routineDao(): RoutineDao

    companion object {
        /** The tables a change to anything shown touches. */
        val SHOWN = arrayOf("routines", "items", "checks", "days_off", "settings", "weekday_changes")

        /** 2: deleted routines kept (archived), items that follow a moved one, and changes of days of the week. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `routines` ADD COLUMN `archivedAt` INTEGER")
                db.execSQL("ALTER TABLE `items` ADD COLUMN `followsUid` TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `weekday_changes` (`routineId` INTEGER NOT NULL, `day` TEXT NOT NULL, " +
                        "`weekdays` INTEGER NOT NULL, PRIMARY KEY(`routineId`, `day`), " +
                        "FOREIGN KEY(`routineId`) REFERENCES `routines`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
            }
        }
    }
}
