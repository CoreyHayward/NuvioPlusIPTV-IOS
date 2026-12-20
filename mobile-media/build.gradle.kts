plugins {
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinxSerialization)
}

android {
    namespace = "com.nuvio.mobilemedia"
    compileSdk = 37
    compileSdkMinor = 1
    buildFeatures { compose = true; buildConfig = true }
    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":mediaservicecore:youtubeapi"))
    implementation(project(":mediaservicecore:sharedutils"))
    // NuTubeSearch calls the engine's search directly, so it needs Retrofit (same version the engine uses).
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.grack:nanojson:1.7")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation(libs.ktor.client.okhttp)
    implementation("io.ktor:ktor-client-content-negotiation:" + libs.versions.ktor.get())
    implementation("io.ktor:ktor-serialization-kotlinx-json:" + libs.versions.ktor.get())
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodelCompose)
    implementation(libs.androidx.lifecycle.runtimeCompose)
    implementation(libs.compose.material3)
    implementation("androidx.compose.material:material-icons-extended-android:1.7.8")
    implementation(libs.coil.compose)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)
    testImplementation("junit:junit:4.13.2")
}
