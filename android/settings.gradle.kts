pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "RudRoutine"

include(":app")

// The native app (README.md). core:* is shared; each feature:* is a part of the app.
include(":core:common")
include(":core:model")
include(":core:network")
include(":core:datastore")
include(":core:database")
include(":core:data")
include(":core:designsystem")
include(":core:ui")
include(":core:testing")
include(":feature:signin")
include(":feature:today")
include(":feature:history")
include(":feature:routines")
