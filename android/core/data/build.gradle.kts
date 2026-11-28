// Repositories: what the screens, the widget and the reminders ask for. They talk to the server and keep today on the phone.
plugins {
    alias(libs.plugins.rudroutine.android.library)
    alias(libs.plugins.rudroutine.hilt)
}

android { namespace = "com.rudnam.routine.core.data" }

dependencies {
    api(project(":core:model"))
    api(project(":core:datastore"))
    implementation(project(":core:common"))
    implementation(project(":core:network"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.retrofit.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(project(":core:testing"))
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
}
