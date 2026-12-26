plugins {
    id("com.android.application")
}

// A release signs with your own key when KEYSTORE_FILE is set (the release workflow sets it),
// and with the debug key otherwise, so that a fresh clone still builds and installs.
val keystoreFile: String? = System.getenv("KEYSTORE_FILE")

// Pictures of the screens, drawn on the PC without a device, see app/src/preview. Only when asked for, so that a build needs none of it:
// ./gradlew testDebugUnitTest -Panima.preview --tests id.anima.Preview
val preview = providers.gradleProperty("anima.preview").isPresent

android {
    if (preview) {
        sourceSets.getByName("test").java.srcDir("src/preview/java")
        testOptions.unitTests.isIncludeAndroidResources = true
    }
    namespace = "id.anima"
    compileSdk = 36

    defaultConfig {
        applicationId = "id.anima"
        // Android 6 and up. Below that there is no way to ask for permissions while running, and hardly a unit with OpenGL ES 3.
        minSdk = 23
        // Kept at 28 on purpose, see docs/ARCHITECTURE.md: switching Wi-Fi, showing apps beside the car and writing films to a USB stick stop working above it.
        targetSdk = 28
        versionCode = System.getenv("VERSION_CODE")?.toInt() ?: 1
        versionName = System.getenv("VERSION_NAME") ?: "0.1.0"
        // Where the catalog of cars and the countries are fetched from: GITHUB_REPOSITORY in the workflows, so a fork uses its own ones.
        buildConfigField("String", "REPO", "\"${System.getenv("GITHUB_REPOSITORY") ?: providers.gradleProperty("anima.repo").get()}\"")
    }
    signingConfigs {
        if (keystoreFile != null) create("release") {
            storeFile = file(keystoreFile)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")?.ifEmpty { null } ?: System.getenv("KEYSTORE_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (keystoreFile != null) "release" else "debug")
        }
    }
    // One APK for each kind of processor, and one that runs on all of them.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // List.sort, Map.merge and their like, which Android has only from 7 on.
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures { buildConfig = true }
    // The catalog of cars comes along, so that one can be chosen without a network; the 3D models in it are fetched when wanted.
    sourceSets.getByName("main").assets.srcDir("../catalog")
    androidResources {
        noCompress += listOf("bin", "wav")
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:!CVS:!thumbs.db:!picasa.ini:!*~:!*.glb:!README.md:!car.json"
    }
    testOptions { unitTests.isReturnDefaultValues = true }
    lint {
        abortOnError = true
        checkReleaseBuilds = false
        // The reason for targetSdk 28 stands above; this app is not for the Play Store.
        disable += listOf("ExpiredTargetSdkVersion", "OldTargetApi")
        // Timber only comes along with the map; versions are Dependabot's business.
        disable += listOf("LogNotTimber", "NewerVersionAvailable", "GradleDependency", "AndroidGradlePluginVersion")
    }
}

dependencies {
    // 11.x is the last line that runs on Android 5 and OpenGL ES 3.0; 12 needs Android 6, 13 draws with Vulkan first.
    implementation("org.maplibre.gl:android-sdk:11.13.5")
    // Finds the way without internet. MIT, see THIRD_PARTY.md; it is not on Maven Central.
    implementation(files("libs/brouter-core-1.7.11.jar"))
    // The door to Shizuku, by which the helper starts on newer units (see Helper). MIT.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    testImplementation("junit:junit:4.13.2")
    // The real one: Android's own does nothing in a unit test.
    testImplementation("org.json:json:20240303")
    // Android's own drawing on the PC, for the pictures above.
    if (preview) testImplementation("org.robolectric:robolectric:4.18.1")
}
