import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The signing key as one line, "password:keystore in base64". Private: on GitHub it is the secret SIGNING, on the PC app/signing.txt.
// Without it the app is signed with the PC's debug key, and that one can't update an app from GitHub.
val signing = file("signing.txt").takeIf { it.exists() }?.readText()?.trim()?.split(":", limit = 2)

android {
    if (signing != null) signingConfigs.create("own") {
        val key = layout.buildDirectory.file("signing.p12").get().asFile
        key.parentFile.mkdirs()
        key.writeBytes(Base64.getMimeDecoder().decode(signing[1]))
        storeFile = key
        storeType = "pkcs12"
        storePassword = signing[0]
        keyAlias = "speedtest"
        keyPassword = signing[0]
    }
    namespace = "com.nuladev.speedtest"
    // Material 3 1.5.0 needs Android 37.1 to build; targetSdk stays 36
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        applicationId = "com.nuladev.speedtest"
        minSdk = 29
        targetSdk = 36
        versionCode = 36
        versionName = "0.20.0"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName(if (signing != null) "own" else "debug")
        }
    }
    packaging { jniLibs { keepDebugSymbols += setOf("**/libandroidx.graphics.path.so") } }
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
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.activity:activity-compose:1.10.1")
}
