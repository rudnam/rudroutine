plugins {
    alias(libs.plugins.rudroutine.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.rudroutine.hilt)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "com.rudnam.routine"

    defaultConfig {
        applicationId = "com.rudnam.routine"
        // Every release needs a higher versionCode. build.sh sets it from version.sh;
        // the number here is the floor.
        versionCode = (System.getenv("ROUTINE_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("ROUTINE_VERSION_NAME") ?: "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    androidResources {
        // Japanese and English, nothing else: per-app language lists only these.
        generateLocaleConfig = true
    }

    // Release builds are signed with android.keystore (git-ignored, see README.md);
    // build.sh passes its passwords in from signing-key.txt.
    signingConfigs {
        create("release") {
            storeFile = rootProject.file("android.keystore")
            keyAlias = "android"
            storePassword = System.getenv("ROUTINE_KEYSTORE_PASSWORD")
            keyPassword = System.getenv("ROUTINE_KEY_PASSWORD")
        }
    }

    buildTypes {
        // A debug build installs beside the real app, as "RudRoutine Preview" (src/debug).
        debug {
            applicationIdSuffix = ".preview"
        }
        release {
            if (System.getenv("ROUTINE_KEYSTORE_PASSWORD") != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:model"))
    implementation(project(":core:data"))
    implementation(project(":core:datastore"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:ui"))
    implementation(project(":feature:signin"))
    implementation(project(":feature:today"))
    implementation(project(":feature:history"))
    implementation(project(":feature:routines"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    // The widgets' scrolling item lists on every Android (RemoteViewsCompat.setRemoteAdapter).
    implementation(libs.androidx.core.remoteviews)
    // Play's in-app updates: asking Play whether a newer build is out, and installing it (update/PlayUpdates.kt).
    implementation(libs.play.app.update)
    ksp(libs.androidx.hilt.compiler)

    testImplementation(project(":core:testing"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
