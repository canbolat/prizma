plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.nismedya.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.nismedya.app"
        minSdk = 24
        targetSdk = 34
        versionCode = 42
        versionName = "4.2"
    }
    signingConfigs {
        getByName("debug") {
            storeFile = file("prizma.p12")
            storeType = "pkcs12"
            storePassword = "android"
            keyAlias = "prizma"
            keyPassword = "android"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core:1.13.1")
    implementation("androidx.media3:media3-datasource:1.5.1")
}
