package com.rudnam.routine.core.network

import androidx.core.os.LocaleListCompat
import com.rudnam.routine.core.datastore.SessionStore
import okhttp3.Interceptor
import okhttp3.Response
import java.time.ZoneId

/**
 * Signs every request in as the Android app (internal/account/app.go): the
 * session's bearer token and X-App-Client. Accept-Language is the app's
 * language, which a new user's routines are named in, and X-Time-Zone the
 * phone's, which their days follow. A 401 means the session has ended: it's
 * forgotten, and the call fails with [SignedOutException].
 */
internal class AuthInterceptor(
    private val session: SessionStore,
    private val language: () -> LocaleListCompat,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request().newBuilder()
            .header("X-App-Client", "android")
            .header("Accept", "application/json")
            .header("Accept-Language", language().toLanguageTags().ifEmpty { "en" })
            .header("X-Time-Zone", ZoneId.systemDefault().id)
        val token = session.currentToken()
        token?.let { request.header("Authorization", "Bearer $it") }
        val response = chain.proceed(request.build())
        // Only a request made with a session can find it ended: signing in with a wrong password is a 401 too.
        if (response.code == 401 && token != null) {
            response.close()
            session.clear()
            throw SignedOutException()
        }
        return response
    }
}
