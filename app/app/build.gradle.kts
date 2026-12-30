import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The real signing key for public releases. See SIGNING.md.
val releaseKey = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// A throwaway key for preview builds only, kept out of the repo. With it, a new
// preview installs over the old one. Without it, Android's debug key is used.
val testKey = rootProject.file("test-signing.keystore")

android {
    namespace = "com.joesdiylab.wavehunter"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.joesdiylab.wavehunter"
        minSdk = 26          // Android 8
        targetSdk = 36
        versionCode = 7
        versionName = "0.1.6"
    }

    signingConfigs {
        if (!releaseKey.isEmpty) {
            create("release") {
                storeFile = file(releaseKey.getProperty("storeFile"))
                storePassword = releaseKey.getProperty("storePassword")
                keyAlias = releaseKey.getProperty("keyAlias")
                keyPassword = releaseKey.getProperty("keyPassword")
            }
        }
        if (testKey.exists()) {
            create("throwaway") {
                storeFile = testKey
                storePassword = "testing"
                keyAlias = "test"
                keyPassword = "testing"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Without the real key the APK comes out unsigned and won't install,
            // so a release can never carry the wrong key by accident.
            signingConfig = signingConfigs.findByName("release")
        }
        create("preview") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            versionNameSuffix = "-preview"
            signingConfig = signingConfigs.findByName("throwaway") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation("com.github.mik3y:usb-serial-for-android:3.12.0")

    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.12.1")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")

    testImplementation(platform("androidx.compose:compose-bom:2025.12.01"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
