plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ca.barrate.easycall"
    compileSdk = 34

    defaultConfig {
        applicationId = "ca.barrate.easycall"
        minSdk = 29          // Android 10+ (needed for the default-phone-app role prompt)
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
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
