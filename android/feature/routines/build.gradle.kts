// Routines (what's in each one, when and on which days it shows, its reminder) and Settings (the look, the language, when a day starts, the account).
plugins {
    alias(libs.plugins.rudroutine.android.feature)
}

android { namespace = "com.rudnam.routine.feature.routines" }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    // Settings › Language: the app's own language, as on the sign-in page.
    implementation(libs.androidx.appcompat)
}
