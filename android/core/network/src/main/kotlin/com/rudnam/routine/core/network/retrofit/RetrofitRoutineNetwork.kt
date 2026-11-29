package com.rudnam.routine.core.network.retrofit

import com.rudnam.routine.core.network.ApiException
import com.rudnam.routine.core.network.RoutineNetworkDataSource
import com.rudnam.routine.core.network.model.NetworkAppToken
import com.rudnam.routine.core.network.model.NetworkAuthOptions
import com.rudnam.routine.core.network.model.NetworkCheck
import com.rudnam.routine.core.network.model.NetworkCredentials
import com.rudnam.routine.core.network.model.NetworkDayOff
import com.rudnam.routine.core.network.model.NetworkDeleteMe
import com.rudnam.routine.core.network.model.NetworkDemo
import com.rudnam.routine.core.network.model.NetworkEmail
import com.rudnam.routine.core.network.model.NetworkHistory
import com.rudnam.routine.core.network.model.NetworkItem
import com.rudnam.routine.core.network.model.NetworkMe
import com.rudnam.routine.core.network.model.NetworkName
import com.rudnam.routine.core.network.model.NetworkOrder
import com.rudnam.routine.core.network.model.NetworkRoutine
import com.rudnam.routine.core.network.model.NetworkConnection
import com.rudnam.routine.core.network.model.NetworkRoutineInput
import com.rudnam.routine.core.network.model.NetworkSettings
import com.rudnam.routine.core.network.model.NetworkSyncRequest
import com.rudnam.routine.core.network.model.NetworkSyncResponse
import com.rudnam.routine.core.network.model.NetworkToday
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import javax.inject.Inject
import javax.inject.Singleton

/** The routes, as Retrofit calls them. Answers without a body come back as Response<Unit>. */
private interface RoutineApi {
    @GET("api/auth/options") suspend fun authOptions(): NetworkAuthOptions
    @POST("api/login") suspend fun login(@Body body: NetworkCredentials): NetworkMe
    @POST("api/signup") suspend fun signup(@Body body: NetworkCredentials): NetworkMe
    @POST("api/demo") suspend fun demo(@Body body: NetworkDemo): NetworkMe
    @POST("api/auth/app-token") suspend fun appToken(@Body body: NetworkAppToken): NetworkMe
    @POST("api/password/forgot") suspend fun forgotPassword(@Body body: NetworkEmail): Response<Unit>
    @POST("api/verify-email") suspend fun resendConfirmation(): Response<Unit>
    @GET("api/me") suspend fun me(): NetworkMe
    @POST("api/logout") suspend fun logout(): Response<Unit>
    @HTTP(method = "DELETE", path = "api/me", hasBody = true) suspend fun deleteMe(@Body body: NetworkDeleteMe): Response<Unit>

    @GET("api/today") suspend fun today(@Query("day") day: String?): NetworkToday
    @PUT("api/checks") suspend fun check(@Body body: NetworkCheck): Response<Unit>
    @PUT("api/days-off") suspend fun setOff(@Body body: NetworkDayOff): Response<Unit>
    @GET("api/history") suspend fun history(@Query("days") days: Int): NetworkHistory
    @GET("api/routines") suspend fun routines(): List<NetworkRoutine>
    @POST("api/routines") suspend fun createRoutine(@Body body: NetworkRoutineInput): NetworkRoutine
    @PUT("api/routines/{id}") suspend fun updateRoutine(@Path("id") id: Long, @Body body: NetworkRoutineInput): Response<Unit>
    @DELETE("api/routines/{id}") suspend fun deleteRoutine(@Path("id") id: Long): Response<Unit>
    @POST("api/routines/{id}/items") suspend fun addItem(@Path("id") id: Long, @Body body: NetworkName): NetworkItem
    @PUT("api/routines/{id}/order") suspend fun reorder(@Path("id") id: Long, @Body body: NetworkOrder): Response<Unit>
    @PUT("api/items/{id}") suspend fun renameItem(@Path("id") id: Long, @Body body: NetworkName): Response<Unit>
    @DELETE("api/items/{id}") suspend fun removeItem(@Path("id") id: Long): Response<Unit>
    @GET("api/settings") suspend fun settings(): NetworkSettings
    @PUT("api/settings") suspend fun updateSettings(@Body body: NetworkSettings): NetworkSettings
    @POST("api/sync") suspend fun sync(@Body body: NetworkSyncRequest): NetworkSyncResponse

