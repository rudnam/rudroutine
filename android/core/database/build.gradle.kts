// The phone's routines (Room): what the screens, the widget and the reminders work from, online or not. core:data keeps it in step with the server.
plugins {
    alias(libs.plugins.rudroutine.android.library)
    alias(libs.plugins.rudroutine.android.room)
    alias(libs.plugins.rudroutine.hilt)
}

android { namespace = "com.rudnam.routine.core.database" }

dependencies {
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
}
