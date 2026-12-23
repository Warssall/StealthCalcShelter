/*
 * StealthCalcShelter — módulo de aplicación (calculadora con bóveda privada).
 *
 * Este proyecto NO tiene dependencias de ejecución más allá de la biblioteca estándar de Kotlin:
 * la UI está escrita contra los widgets del framework (sin AndroidX, sin Compose, sin corutinas),
 * lo que minimiza la superficie de ataque, el tamaño del binario y las obligaciones de licencia
 * de terceros.
 *
 * Compilación canónica:   ./gradlew :stealthcalc:assembleDebug   (requiere JDK 17 y Android SDK 35)
 * Compilación sin red:    ./tools/build.sh debug|release         (aapt2 + kotlinc + d8 + apksigner)
 * Pruebas:                ./gradlew :stealthcalc:testDebugUnitTest  ·  ./tools/run-tests.sh
 */

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    // Las versiones se fijan en el build raíz (com.android.application 8.9.1, kotlin.android 2.2.10).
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
        versionCode = 101
        versionName = "1.0.1"
        // Superficie de pruebas framework-only: tests JVM, sin runner de instrumentación.
    }

    // Práctica FOSS/F-Droid: sin bloque de metadatos de dependencias propietario en el APK.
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
    // La biblioteca estándar de Kotlin llega del plugin de Kotlin. El APK no empaqueta
    // bibliotecas de terceros; las pruebas usan JUnit 4 (alcance test, no va al APK).
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit")
}
