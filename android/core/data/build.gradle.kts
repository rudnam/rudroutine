// Repositories: what the screens, the widget and the reminders ask for. They work from the phone's database (core:database) and sync it with the server.
plugins {
    alias(libs.plugins.rudroutine.android.library)
    alias(libs.plugins.rudroutine.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android { namespace = "com.rudnam.routine.core.data" }

dependencies {
    api(project(":core:model"))
    api(project(":core:datastore"))
    implementation(project(":core:common"))
    implementation(project(":core:network"))
    implementation(project(":core:database"))
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.retrofit.core)
    implementation(libs.kotlinx.serialization.json)
    // Syncs run in WorkManager, with Hilt's workers (as in RudWallet).
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    testImplementation(project(":core:testing"))
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.room.testing)
}
