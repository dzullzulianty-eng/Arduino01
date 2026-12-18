plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "id.noval.robotlab"
    compileSdk = 35

    defaultConfig {
        applicationId = "id.noval.robotlab"
        minSdk = 24
        targetSdk = 35
        versionCode = 7
        versionName = "0.6.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
