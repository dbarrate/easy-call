plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Every commit gets the next version number, so the app can tell when a newer build exists.
val commitCount: Int = try {
    providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
        .standardOutput.asText.get().trim().toInt()
} catch (e: Exception) { 1 }

android {
    namespace = "ca.barrate.easycall"
    compileSdk = 34

    defaultConfig {
        applicationId = "ca.barrate.easycall"
        minSdk = 29          // Android 10+ (needed for the default-phone-app role prompt)
        targetSdk = 34
        versionCode = commitCount
        versionName = "1.$commitCount"
        // The Vosk voice engine ships native code; keep only the phone types she could have.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // One fixed signing key, so every build (here or on GitHub) can update the one before it.
    signingConfigs {
        create("shared") {
            storeFile = file("easycall.keystore")
            storePassword = "easycall123"
            keyAlias = "easycall"
            keyPassword = "easycall123"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("shared")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("shared")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    implementation("com.alphacephei:vosk-android:0.3.47")
    // Wake word engine. Its helper library pulls in AndroidX, which this app avoids, and we do our own microphone reading.
    implementation("ai.picovoice:porcupine-android:4.0.2") {
        exclude(group = "ai.picovoice", module = "android-voice-processor")
    }
}
