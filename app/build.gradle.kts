plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.androidx.baselineprofile)
}

// The release key is never in the repository: its keystore and passwords are Gradle properties
// (`~/.gradle/gradle.properties`, or `ORG_GRADLE_PROJECT_ppmRelease…` in CI). Without them a
// release build is signed with the debug key, so R8's output installs over a debug build for
// testing and cannot pass for a published one.
val releaseKey = listOf("StoreFile", "StorePassword", "KeyAlias", "KeyPassword")
    .associateWith { providers.gradleProperty("ppmRelease$it").orNull }
    .takeIf { key -> key.values.all { it != null } }

// A release's version is its tag's (`android-vX.Y.Z`) and its code is made from that version, so
// every release has a higher code than the ones it updates. `-PppmVersion` builds another version,
// and `-PppmReleasesUrl` points a build at a releases list of its own, to test updating.
val appVersion = providers.gradleProperty("ppmVersion").getOrElse("0.1.0")
val releasesUrl = providers.gradleProperty("ppmReleasesUrl").orNull
val testBuildTypeName = providers.gradleProperty("ppmTestBuildType").orNull ?: "debug"

android {
    namespace = "dev.ohmyoops.ppm.app"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.ohmyoops.ppm"
        minSdk = 26
        // 37 puts every LAN address behind a runtime permission (Android 17 local network
        // protection), and PPM is usually on the LAN: connections simply time out without it.
        targetSdk = 36
        versionName = appVersion
        versionCode = appVersion.split(".").map(String::toInt).let { (major, minor, patch) -> major * 1_000_000 + minor * 1_000 + patch }
        buildConfigField("String", "RELEASES_URL", releasesUrl?.let { "\"$it\"" } ?: "null")
        manifestPlaceholders["appLabel"] = "PPM"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // `-PppmTestBuildType=release` runs the instrumented tests against R8's output, the code a
    // release ships (FcmMinifiedPushTest); debug otherwise.
    testBuildType = testBuildTypeName
    signingConfigs {
        if (releaseKey != null) create("release") {
            storeFile = file(releaseKey.getValue("StoreFile")!!)
            storePassword = releaseKey.getValue("StorePassword")
            keyAlias = releaseKey.getValue("KeyAlias")
            keyPassword = releaseKey.getValue("KeyPassword")
        }
    }
    buildTypes {
        // A debug build installs beside the release app (its own id and name), so a fix can be
        // tried on a phone before it is released without replacing the app in daily use.
        debug {
            applicationIdSuffix = ".debug"
            // `-PppmDebugSuffix=-name` marks a build for trying out, so its version cannot be
            // mistaken for the release of the same number.
            versionNameSuffix = providers.gradleProperty("ppmDebugSuffix").orNull
            manifestPlaceholders["appLabel"] = "PPM debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // The test APK uses the app's copy of what both depend on (androidx.tracing for the
            // runner), which R8 would otherwise strip. Only for a test run: a release is built without it.
            if (testBuildTypeName == "release") proguardFiles("proguard-android-test.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    lint {
        // A false alarm that stopped every release build once Firebase came in (11-22): Play
        // services and viewpager2 ask for fragment 1.1.0, which resolves to 1.5.4, and
        // registerForActivityResult needs 1.3.0. The app then went to devices as a debuggable
        // build, several times slower, and the tablet hit an ANR drawing a chat (11-23).
        disable += "InvalidFragmentVersionForActivityResult"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":ui:chat"))
    implementation(project(":ui:web"))
    implementation(project(":ui:terminal"))
    implementation(project(":ui:media"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidsvg)
    implementation(libs.zxing.core)
    implementation("org.unifiedpush.android:connector:3.3.5")
    // FCM for a server with a Firebase project of its own. No google-services plugin or json: the
    // app starts Firebase with the client config the server answers (push/AndroidFirebaseGateway.kt).
    implementation(platform("com.google.firebase:firebase-bom:35.2.0"))
    implementation("com.google.firebase:firebase-messaging")
    // Messaging has these at runtime only; the app asks Play services itself (GoogleApiAvailability).
    implementation("com.google.android.gms:play-services-base:18.9.0")
    implementation("com.google.android.gms:play-services-basement:18.9.0")
    implementation("com.google.android.gms:play-services-tasks:18.4.0")
    // Opens an encrypted FCM payload (RFC 8291, as a browser opens a Web Push). Built on Java Tink
    // 1.23.0, the Tink the UnifiedPush connector already brings (tink-android beside it would be
    // every class twice).
    implementation("com.google.crypto.tink:apps-webpush:1.15.0")
    implementation(libs.androidx.compose.ui.tooling.preview)
    // Hands the Baseline Profile to Android on an install that is not from Play, where nothing else
    // would: the system compiles it when the device is next idle.
    implementation(libs.androidx.profileinstaller)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation("androidx.test:runner:1.7.0")
    baselineProfile(project(":baselineprofile"))
}

// `:app:generateBaselineProfile` writes src/release/generated/baselineProfiles (see
// baselineprofile/build.gradle.kts); the startup part also orders the dex, startup code first.
baselineProfile {
    dexLayoutOptimization = true
}
