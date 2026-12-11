// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing: reads env vars (set by GitHub Actions) and falls back to the debug key locally.
val ksPath: String? = System.getenv("TUNER_KEYSTORE_PATH")
val hasReleaseKey = !ksPath.isNullOrBlank() && file(ksPath).exists()

android {
    namespace = "com.evilenor.tuner"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.evilenor.tuner"
        minSdk = 21
        targetSdk = 35
        versionCode = 12
        versionName = "1.7.0"
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("tuner") {
                storeFile = file(ksPath!!)
                storePassword = System.getenv("TUNER_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("TUNER_KEY_ALIAS")
                keyPassword = System.getenv("TUNER_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseKey) signingConfigs.getByName("tuner")
            else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-Xno-param-assertions",
            "-Xno-call-assertions",
            "-Xno-receiver-assertions"
        )
    }

    lint {
        checkReleaseBuilds = true
        abortOnError = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.testLogging {
                events("failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        resources {
            excludes += setOf("/META-INF/**", "kotlin/**", "DebugProbesKt.bin")
        }
    }
}

// Zero third-party dependencies on purpose: the whole app uses only the Android platform APIs
// (AudioRecord + a hand-written YIN pitch detector + Canvas drawing).
dependencies {
    // JVM unit tests only (pitch detection, note maths, tunings, version compare). Not packaged into the APK.
    testImplementation("junit:junit:4.13.2")
}


