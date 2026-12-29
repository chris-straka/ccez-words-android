plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "uk.ccez.words"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "uk.ccez.words"
        minSdk = 28
        targetSdk = 37
        versionCode = 10
        versionName = "0.3.1"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    val keys = file(System.getProperty("user.home") + "/.config/ccez-words")
    if (keys.resolve("release.keystore").isFile) {
        signingConfigs.create("privateRelease") {
            storeFile = keys.resolve("release.keystore")
            storePassword = keys.resolve("key-password").readText().trim()
            keyAlias = "ccez-words"
            keyPassword = storePassword
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("privateRelease")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("junit:junit:4.13.2")
}
