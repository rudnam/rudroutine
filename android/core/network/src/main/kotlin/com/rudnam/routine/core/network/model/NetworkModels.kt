package com.rudnam.routine.core.network.model

import com.rudnam.routine.core.model.Connection
import com.rudnam.routine.core.model.AuthOptions
import com.rudnam.routine.core.model.DayItem
import com.rudnam.routine.core.model.DayResult
import com.rudnam.routine.core.model.DayRoutine
import com.rudnam.routine.core.model.DaySettings
import com.rudnam.routine.core.model.History
import com.rudnam.routine.core.model.Item
import com.rudnam.routine.core.model.Me
import com.rudnam.routine.core.model.Missed
import com.rudnam.routine.core.model.Routine
import com.rudnam.routine.core.model.RoutineHistory
import com.rudnam.routine.core.model.Today
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalTime

// The server's JSON, as it sends it (internal/account, internal/routine).
// Unknown fields are ignored, so a newer server doesn't break an older app.

@Serializable
data class NetworkMe(
    val email: String,
    @SerialName("has_password") val hasPassword: Boolean = true,
    @SerialName("confirm_email") val confirmEmail: Boolean = false,
    val demo: Boolean = false,
    /** The new session's token: only in answers to signing in from the app. */
    val token: String? = null,
)

fun NetworkMe.asModel() = Me(email, hasPassword, demo, confirmEmail)

@Serializable
data class NetworkAuthOptions(val google: Boolean = false, val demo: Boolean = false, val reset: Boolean = false)

fun NetworkAuthOptions.asModel() = AuthOptions(google, demo, reset)

@Serializable
data class NetworkCredentials(val email: String, val password: String)

@Serializable
data class NetworkEmail(val email: String)

@Serializable
data class NetworkDemo(val tz: String)

@Serializable
data class NetworkAppToken(val code: String, val verifier: String)

/** Deleting the account: confirmed with the password, or (Google only) the email. */
@Serializable
data class NetworkDeleteMe(val password: String? = null, val email: String? = null)

@Serializable
data class NetworkItem(val id: Long, val name: String)

@Serializable
data class NetworkRoutine(
    val id: Long,
    val name: String,
    @SerialName("starts_at") val startsAt: String,
    @SerialName("nudge_at") val nudgeAt: String? = null,
    /** 1 (Monday) to 7 (Sunday); a server from before weekdays sends none: every day. */
    val weekdays: List<Int> = EVERY_DAY,
    val items: List<NetworkItem> = emptyList(),
)

/** Every day of the week, as the API numbers them. */
val EVERY_DAY = (1..7).toList()

fun NetworkRoutine.asModel() = Routine(
    id = id,
    name = name,
    startsAt = clock(startsAt),
    nudgeAt = nudgeAt?.let(::clock),
    items = items.map { Item(it.id, it.name) },
    weekdays = weekdays.toSet(),
)

@Serializable
data class NetworkRoutineInput(
    val name: String,
    @SerialName("starts_at") val startsAt: String,
    @SerialName("nudge_at") val nudgeAt: String?,
    /** A new routine's first items, in order (POST only; left out when null). */
    val items: List<String>? = null,
    /** 1 (Monday) to 7 (Sunday); left out (null), every day for a new routine and unchanged for an existing one. */
    val weekdays: List<Int>? = null,
)

@Serializable
data class NetworkDayItem(val id: Long, val name: String, val done: Boolean = false)

@Serializable
data class NetworkDayRoutine(
    val id: Long,
    val name: String,
    @SerialName("starts_at") val startsAt: String,
    @SerialName("nudge_at") val nudgeAt: String? = null,
    val weekdays: List<Int> = EVERY_DAY,
    val off: Boolean = false,
    val items: List<NetworkDayItem> = emptyList(),
)

@Serializable
data class NetworkToday(
    val day: String,
    val now: String = "",
    @SerialName("current_routine_id") val currentRoutineId: Long = 0,
    val routines: List<NetworkDayRoutine> = emptyList(),
    /** The routines not on this day of the week. */
    val resting: List<NetworkRoutine> = emptyList(),
    @SerialName("day_starts_at") val dayStartsAt: String = "04:00",
    @SerialName("time_zone") val timeZone: String = "",
)

fun NetworkToday.asModel() = Today(
    day = LocalDate.parse(day),
    currentRoutineId = currentRoutineId,
    dayStartsAt = clock(dayStartsAt),
    routines = routines.map { r ->
        DayRoutine(
            id = r.id,
            name = r.name,
            startsAt = clock(r.startsAt),
            nudgeAt = r.nudgeAt?.let(::clock),
            off = r.off,
            items = r.items.map { DayItem(it.id, it.name, it.done) },
            weekdays = r.weekdays.toSet(),
        )
    },
    resting = resting.map { it.asModel() },
)

@Serializable
data class NetworkCheck(@SerialName("item_id") val itemId: Long, val day: String, val done: Boolean)

