// History: each habit as a line of its last five weeks, and the habits taken out, folded away. No streaks.
plugins {
    alias(libs.plugins.rudroutine.android.feature)
}

android { namespace = "com.rudnam.routine.feature.history" }

dependencies {
    // Back from a habit's whole history to History.
    implementation(libs.androidx.activity.compose)
}
