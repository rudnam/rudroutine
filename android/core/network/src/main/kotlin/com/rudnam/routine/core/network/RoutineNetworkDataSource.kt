package com.rudnam.routine.core.network

import com.rudnam.routine.core.network.model.NetworkConnection
import com.rudnam.routine.core.network.model.NetworkAuthOptions
import com.rudnam.routine.core.network.model.NetworkDeleteMe
import com.rudnam.routine.core.network.model.NetworkHistory
import com.rudnam.routine.core.network.model.NetworkItem
import com.rudnam.routine.core.network.model.NetworkMe
import com.rudnam.routine.core.network.model.NetworkRoutine
import com.rudnam.routine.core.network.model.NetworkRoutineInput
import com.rudnam.routine.core.network.model.NetworkSettings
import com.rudnam.routine.core.network.model.NetworkSyncRequest
import com.rudnam.routine.core.network.model.NetworkSyncResponse
import com.rudnam.routine.core.network.model.NetworkToday

/**
 * The API (README.md, "API"), as the data layer sees it. An interface, so
 * tests can answer without a server. Every call throws
 * [java.io.IOException] when the server can't be reached,
 * [SignedOutException] when the session has ended, and [ApiException] for
 * any other refusal.
 */
interface RoutineNetworkDataSource {
    // Signing in (internal/account)
    suspend fun authOptions(): NetworkAuthOptions
    suspend fun login(email: String, password: String): NetworkMe
    suspend fun signup(email: String, password: String): NetworkMe
    suspend fun startDemo(zone: String): NetworkMe
    suspend fun appToken(code: String, verifier: String): NetworkMe
    suspend fun forgotPassword(email: String)
    suspend fun resendConfirmation()
    suspend fun me(): NetworkMe
    suspend fun logout()
    suspend fun deleteMe(body: NetworkDeleteMe)

    // Routines (internal/routine)
    /** A day's routines: today, or [day] (YYYY-MM-DD) up to 30 days back. */
    suspend fun today(day: String? = null): NetworkToday
    suspend fun check(itemId: Long, day: String, done: Boolean)
    suspend fun setOff(routineId: Long, day: String, off: Boolean)
    suspend fun history(days: Int): NetworkHistory
    suspend fun routines(): List<NetworkRoutine>
    suspend fun createRoutine(input: NetworkRoutineInput): NetworkRoutine
    suspend fun updateRoutine(id: Long, input: NetworkRoutineInput)
    suspend fun deleteRoutine(id: Long)
    suspend fun addItem(routineId: Long, name: String): NetworkItem
    suspend fun reorderItems(routineId: Long, itemIds: List<Long>)
    suspend fun renameItem(id: Long, name: String)
    suspend fun removeItem(id: Long)
    suspend fun settings(): NetworkSettings
    suspend fun updateSettings(settings: NetworkSettings): NetworkSettings

    /** Sends the phone's changes and gets back what changed on the server since [NetworkSyncRequest.since]. */
    suspend fun sync(request: NetworkSyncRequest): NetworkSyncResponse

    // MCP connections (internal/mcp)
    suspend fun connections(): List<NetworkConnection>
    suspend fun disconnect(id: Long)
}

/** The session has ended (a 401 with a token): signed out. */
class SignedOutException : java.io.IOException("Not signed in")

/** The server refused: [message] is its words, safe to show (translated by serverText). */
class ApiException(val status: Int, override val message: String) : Exception(message)