@Serializable
data class NetworkDayOff(@SerialName("routine_id") val routineId: Long, val day: String, val off: Boolean)

@Serializable
data class NetworkName(val name: String)

@Serializable
data class NetworkOrder(@SerialName("item_ids") val itemIds: List<Long>)

@Serializable
data class NetworkDayResult(val day: String, val done: Int = 0, val total: Int = 0, val off: Boolean = false, val rest: Boolean = false)

@Serializable
data class NetworkMissed(@SerialName("item_id") val itemId: Long, val name: String, val missed: Int, val of: Int)

@Serializable
data class NetworkRoutineHistory(
    val id: Long,
    val name: String,
    val days: List<NetworkDayResult> = emptyList(),
    @SerialName("most_missed") val mostMissed: List<NetworkMissed> = emptyList(),
)

@Serializable
data class NetworkHistory(val from: String, val to: String, val routines: List<NetworkRoutineHistory> = emptyList())

fun NetworkHistory.asModel() = History(
    from = LocalDate.parse(from),
    to = LocalDate.parse(to),
    routines = routines.map { r ->
        RoutineHistory(
            id = r.id,
            name = r.name,
            days = r.days.map { DayResult(LocalDate.parse(it.day), it.done, it.total, it.off, it.rest) },
            mostMissed = r.mostMissed.map { Missed(it.itemId, it.name, it.missed, it.of) },
        )
    },
)

@Serializable
data class NetworkSettings(
    @SerialName("time_zone") val timeZone: String,
    @SerialName("day_starts_at") val dayStartsAt: String,
)

fun NetworkSettings.asModel() = DaySettings(timeZone, clock(dayStartsAt))

/** HH:MM, as the server writes times of day. */
fun clock(s: String): LocalTime = LocalTime.parse(s)

fun LocalTime.asClock(): String = "%02d:%02d".format(hour, minute)

/** An MCP connection (GET /api/mcp/tokens). */
@Serializable
data class NetworkConnection(
    val id: Long,
    val name: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("last_used_at") val lastUsedAt: String? = null,
    @SerialName("read_only") val readOnly: Boolean = false,
)

fun NetworkConnection.asModel() = Connection(id, name, localDay(createdAt), lastUsedAt?.let(::localDay), readOnly)

/** An RFC 3339 time as the day it was on this phone. */
private fun localDay(iso: String): LocalDate = java.time.OffsetDateTime.parse(iso).atZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDate()

// ---------- Sync (POST /api/sync, internal/routine/sync.go) ----------
// Times are RFC 3339 (UTC); days YYYY-MM-DD; routines and items are named by uid.

@Serializable
data class NetworkSyncRoutine(
    val uid: String,
    val name: String,
    @SerialName("starts_at") val startsAt: String,
    @SerialName("nudge_at") val nudgeAt: String? = null,
    val weekdays: List<Int> = EVERY_DAY,
    @SerialName("created_at") val createdAt: String,
    @SerialName("changed_at") val changedAt: String,
)

@Serializable
data class NetworkSyncItem(
    val uid: String,
    @SerialName("routine_uid") val routineUid: String,
    val name: String,
    val position: Int = 0,
    @SerialName("created_at") val createdAt: String,
    @SerialName("archived_at") val archivedAt: String? = null,
    @SerialName("changed_at") val changedAt: String,
)

@Serializable
data class NetworkSyncCheck(
    @SerialName("item_uid") val itemUid: String,
    val day: String,
    val done: Boolean,
    @SerialName("changed_at") val changedAt: String,
)

@Serializable
data class NetworkSyncDayOff(
    @SerialName("routine_uid") val routineUid: String,
    val day: String,
    val off: Boolean,
    @SerialName("changed_at") val changedAt: String,
)

@Serializable
data class NetworkSyncSettings(
    @SerialName("time_zone") val timeZone: String,
    @SerialName("day_starts_at") val dayStartsAt: String,
    /** The day the user started; only from the server. */
    val since: String? = null,
    @SerialName("changed_at") val changedAt: String,
)

@Serializable
data class NetworkSyncChanges(
    val routines: List<NetworkSyncRoutine> = emptyList(),
    val items: List<NetworkSyncItem> = emptyList(),
    val checks: List<NetworkSyncCheck> = emptyList(),
    @SerialName("days_off") val daysOff: List<NetworkSyncDayOff> = emptyList(),
    @SerialName("deleted_routines") val deletedRoutines: List<String> = emptyList(),
    val settings: NetworkSyncSettings? = null,
)

/** What the phone changed, and the last revision it has (null: send everything). */
@Serializable
data class NetworkSyncRequest(val since: Long?, val changes: NetworkSyncChanges)

/** What changed after the phone's revision (everything, when [full]), up to [rev]. */
@Serializable
data class NetworkSyncResponse(val rev: Long, val full: Boolean = false, val changes: NetworkSyncChanges = NetworkSyncChanges())
