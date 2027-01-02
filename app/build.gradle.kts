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
        versionCode = 39
        versionName = "0.3.30"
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
    implementation("uk.ccez:words-client:0.3.6")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("org.json:json:20250517")
}

// The same Words scheduler runs on the device and under the JVM test runner.
val scheduler = rootProject.layout.projectDirectory.dir("scheduler")
val nativeLibs = layout.buildDirectory.dir("wordsClock")
val clockTarget = System.getenv("CARGO_TARGET_DIR")?.let { file(it) } ?: scheduler.dir("target").asFile
val clockArgs = listOf("build", "--locked", "--lib", "--features", "jni")
val clockAndroid = tasks.register<Exec>("clockAndroid") {
    workingDir(scheduler)
    inputs.files(scheduler.file("Cargo.lock"), scheduler.file("Cargo.toml"), scheduler.dir("src"))
    outputs.dir(nativeLibs)
    commandLine(listOf("cargo", "ndk", "-t", "arm64-v8a", "-t", "x86_64", "-t", "armeabi-v7a",
        "-t", "x86", "--platform", "28", "-o", nativeLibs.get().asFile.absolutePath) + clockArgs + "--release")
}
android.sourceSets.getByName("main").jniLibs.directories.add(nativeLibs.get().asFile.absolutePath)
android.packaging.jniLibs.excludes += "**/libccez_lexicon*.so"
tasks.named("preBuild") { dependsOn(clockAndroid) }
val clockHost = tasks.register<Exec>("clockHost") {
    workingDir(scheduler)
    commandLine(listOf("cargo") + clockArgs)
}
tasks.withType<Test>().configureEach {
    // The JVM cannot load the same native scheduler through both the plain
    // and Android sandbox class loaders in one process.
    forkEvery = 1
    dependsOn(clockHost)
    systemProperty("java.library.path", clockTarget.resolve("debug").absolutePath)
}
