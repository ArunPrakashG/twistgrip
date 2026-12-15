import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "com.arunprakashg.pitwall"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.arunprakashg.twistgrip"
        minSdk = 31          // Android 12: CompanionDeviceService presence; 13+ APIs behind SDK_INT checks
        targetSdk = 36
        versionCode = 17
        versionName = "0.17"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "API_BASE", "\"https://twistgrip.arunprakashg.com/api/v1\"")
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
        // Debug installs next to the Play build, with its own data, so a phone can run both.
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }

    // SceneView ships a 1.5 MB skybox and 16 materials (6.6 MB) for nodes the Garage doesn't use: the bike draws on
    // a clear background with gltfio's own materials, and SceneView only opens a material file on first use.
    // The rest is aapt's default list.
    androidResources {
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:<dir>_*:!CVS:!thumbs.db:!picasa.ini:!*~:!neutral_skybox.ktx:!*.filamat"
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // The flows launch the whole app on Robolectric, one test after another in one JVM; Gradle's default
        // 512 MB heap runs short once the 3D bike's libraries and model are on the classpath.
        unitTests.all { it.maxHeapSize = "2g" }
    }
    // MapLibre asks for fragment 1.0.0, which resolves to 1.8.9, but lint reads the requested version and
    // fails the release build. MainActivity is a ComponentActivity, so the check doesn't apply anyway.
    lint { disable += "InvalidFragmentVersionForActivityResult" }
    // The same functional flows run on Robolectric and on a device or emulator.
    sourceSets {
        getByName("test").kotlin.directories.add("src/sharedTest/java")
        getByName("androidTest").kotlin.directories.add("src/sharedTest/java")
    }
}

// Release ships for phones only: MapLibre's native code for 32- and 64-bit ARM. Debug, and the profile
// and benchmark builds made from release, keep x86 so they also run on an emulator.
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.packaging.jniLibs.excludes.addAll("lib/x86/**", "lib/x86_64/**")
    }
    // A long-press shortcut names the package it opens, which a resource can't read from the build;
    // debug gets a copy that names its own, so its shortcuts don't open the Play build.
    onVariants(selector().withBuildType("debug")) { variant ->
        val shortcuts = tasks.register<OwnShortcuts>("${variant.name}OwnShortcuts") {
            source.set(file("src/main/res/xml/shortcuts.xml"))
            appId.set(variant.applicationId)
        }
        variant.sources.res?.addGeneratedSourceDirectory(shortcuts, OwnShortcuts::out)
    }
}

abstract class OwnShortcuts : DefaultTask() {
    @get:InputFile abstract val source: RegularFileProperty
    @get:Input abstract val appId: Property<String>
    @get:OutputDirectory abstract val out: DirectoryProperty

    @TaskAction fun write() {
        val text = source.get().asFile.readText()
        check("android:targetPackage=\"com.arunprakashg.twistgrip\"" in text) { "shortcuts.xml no longer names the app" }
        out.file("xml/shortcuts.xml").get().asFile.apply { parentFile.mkdirs() }
            .writeText(text.replace("android:targetPackage=\"com.arunprakashg.twistgrip\"", "android:targetPackage=\"${appId.get()}\""))
    }
}

dependencies {
    implementation(project(":core:protocol"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:data"))
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.maplibre.android)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.okhttp)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.sceneview)
    baselineProfile(project(":benchmark"))

    // Functional tests only: whole-app flows with the demo bike, on Robolectric and on a device.
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.rules)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
