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
        versionCode = 4
        versionName = "1.3"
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

    // APK file name: SeltosTube.apk (debug) / SeltosTube-release.apk, instead of app-debug.apk
    applicationVariants.all {
        val variant = this
        outputs.all {
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName =
                if (variant.buildType.name == "debug") "SeltosTube.apk"
                else "SeltosTube-${variant.buildType.name}.apk"
        }
    }
}

dependencies {
    implementation("androidx.car.app:app:1.4.0")
    // Needed to read car data (speed) when running through Android Auto
    implementation("androidx.car.app:app-projected:1.4.0")
    // Media session for steering-wheel buttons and "Hey Google" in Android Auto
    implementation("androidx.media:media:1.7.0")
}
