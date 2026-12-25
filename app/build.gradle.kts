plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.billup.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.billup.app"
        minSdk = 26
        targetSdk = 34
        // The build number from GitHub Actions makes every release newer than the last one.
        val build = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = build
        versionName = "1.0.$build"
    }

    // A fixed key (from GitHub secrets) lets a new APK install over the old app and keep its data.
    // Without the secrets the build still works, but with a temporary key.
    val keystorePassword = System.getenv("KEYSTORE_PASSWORD")
    val keystoreFile = file("billup.jks")
    if (!keystorePassword.isNullOrEmpty() && keystoreFile.exists()) {
        signingConfigs {
            create("billup") {
                storeFile = keystoreFile
                storePassword = keystorePassword
                keyAlias = "billup"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("billup")?.let { signingConfig = it }
        }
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
    buildFeatures {
        compose = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
}
