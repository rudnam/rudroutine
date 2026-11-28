package com.rudnam.routine.core.network

import javax.inject.Inject
import javax.inject.Singleton

/** The server the app talks to (rudroutine.server in android/gradle.properties). */
@Singleton
class Server @Inject constructor() {
    val base: String = BuildConfig.SERVER

    /** A path on the server, e.g. /api/auth/google, as a full address. */
    fun resolve(path: String): String = if (path.startsWith("http")) path else base + path
}
