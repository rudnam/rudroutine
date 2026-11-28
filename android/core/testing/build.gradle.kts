// What tests share: a fake routine repository, sample days, and a rule for coroutines.
plugins {
    alias(libs.plugins.rudroutine.android.library)
}

android { namespace = "com.rudnam.routine.core.testing" }

dependencies {
    api(project(":core:model"))
    api(project(":core:data"))
    api(libs.junit)
    api(libs.kotlinx.coroutines.test)
    api(libs.turbine)
}
