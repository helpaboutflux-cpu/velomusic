import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localSigning = Properties().apply {
    val f = rootProject.file("signing.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val keystorePath = System.getenv("KEYSTORE_PATH") ?: localSigning.getProperty("storeFile")
val keystoreFile = keystorePath?.let { path ->
    val candidate = File(path)
    if (candidate.isAbsolute) candidate else rootProject.file(path)
}
val hasKeystore = keystoreFile?.exists() == true

android {
    namespace = "com.velomusic.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.velomusic.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 92
        versionName = "2.15.37"
    }

    signingConfigs {
        create("release") {
            if (hasKeystore) {
                storeFile = keystoreFile
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                    ?: localSigning.getProperty("storePassword") ?: "velomusic"
                keyAlias = System.getenv("KEY_ALIAS")
                    ?: localSigning.getProperty("keyAlias") ?: "velomusic"
                keyPassword = System.getenv("KEY_PASSWORD")
                    ?: localSigning.getProperty("keyPassword") ?: "velomusic"
            }
        }
    }

    buildTypes {
        release {
            // R8 from v2.14.6: app/proguard-rules.pro carries the keep rules that were
            // established from a full audit of the reflection, JS-bridge and persisted-name
            // surfaces of the app and its libraries (Rhino, NewPipeExtractor, jump3r,
            // WorkManager workers, persisted enum names).
            //
            // v2.14.8 turns the optimizer on too: `proguard-android.txt` in v2.14.6/7 was a
            // workaround for the machine those releases were built on, which caps a single
            // process at 300s of CPU time - R8's optimization pass over this codebase
            // (~36MB of input dex incl. Compose, media3, Rhino) needs more than that in one
            // go, so the optimizer was left out there. The optimization is part of the
            // release these files describe: shrinking + obfuscation + the optimizer pass.
            // If a build machine is CPU-capped, run `:app:minifyReleaseWithR8` as its own
            // invocation (a fresh process, so a fresh budget) with a large heap.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasKeystore) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // The Robolectric classes plus the live-network tests need more room than the
            // default half-gigabyte heap of a forked test worker. A machine that is already
            // short of memory can be given a smaller worker with VELO_TEST_HEAP=900m
            // instead of failing to create the worker's own threads (v2.13.0).
            it.maxHeapSize = System.getenv("VELO_TEST_HEAP") ?: "1400m"
            // The build sandbox leaves user.home as "?" and mounts /tmp on 128MB, which
            // Robolectric's jar cache cannot work with; keep both inside the build dir.
            val scratch = layout.buildDirectory.dir("test-scratch").get().asFile
            it.doFirst {
                scratch.mkdirs()
                scratch.resolve("home").mkdirs()
                scratch.resolve("tmp").mkdirs()
            }
            it.systemProperty("user.home", System.getenv("HOME") ?: scratch.resolve("home").absolutePath)
            it.systemProperty("java.io.tmpdir", scratch.resolve("tmp").absolutePath)
            // The same sandbox caps this machine at 256 threads in total. A test worker that
            // sizes its pools from a handful of cores, next to the build's own daemon, runs
            // out of them a few hundred tests in ("unable to create native thread") - which
            // the Robolectric environments then report as a failure of whichever test was
            // next. One processor for the worker (v2.14.8, measured: zero such failures in
            // the whole suite, where two still cost 8 tests) keeps every pool at its smallest.
            it.jvmArgs("-XX:ActiveProcessorCount=1", "-XX:+UseSerialGC")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/*.kotlin_module"
            )
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    // v2.15.9: the audio stream is read through the app's shared OkHttp client (connection
    // pool, keep-alive, HTTP/2 reuse) instead of a new HttpURLConnection per open.
    implementation("androidx.media3:media3-datasource-okhttp:1.5.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.palette:palette-ktx:1.0.0")
    // Real backdrop blur for the floating glass bars (API 31+; older versions get the scrim).
    implementation("dev.chrisbanes.haze:haze:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Chromecast (v2.15.4). Until this release the app had no Cast SDK and could not see or
    // open a cast session at all; CastOptionsProvider + the manifest meta-data + the R8 keep
    // rules below are what let Google Play services offer Chromecast routes to the app.
    implementation("com.google.android.gms:play-services-cast-framework:21.5.0")

    // The 15-minute look for a newer release, and its notification (v2.4.0).
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1")

    // Velo Connect TV QR pairing (v2.15.37): CameraX preview + ZXing core's QR reader on the
    // camera's Y plane. ZXing core only (no Play Services ML Kit barcode model) keeps the
    // APK lean; the scanner screen opens the camera only while it is shown.
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
    implementation("com.google.zxing:core:3.5.3")

    // A pure Java port of the LAME MP3 encoder, used only when a song or a video is
    // saved into Download/VeloMusic as a real .mp3 (no native binary, no extra download).
    implementation("de.sciss:jump3r:1.0.5")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}
