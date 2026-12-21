plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.el3ssal.dossieh"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.el3ssal.dossieh"
        // Android 6.0+: old-device support is a core Dossieh feature.
        minSdk = 23
        targetSdk = 35
        versionCode = 6
        versionName = "0.1.0"

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    // Stable signing from CI secrets so every build installs over the last.
    // Without the env vars (local dev), falls back to the debug key.
    signingConfigs {
        create("stable") {
            val keystorePath = System.getenv("DOSSIEH_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("DOSSIEH_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("DOSSIEH_KEY_ALIAS")
                keyPassword = System.getenv("DOSSIEH_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            if (!System.getenv("DOSSIEH_KEYSTORE_PATH").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("stable")
            }
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.coil.compose)
    implementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
