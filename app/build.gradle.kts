plugins {
    id("com.android.application")
    id("com.chaquo.python")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.devfahim00.lambda"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.devfahim00.lambda"
        minSdk = 26
        targetSdk = 34
        versionCode = 8
        versionName = "1.5.1"
    }

    // One APK per ABI. Chaquopy does not work with ABI splits, so these are product flavors.
    flavorDimensions += "abi"
    productFlavors {
        create("arm32") {
            dimension = "abi"
            versionCode = 81
            ndk { abiFilters += "armeabi-v7a" }
        }
        create("arm64") {
            dimension = "abi"
            versionCode = 82
            ndk { abiFilters += "arm64-v8a" }
        }
        create("x86") {
            dimension = "abi"
            versionCode = 83
            ndk { abiFilters += "x86" }
        }
        create("x64") {
            dimension = "abi"
            versionCode = 84
            ndk { abiFilters += "x86_64" }
        }
    }

    // CI passes the release key through the environment; local builds fall back to the debug key.
    val keystore: String? = System.getenv("KEYSTORE_FILE")
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (keystore != null) "release" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

chaquopy {
    defaultConfig {
        version = "3.8"
        pip {
            install("numpy==1.19.5")
            install("opencv-python==4.5.1.48")
            install("Pillow==9.2.0")
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.2")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
}
