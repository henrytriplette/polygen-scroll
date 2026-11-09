import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing comes from keystore.properties (git-ignored) or POLYGEN_* environment
// variables (CI secrets). Without either, the release build is left unsigned.
val signingProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun signingValue(key: String, env: String): String? = signingProps.getProperty(key) ?: System.getenv(env)
val releaseKeystore = signingValue("storeFile", "POLYGEN_KEYSTORE")

android {
    namespace = "it.triplette.polygenscroll"
    compileSdk = 37

    defaultConfig {
        applicationId = "it.triplette.polygenscroll"
        // API 29: scoped MediaStore saves need no storage permission.
        minSdk = 29
        targetSdk = 36
        versionCode = 4
        versionName = "0.4.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = rootProject.file(releaseKeystore)
                storePassword = signingValue("storePassword", "POLYGEN_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "POLYGEN_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "POLYGEN_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // Cut-outs: on-device subject segmentation. The model comes through Google Play services
    // on first use, so the APK stays small and no image ever leaves the phone.
    implementation(libs.mlkit.subject.segmentation)
    implementation(libs.play.services.base)

    testImplementation(libs.junit)
    // android.jar's org.json is a stub off-device; the codec tests need the real one.
    testImplementation(libs.org.json)

    // Real multi-touch on the editor canvas (see EditorGesturesTest).
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
