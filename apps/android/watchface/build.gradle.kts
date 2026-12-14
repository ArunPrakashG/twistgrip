import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// The Twistgrip watch face: Watch Face Format, resources only. The bike's numbers come from the
// watch app's complications, so this needs the watch app installed to show them.
android {
    namespace = "com.arunprakashg.pitwall.watchface"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.arunprakashg.twistgrip.watchface"
        minSdk = 33          // Wear OS 4, Watch Face Format 1
        targetSdk = 36
        versionCode = 2
        versionName = "0.2"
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
            // Play takes no dex in a Watch Face Format app; R8 drops the unused R class. Resources stay
            // unshrunk, since the face's XML names them as plain strings.
            isMinifyEnabled = true
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
        }
    }
}
