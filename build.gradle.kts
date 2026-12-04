import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/*
 * StealthCalcShelter — Gradle build for the normal (online) workflow.
 *
 * The offline development sandbox builds the very same sources with
 * `tools/build.sh` (aapt2 + kotlinc + d8 + apksigner); this file exists so that
 * a standard Android Studio / CI checkout produces an equivalent APK.
 *
 * Dependencies: none beyond the Kotlin standard library.  The UI is written
 * against the framework widgets and a custom design system, so the APK ships no
 * AndroidX, no Compose and no coroutines — which also keeps the attack surface
 * and the binary size minimal.
 */
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "es.arena.stealthcalc"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "es.arena.stealthcalc"
        minSdk = 26
        targetSdk = 35
        versionCode = 100
        versionName = "1.0.0"
        // Framework-only test surface: JVM unit tests, no instrumentation runner needed.
    }

    // F-Droid / reproducible FOSS best practice: no proprietary dependency metadata block.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = false
            isReturnDefaultValues = true
            all {
                it.maxHeapSize = "512m"
                it.maxParallelForks = 1
            }
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = true
    }
}

dependencies {
    // Kotlin standard library comes from the Kotlin Gradle plugin.
    // No runtime third-party libraries are bundled in the APK.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.1.0")
}
