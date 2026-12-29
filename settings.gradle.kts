rootProject.name = "Nuvio"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroup("org.chromium.net")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
}

include(":composeApp")
include(":androidApp")
include(":opening-sound")
include(":vpn-core")
include(":vpn-android")
include(":baselineprofile")

// Keep the optional media engine out of Play Store and iOS builds.
val mediaDistribution = providers.gradleProperty("nuvio.android.distribution").orNull
    ?: file("local.properties").takeIf { it.isFile }?.let { props ->
        java.util.Properties().apply { props.inputStream().use { load(it) } }
            .getProperty("NUVIO_ANDROID_DISTRIBUTION")
    }
if (mediaDistribution?.trim()?.equals("full", ignoreCase = true)
        ?: gradle.startParameter.taskNames.any { it.contains("full", ignoreCase = true) }) {
    include(":mobile-media")
    apply(from = "mobile-media/engine.settings.gradle.kts")
}
