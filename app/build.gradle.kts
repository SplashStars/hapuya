import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    // Confirm before the first Play upload: applicationId cannot change afterwards.
    namespace = "com.hapuya.android"
    // Compose 1.12 needs compileSdk 37. targetSdk stays 36 until we opt in to
    // Android 17 behaviour (incl. the READ_CONTACTS justification rule).
    compileSdk = 37

    defaultConfig {
        applicationId = "com.hapuya.android"
        minSdk = 29
        targetSdk = 36
        versionCode = 9
        versionName = "0.9.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Ads (PRD F12). These are Google's public test IDs: they only ever show test ads.
        // The real AdMob IDs go here when the Play listing and AdMob account exist (not secrets).
        manifestPlaceholders["admobAppId"] = "ca-app-pub-3940256099942544~3347511713"
        buildConfigField("String", "ADS_NATIVE_UNIT", "\"ca-app-pub-3940256099942544/2247696110\"")
        // The on-phone AI engine (LiteRT-LM) ships for 64-bit ARM phones only.
        ndk {
            abiFilters += "arm64-v8a"
            // Emulator test builds only (Gate 2 on Android 10): ./gradlew -Pemulator assembleDevDebug
            if (project.hasProperty("emulator")) abiFilters += "x86_64"
        }
    }

    // Backend URLs only; provider keys never live in the app. Version 1 is offline
    // (ADR 0004), so nothing calls these yet.
    flavorDimensions += "env"
    productFlavors {
        create("dev") {
            dimension = "env"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("String", "BACKEND_URL", "\"https://dev.api.hapuya.invalid\"")
        }
        create("staging") {
            dimension = "env"
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            buildConfigField("String", "BACKEND_URL", "\"https://staging.api.hapuya.invalid\"")
        }
        create("prod") {
            dimension = "env"
            buildConfigField("String", "BACKEND_URL", "\"https://api.hapuya.invalid\"")
        }
    }

    // tools/make-upload-key.ps1 writes this file; it holds the keystore path and passwords.
    val signingFile = File(System.getProperty("user.home"), ".hapuya/upload-signing.properties")
    if (signingFile.exists()) {
        val sp = Properties().apply { signingFile.inputStream().use { load(it) } }
        signingConfigs.create("upload") {
            storeFile = File(sp.getProperty("storeFile"))
            storePassword = sp.getProperty("storePassword")
            keyAlias = sp.getProperty("keyAlias")
            keyPassword = sp.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Upload key for Google Play: read from outside the repo (never committed).
            // Local test of a release build without the key: ./gradlew -PlocalRelease assembleProdRelease
            signingConfig = signingConfigs.findByName("upload")
                ?: if (project.hasProperty("localRelease")) signingConfigs.getByName("debug") else null
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        // Two copies of jackson's licence files; keep one.
        resources.pickFirsts += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES")
    }

    testOptions {
        unitTests {
            // Robolectric renders the real screens on the laptop (no phone needed).
            isIncludeAndroidResources = true
            all {
                it.systemProperty("roborazzi.test.record", "true")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                it.maxHeapSize = "2g"
            }
        }
    }
}

dependencies {
    // Rules engine, resolver and prompts shared with the laptop eval.
    implementation(project(":tools:intent-core"))
    implementation(libs.litertlm.android)
    implementation(libs.mlkit.genai.prompt)

    implementation(libs.androidx.core.ktx)
    implementation(libs.billing.ktx)
    implementation(libs.play.services.ads)
    implementation(libs.ump)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.junit)
}
