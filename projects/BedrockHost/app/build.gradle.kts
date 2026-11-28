plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.fzdff.bedrockhost"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.fzdff.bedrockhost"
        minSdk = 26
        // Older target for compatibility with the downloaded Android Java runtime.
        targetSdk = 28
        versionCode = 3
        versionName = "0.1.2"
        ndk {
            abiFilters.add("arm64-v8a")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/DEPENDENCIES"
            )
        }
    }
}
