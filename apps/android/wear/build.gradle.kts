import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.arunprakashg.pitwall.wear"
    compileSdk = 37

    defaultConfig {
        // Same id and signing as the phone app: the Data Layer only talks between matching apps.
        applicationId = "com.arunprakashg.twistgrip"
        minSdk = 33          // Wear OS 4
        targetSdk = 36
        versionCode = 1021   // 1000 + the phone's: one package, so Play needs the codes apart
        versionName = "0.21"
    }

    // Play builds sign with the upload key named in keystore.properties (kept out of git); without it,
    // release falls back to the debug key for sideloading, which Play rejects.
    val uploadKey = rootProject.file("keystore.properties").takeIf { it.exists() }
        ?.let { f -> Properties().also { p -> f.inputStream().use { p.load(it) } } }
    signingConfigs {
        uploadKey?.let { k -> create("upload") {
            storeFile = rootProject.file(k.getProperty("storeFile"))
            storePassword = k.getProperty("storePassword")
            keyAlias = k.getProperty("keyAlias")
            keyPassword = k.getProperty("keyPassword")
        } }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
        }
    }
    // Lint reads an old requested fragment version and fails release; MainActivity is a ComponentActivity.
    lint { disable += "InvalidFragmentVersionForActivityResult" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(project(":core:protocol"))
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.tiles)
    implementation(libs.wear.protolayout.material3)
    implementation(libs.wear.ongoing)
    implementation(libs.wear.complications.data.source)
    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    // Functional tests only: the watch app on Robolectric, driven by the same messages the phone sends.
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
