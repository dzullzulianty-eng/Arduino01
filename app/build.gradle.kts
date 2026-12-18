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
        versionCode = 27
        versionName = "2.1.0"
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
    implementation("androidx.annotation:annotation:1.8.2")
    implementation("androidx.core:core:1.15.0")
    testImplementation("junit:junit:4.13.2")
}


configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin" &&
            requested.name in setOf(
                "kotlin-stdlib",
                "kotlin-stdlib-common",
                "kotlin-stdlib-jdk7",
                "kotlin-stdlib-jdk8"
            )
        ) {
            useVersion("2.0.21")
            because("Keep stdlib metadata aligned with the Kotlin Gradle plugin 2.0.21")
        }
    }
}
