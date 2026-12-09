// Refugio — aplicación Android (AGPL-3.0-only)
// Dependencias con versiones fijadas. Sin analítica, sin telemetría, sin Play Services.

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "org.refugio.messenger"
    compileSdk = 36
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "org.refugio.messenger"
        minSdk = 26
        targetSdk = 35
        versionCode = 10001
        versionName = "1.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Práctica F-Droid: sin bloque cifrado propietario de Play en el APK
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

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }

    // Los binarios de Tor/Lyrebird (libtor.so, liblyrebird.so) deben extraerse
    // a disco para poder ejecutarlos (requisito de onionwrapper).
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*",
                "META-INF/*.kotlin_module", "kotlin/**")
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all { it.maxHeapSize = "1g" }
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = true
    }
}

dependencies {
    // --- Protocolo Signal auditado (AGPL-3.0-only): PQXDH + Double Ratchet + Sender Keys
    implementation("org.signal:libsignal-client:0.76.1")

    // --- Cifrado local: SQLCipher para Android (BSD-3-Clause)
    implementation("net.zetetic:sqlcipher-android:4.21.0")
    implementation("androidx.sqlite:sqlite:2.4.0")

    // --- Tor embebido: onionwrapper (GPL-3.0) + binarios Tor 0.4.8.14 / Lyrebird
    implementation("org.briarproject:onionwrapper-android:0.1.3")
    implementation("org.briarproject:tor-android:0.4.8.14")
    implementation("org.briarproject:lyrebird-android:0.6.2")

    // --- Argon2id (RFC 9106) desde BouncyCastle (MIT-like)
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")

    // --- Códigos QR: generación y escaneo (Apache-2.0)
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.zxing:core:3.5.3")

    // --- Interfaz: AndroidX + Material 3 (Apache-2.0)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // --- Pruebas locales (no se empaquetan)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("org.json:json:20240303")
}
