plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.skigatehud.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.skigatehud.app"
        // Beam Pro ships Android 14; XREAL SDK docs require Android 10+ (API 29).
        minSdk = 29
        targetSdk = 34
        versionCode = 3
        versionName = "2.0.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Prototype: release is signed with the debug key so it installs
            // directly. Replace with your own keystore before distribution.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":core"))
    // OpenStreetMap map view for run routes (Apache-2.0). Tiles need internet; the route draws regardless.
    implementation("org.osmdroid:osmdroid-android:6.1.20")

    // JVM UI smoke tests (no emulator needed).
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
