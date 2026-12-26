import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signingPropertiesPath = System.getenv("DUCK_HUNT_TOUCH_SIGNING_PROPERTIES")
val signingPropertiesFile = signingPropertiesPath?.let { File(it) }?.takeIf { it.isFile }
val signingProperties = Properties().apply {
    if (signingPropertiesFile != null) signingPropertiesFile.inputStream().use { load(it) }
}
val releaseStoreFile = signingPropertiesFile?.parentFile?.let { parent ->
    signingProperties.getProperty("storeFile")?.let { File(parent, it) }
}
val hasReleaseSigning = signingPropertiesFile != null &&
    releaseStoreFile?.isFile == true &&
    !signingProperties.getProperty("storePassword").isNullOrBlank() &&
    !signingProperties.getProperty("keyAlias").isNullOrBlank() &&
    !signingProperties.getProperty("keyPassword").isNullOrBlank()

android {
    namespace = "com.duckhunt.touch"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.duckhunt.touch"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }

    if (hasReleaseSigning) {
        signingConfigs {
            create("touchRelease") {
                storeFile = releaseStoreFile
                storePassword = signingProperties.getProperty("storePassword")
                keyAlias = signingProperties.getProperty("keyAlias")
                keyPassword = signingProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("touchRelease")
        }
    }
}

dependencies {
    // Intentionally empty: this edition has no emulator or native core dependency.
}
