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
        // Android 10+ blocks execve() of downloaded binaries in app-private data
        // for apps targeting API 29+. Keep this standalone sideload build in the
        // API 28 compatibility domain so the downloaded ARM64 Java runtime can
        // be launched from filesDir. A future hardened build should bundle the
        // launcher inside the APK's extracted nativeLibraryDir instead.
        targetSdk = 28
        versionCode = 2
        versionName = "0.1.1"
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