    @GET("api/mcp/tokens") suspend fun connections(): List<NetworkConnection>
    @DELETE("api/mcp/tokens/{id}") suspend fun disconnect(@Path("id") id: Long): Response<Unit>
}

@Singleton
internal class RetrofitRoutineNetwork @Inject constructor(retrofit: Retrofit, private val json: Json) : RoutineNetworkDataSource {
    private val api = retrofit.create(RoutineApi::class.java)

    /** Runs a call, turning the server's refusals into [ApiException] with its message. */
    private suspend fun <T> call(block: suspend RoutineApi.() -> T): T = try {
        api.block()
    } catch (e: HttpException) {
        throw ApiException(e.code(), message(e.response()?.errorBody()?.string()))
    }

    /** A call answered with no body: a refusal still has one. */
    private suspend fun empty(block: suspend RoutineApi.() -> Response<Unit>) {
        val res = call(block)
        if (!res.isSuccessful) throw ApiException(res.code(), message(res.errorBody()?.string()))
    }

    private fun message(body: String?): String = runCatching {
        json.parseToJsonElement(body ?: "").jsonObject["error"]?.jsonPrimitive?.content
    }.getOrNull() ?: ""

    override suspend fun authOptions() = call { authOptions() }
    override suspend fun login(email: String, password: String) = call { login(NetworkCredentials(email, password)) }
    override suspend fun signup(email: String, password: String) = call { signup(NetworkCredentials(email, password)) }
    override suspend fun startDemo(zone: String) = call { demo(NetworkDemo(zone)) }
    override suspend fun appToken(code: String, verifier: String) = call { appToken(NetworkAppToken(code, verifier)) }
    override suspend fun forgotPassword(email: String) = empty { forgotPassword(NetworkEmail(email)) }
    override suspend fun resendConfirmation() = empty { resendConfirmation() }
    override suspend fun me() = call { me() }
    override suspend fun logout() = empty { logout() }
    override suspend fun deleteMe(body: NetworkDeleteMe) = empty { deleteMe(body) }

    override suspend fun today(day: String?) = call { today(day) }
    override suspend fun check(itemId: Long, day: String, done: Boolean) = empty { check(NetworkCheck(itemId, day, done)) }
    override suspend fun setOff(routineId: Long, day: String, off: Boolean) = empty { setOff(NetworkDayOff(routineId, day, off)) }
    override suspend fun history(days: Int) = call { history(days) }
    override suspend fun routines() = call { routines() }
    override suspend fun createRoutine(input: NetworkRoutineInput) = call { createRoutine(input) }
    override suspend fun updateRoutine(id: Long, input: NetworkRoutineInput) = empty { updateRoutine(id, input) }
    override suspend fun deleteRoutine(id: Long) = empty { deleteRoutine(id) }
    override suspend fun addItem(routineId: Long, name: String) = call { addItem(routineId, NetworkName(name)) }
    override suspend fun reorderItems(routineId: Long, itemIds: List<Long>) = empty { reorder(routineId, NetworkOrder(itemIds)) }
    override suspend fun renameItem(id: Long, name: String) = empty { renameItem(id, NetworkName(name)) }
    override suspend fun removeItem(id: Long) = empty { removeItem(id) }
    override suspend fun settings() = call { settings() }
    override suspend fun updateSettings(settings: NetworkSettings) = call { updateSettings(settings) }
    override suspend fun sync(request: NetworkSyncRequest) = call { sync(request) }
    override suspend fun connections() = call { connections() }
    override suspend fun disconnect(id: Long) = empty { disconnect(id) }
}
