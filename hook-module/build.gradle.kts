plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.bench.soundhook"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.bench.soundhook"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // Xposed/LSPosed API — compileOnly: provided at runtime by the LSPosed framework, never bundled.
    compileOnly("de.robv.android.xposed:api:82")
}
