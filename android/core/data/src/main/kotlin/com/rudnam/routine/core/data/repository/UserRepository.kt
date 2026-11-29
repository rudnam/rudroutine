package com.rudnam.routine.core.data.repository

import com.rudnam.routine.core.model.Connection
import com.rudnam.routine.core.network.Server
import com.rudnam.routine.core.common.Dispatcher
import com.rudnam.routine.core.common.RoutineDispatchers
import com.rudnam.routine.core.datastore.SessionStore
import com.rudnam.routine.core.datastore.UserPreferencesRepository
import com.rudnam.routine.core.model.Me
import com.rudnam.routine.core.network.RoutineNetworkDataSource
import com.rudnam.routine.core.network.model.NetworkDeleteMe
import com.rudnam.routine.core.network.model.asModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Why the session ended here: the user signed out, or deleted the account. */
enum class SignOutReason { SignedOut, Deleted }

/** Sign-outs made in the app, and why: an account deleted, the sign-in page says so. */
@Singleton
class SessionEvents @Inject constructor() {
    private val events = MutableSharedFlow<SignOutReason>(extraBufferCapacity = 4)

    val signedOut: SharedFlow<SignOutReason> = events.asSharedFlow()

    fun send(reason: SignOutReason) {
        events.tryEmit(reason)
    }
}

/** Who is signed in, and ending that: signing out, or deleting the account. */
interface UserRepository {
    /** The last the server said; null once signed out. */
    val me: Flow<Me?>

    suspend fun refreshMe()

    /** Ends the session on the server, and forgets it here. */
    suspend fun signOut()

    /**
     * Deletes the account and everything in it, confirmed with the password
     * (or, for an account that signs in with Google, its email).
     */
    suspend fun deleteAccount(confirm: String, withPassword: Boolean): ChangeResult

    /** The apps connected over MCP (Claude and the like). */
    suspend fun connections(): Fetched<List<Connection>>

    /** Disconnects one: it can no longer reach the routines. */
    suspend fun disconnect(id: Long): ChangeResult

    /** The website's Settings page, where Claude is connected. */
    val websiteSettings: String
}

internal class ServerUserRepository @Inject constructor(
    private val network: RoutineNetworkDataSource,
    private val session: SessionStore,
    private val preferences: UserPreferencesRepository,
    private val events: SessionEvents,
    private val server: Server,
    @Dispatcher(RoutineDispatchers.IO) private val io: CoroutineDispatcher,
) : UserRepository {
    override val websiteSettings: String get() = server.resolve("/app/#/settings")

    override suspend fun connections(): Fetched<List<Connection>> = fetch(io) { network.connections().map { it.asModel() } }

    override suspend fun disconnect(id: Long): ChangeResult = change(io) { network.disconnect(id) }

    override val me: Flow<Me?> = preferences.me

    override suspend fun refreshMe() = withContext(io) {
        try {
            preferences.setMe(network.me().asModel())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline, or signed out meanwhile: what was kept stays until sign-out.
        }
    }

    override suspend fun signOut() = withContext(io) {
        try {
            network.logout()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline: the token is forgotten here all the same.
        }
        forget(SignOutReason.SignedOut)
    }

    override suspend fun deleteAccount(confirm: String, withPassword: Boolean): ChangeResult {
        val result = change(io) { network.deleteMe(if (withPassword) NetworkDeleteMe(password = confirm) else NetworkDeleteMe(email = confirm.trim())) }
        if (result == ChangeResult.Saved) forget(SignOutReason.Deleted)
        return result
    }

    private suspend fun forget(reason: SignOutReason) {
        preferences.setMe(null)
        session.clear()
        events.send(reason)
    }
}
