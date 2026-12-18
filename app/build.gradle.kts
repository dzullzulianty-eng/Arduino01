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
        versionCode = 12
        versionName = "1.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("com.github.mik3y:usb-serial-for-android:3.12.0") {
        exclude(group = "androidx.annotation", module = "annotation")
    }
    implementation("androidx.annotation:annotation:1.9.1")
}
