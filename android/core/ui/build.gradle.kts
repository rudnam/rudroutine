// What several features share on screen: the server's messages in the app's language.
plugins {
    alias(libs.plugins.rudroutine.android.library.compose)
}

android { namespace = "com.rudnam.routine.core.ui" }

dependencies {
    implementation(project(":core:designsystem"))
    testImplementation(libs.junit)
}
