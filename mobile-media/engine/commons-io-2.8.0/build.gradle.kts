// Adapted from Nuvio One MediaServiceCore for built-in Kotlin. See ../../MEDIA_CREDITS.md.
plugins { id("com.android.library") }

android {
    namespace = "org.apache.commons.commonsio"
    compileSdk = 36
    val sources = (gradle.extra["mediaCoreSources"] as File).resolve(projectDir.name).resolve("src/main")
    sourceSets { getByName("main") { setRoot(sources.absolutePath) } }
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}
