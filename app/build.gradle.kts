plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.il2cpp.dumper"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.il2cpp.dumper"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += "arm64-v8a" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // لازم تنفك المكتبات على القرص عشان نقدر نشغّل الـ binary
    packaging { jniLibs { useLegacyPackaging = true } }
}
