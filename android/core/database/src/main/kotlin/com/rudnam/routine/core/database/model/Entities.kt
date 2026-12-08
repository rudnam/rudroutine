package com.rudnam.routine.core.database.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// The phone's copy of the routines. Each row that the server also has is
// named by [uid] (made on the phone for one made here); [id] is the phone's
// own, which the screens, the widget and the reminders use. [changedAt] is
// when it was last changed (milliseconds), and [dirty] says the server
// hasn't had that change yet. Times of day are minutes after midnight.

@Entity(tableName = "routines", indices = [Index(value = ["uid"], unique = true)])
data class RoutineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val name: String,
    val startsAt: Int,
    val nudgeAt: Int?,
    /** The days of the week it's on: bit 0 is Monday, bit 6 Sunday. */
    val weekdays: Int,
    val createdAt: Long,
    val changedAt: Long,
    val dirty: Boolean,
    /** When it was deleted: gone from the day, while its items' days stay in History. */
    val archivedAt: Long? = null,
)

@Entity(
    tableName = "items",
    indices = [Index(value = ["uid"], unique = true), Index("routineId")],
    foreignKeys = [ForeignKey(RoutineEntity::class, ["id"], ["routineId"], onDelete = ForeignKey.CASCADE)],
)
data class ItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val routineId: Long,
    val name: String,
    val position: Int,
    val createdAt: Long,
    /** When it was taken out of its routine; past days keep it. */
    val archivedAt: Long?,
    val changedAt: Long,
    val dirty: Boolean,
    /** The item this one carries on from, moved from another routine: one habit in History. */
    val followsUid: String? = null,
)

/** An item ticked ([done]) or unticked on a day (YYYY-MM-DD). */
@Entity(
    tableName = "checks",
    primaryKeys = ["itemId", "day"],
    indices = [Index("day")],
    foreignKeys = [ForeignKey(ItemEntity::class, ["id"], ["itemId"], onDelete = ForeignKey.CASCADE)],
)
data class CheckEntity(
    val itemId: Long,
    val day: String,
    val done: Boolean,
    val changedAt: Long,
    val dirty: Boolean,
)

/** A routine set aside ([off]) on a day, or that taken back. */
@Entity(
    tableName = "days_off",
    primaryKeys = ["routineId", "day"],
    indices = [Index("day")],
    foreignKeys = [ForeignKey(RoutineEntity::class, ["id"], ["routineId"], onDelete = ForeignKey.CASCADE)],
)
data class DayOffEntity(
    val routineId: Long,
    val day: String,
    val off: Boolean,
    val changedAt: Long,
    val dirty: Boolean,
)

/** A routine's days of the week before a change: on days before [day], it was on [weekdays] (a mask). */
@Entity(
    tableName = "weekday_changes",
    primaryKeys = ["routineId", "day"],
    foreignKeys = [ForeignKey(RoutineEntity::class, ["id"], ["routineId"], onDelete = ForeignKey.CASCADE)],
)
data class WeekdayChangeEntity(val routineId: Long, val day: String, val weekdays: Int)

/** When a day starts, in which time zone, and the day the user started ([since]). One row. */
@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: Int = 0,
    val timeZone: String,
    val dayStartsAt: Int,
    val since: String,
    val changedAt: Long,
    val dirty: Boolean,
)

/** A routine deleted here that the server hasn't been told of yet. */
@Entity(tableName = "deleted_routines")
data class DeletedRoutineEntity(@PrimaryKey val uid: String)

/** How far the phone is in step with the server: the last revision it got (null before the first sync). One row. */
@Entity(tableName = "sync_state")
data class SyncStateEntity(@PrimaryKey val id: Int = 0, val rev: Long?)
