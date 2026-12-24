import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/**
 * The release signing details, when there are any.
 *
 * Kept in `keystore.properties` beside the project and never committed: a
 * keystore in a repository is a keystore anyone can sign as you with. When the
 * file is absent — a fresh clone, or anyone building this who is not its
 * author — the release build falls back to the debug key, which is fine for
 * running it and useless for distributing it.
 */
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use(::load)
}

android {
    namespace = "dev.lelonio.square"
    compileSdk = 37
    // Pack startup-prof.txt classes into the primary classes.dex so cold start
    // touches fewer DEX pages (Android DEX layout optimizations).
    experimentalProperties["android.experimental.r8.dex-startup-optimization"] = true

    defaultConfig {
        applicationId = "com.velomusic.glass"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.1"
        buildConfigField("boolean", "VERBOSE_LOG", "false")
        buildConfigField("boolean", "GLASS_FLAGS", "false")

        // Ship the phone ABI only (Galaxy S26 and every phone of the last decade is
        // arm64-v8a). Without this the APK carries four ABIs of the HTTP/ML native
        // libraries its dependencies bundle — 64 MB of .so that is never loaded.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        if (keystoreProperties.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // The real key when there is one, the debug key otherwise — see
            // keystoreProperties above. A build signed with the debug key runs
            // and can be measured; it must never be the one handed to anyone,
            // because every machine's debug key is the same well-known one.
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
        }

        /**
         * What to build while working on the app.
         *
         * A profile of a one-line-change build: R8 3m43s of a 4m12s total, then
         * lint-vital at 50s and the Compose mapping at 32s. Compiling the actual
         * Kotlin was ten seconds. Shrinking a build that is going straight onto
         * a test phone buys nothing and costs almost the entire wall clock.
         *
         * Not `debug`, though — a debuggable build turns off the ART optimiser
         * and leaves Compose's own debug instrumentation in, so scrolling and
         * animation measure far worse than they really are, which is the thing
         * this app is mostly being judged on. This is release without the
         * shrinker: same runtime behaviour, none of the wait.
         *
         * Verify on `release` before shipping — R8 is also what would surface a
         * missing keep rule (reflection over the Retrofit and serialization
         * models above all), and that failure only ever appears in a minified
         * build.
         */
        create("dev") {
            initWith(getByName("release"))
            isMinifyEnabled = false
            isShrinkResources = false
            // This build type is release-shaped, so BuildConfig.DEBUG is false
            // here and anything gated on it stays off — including the log the
            // vendored InnerTube module writes through Timber, which is the
            // only view there is of a page that came back in the wrong shape.
            buildConfigField("boolean", "VERBOSE_LOG", "true")
            // The glass's switches from adb, to measure one against the other
            // without a build each: see SquareApplication.
            buildConfigField("boolean", "GLASS_FLAGS", "true")
            // The real key when there is one: a build signed with a different
            // key than the copy already on the phone cannot replace it, and
            // uninstalling first would take the login and the saved queue with
            // it every time.
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
        }
    }

    lint {
        // Runs on demand (`./gradlew lint`) rather than inside every release
        // build. It is 50 seconds of a build whose output is a local test
        // install, and it has never been the thing that caught a problem here.
        checkReleaseBuilds = false
    }

    compileOptions {
        // Required by the vendored :innertube module, which reads java.time.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        // Off by default since AGP 8; SquareApplication reads BuildConfig.DEBUG.
        buildConfig = true
    }

}

dependencies {testImplementation("junit:junit:4.13.2")
    // The real org.json for the JVM tests: android.jar carries only stubs.
    testImplementation("org.json:json:20240303")
    implementation(libs.timber)
    // The Jam's invite as a QR code; see JamSection.
    implementation("com.google.zxing:core:3.5.3")
    // Scanning someone's Jam code: Google's own scanner, which needs no camera
    // permission here (it is Play services' screen).
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation(libs.androidx.core.ktx)
    // Installs baseline-prof.txt on first run, so the code the bar and the
    // player use is compiled before it is needed rather than while it runs.
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.browser)
    // An isolated JavaScript engine, no page around it: runs the challenge
    // solver YouTube's signed-in streams need; see PlayerChallenges.
    implementation(libs.androidx.javascriptengine)
    implementation(libs.reorderable)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.media3.common)
    implementation(libs.media3.session)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ffmpeg.decoder)
    // DASH, for Spotify's own video: its manifest is a set of segment
    // templates, which is what a DASH source is built to walk.
    implementation(libs.media3.exoplayer.dash)
    // Apple's animated covers are HLS; see AppleCatalog and MotionCover.
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.retrofit)
    implementation(libs.retrofit.serialization)
    implementation(libs.newpipe.extractor)
    implementation(project(":innertube"))
    implementation(libs.coil.compose)
    implementation(libs.androidx.palette)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.backdrop)
    implementation(libs.kyant.shapes)
    implementation(libs.phosphor)
    // The Wrapped's backgrounds are Spotify's own Rive animations.
    implementation(libs.rive)
    // The neural vocal separation behind the karaoke and the a cappella; see
    // playback/stems. The model itself is downloaded when first wanted.
    implementation(libs.litert)
    implementation(libs.litert.gpu)

    coreLibraryDesugaring(libs.desugaring)
}

