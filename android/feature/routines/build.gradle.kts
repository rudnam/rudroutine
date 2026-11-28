// Routines: what's in each one, when it shows and reminds, when a day starts, and the account.
plugins {
    alias(libs.plugins.rudroutine.android.feature)
}

android { namespace = "com.rudnam.routine.feature.routines" }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
}
