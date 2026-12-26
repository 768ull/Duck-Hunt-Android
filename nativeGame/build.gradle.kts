plugins {
    id("com.android.application")
}

android {
    namespace = "org.libsdl.app"
    compileSdk = 35
    ndkVersion = "25.2.9519653"
    defaultConfig {
        applicationId = "com.duckhunt.touch"
        minSdk = 21
        targetSdk = 35
        versionCode = 4
        versionName = "1.1.2"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DSDL_SOURCE_ROOT=${rootProject.projectDir}/external/SDL2",
                    "-DDUCKHUNT_GAME_ROOT=${rootProject.projectDir}/upstream/DuckHuntNESRecomp",
                    "-DNESROM_PATH=${projectDir}/src/main/assets/Duck Hunt (World).nes",
                    "-DNESRECOMP_HOST_COMPILER=${providers.gradleProperty("nesRecompHostCompiler").orElse("").get()}"
                )
                cppFlags += listOf("-std=c++17")
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.0"
        }
    }
    sourceSets { getByName("main") { assets.srcDirs("src/main/assets") } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release { isMinifyEnabled = false }
    }
    packaging { jniLibs { useLegacyPackaging = false } }
}
