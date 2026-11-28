// Small things every layer shares: coroutine dispatchers and the app-wide scope.
plugins {
    alias(libs.plugins.rudroutine.android.library)
    alias(libs.plugins.rudroutine.hilt)
}

android { namespace = "com.rudnam.routine.core.common" }

dependencies {
    implementation(libs.kotlinx.coroutines.android)
}
