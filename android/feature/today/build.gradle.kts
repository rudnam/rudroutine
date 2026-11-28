// Today: the routine whose time it is, one tap per item; the others folded below; past days for what was forgotten.
plugins {
    alias(libs.plugins.rudroutine.android.feature)
}

android { namespace = "com.rudnam.routine.feature.today" }

dependencies {
    testImplementation(libs.robolectric)
}
