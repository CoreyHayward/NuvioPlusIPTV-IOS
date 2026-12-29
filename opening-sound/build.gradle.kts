plugins {
    alias(libs.plugins.androidLibrary)
}

// Recognizes openings and endings by their sound with Olaf (AGPL-3.0, see src/main/cpp). The same files as the TV app's.
android {
    namespace = "com.nuvio.tv.openings"
    compileSdk = 36
    ndkVersion = "29.0.14206865"

    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}
