plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// No personal data is compiled in (SECURITY-REVIEW F1 solved): the pairing
// token, the PC's LAN IP and its public certificate are entered by the user on
// the first-run pairing screen and stored only in app-private preferences.
// Every build is the same universal APK.

android {
    // namespace stays dev.lily.companion so every ported prototype file keeps its
    // package + R imports unchanged; applicationId differs so this installs as its
    // own app and never touches the nostalgic original on the phone.
    namespace = "dev.lily.companion"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.lily.pocket"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.4.0"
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

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
