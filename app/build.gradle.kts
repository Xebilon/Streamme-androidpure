import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Each GitHub build gets a higher build number, so a new APK installs over the old one.
// Test builds are always build 1, so a real release can be installed over them.
val buildNumber = (System.getenv("STREAMME_BUILD") ?: System.getenv("GITHUB_RUN_NUMBER"))?.toIntOrNull() ?: 1
// The version people see: 2.0 for a new main version, 2.1 for smaller changes, 2.1a for fixes (in version.txt)
val versionText = rootProject.file("version.txt").readText().trim() + if (System.getenv("STREAMME_BUILD") != null) "-test" else ""

android {
    namespace = "app.streamme"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.streamme"
        minSdk = 23
        // 34, not 35: for apps made for 35, Android 15 doesn't let a recording go on after a restart, and stops long ones
        targetSdk = 34
        versionCode = buildNumber
        versionName = versionText
        ndk {
            // phones, tablets and TV boxes (32-bit and 64-bit ARM)
            abiFilters += listOf("x86", "x86_64")   // the test branch runs on emulators
        }
    }

    // The key of version 1.0 and of test builds. It is in this repository, so it proves nothing about who made an APK.
    // Releases get StreamMe's own secret key on top of it (see .github/workflows/build.yml).
    signingConfigs {
        create("streamme") {
            storeFile = file("reelbox.keystore")
            storePassword = "reelbox-sideload"
            keyAlias = "reelbox"
            keyPassword = "reelbox-sideload"
        }
    }

    buildTypes {
        release {
            // unused code is left out and the rest made quicker; names stay, so problem reports can be read
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("streamme")
        }
        debug {
            signingConfig = signingConfigs.getByName("streamme")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.maxHeapSize = "3g"; it.setForkEvery(1); it.testLogging { showStandardStreams = true; setExceptionFormat("full") } }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += listOf("**/libc++_shared.so")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // the screens
    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.2")
    // pictures
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    // loading in the background
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")

    val media3 = "1.9.0"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    // FFmpeg audio decoders for ExoPlayer (Dolby AC-3 / E-AC-3, DTS, TrueHD) - built by the Jellyfin project
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")
    // VLC engine: plays AVI and anything else ExoPlayer can't
    implementation("org.videolan.android:libvlc-all:3.7.8")

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-ktx:1.10.1")
    // lock-screen and headphone controls for "Sound with the screen off"
    implementation("androidx.media:media:1.7.0")
    // casting to a Chromecast (the versions Media3 1.9 itself uses)
    implementation("com.google.android.gms:play-services-cast-framework:22.1.0")
    implementation("androidx.mediarouter:mediarouter:1.8.1")
    // the QR code for "Set up from your phone"
    implementation("com.google.zxing:core:3.5.3")
    // the Android TV / Google TV home screen's Continue watching row
    implementation("androidx.tvprovider:tvprovider:1.0.0")
}
