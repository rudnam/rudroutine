// What the app keeps on the phone outside the database: the session, and the user's preferences.
plugins {
    alias(libs.plugins.rudroutine.android.library)
    alias(libs.plugins.rudroutine.hilt)
}

android { namespace = "com.rudnam.routine.core.datastore" }

dependencies {
    implementation(project(":core:common"))
    api(project(":core:model"))
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
