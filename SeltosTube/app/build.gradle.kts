plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.seltostube"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.seltostube"
        minSdk = 26
        targetSdk = 34
        versionCode = 3
        versionName = "1.2"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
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
    implementation("androidx.car.app:app:1.4.0")
    // Needed to read car data (speed) when running through Android Auto
    implementation("androidx.car.app:app-projected:1.4.0")
    // Media session for steering-wheel buttons and "Hey Google" in Android Auto
    implementation("androidx.media:media:1.7.0")
}
