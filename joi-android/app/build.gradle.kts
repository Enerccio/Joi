// The Android app: the models (plain Kotlin, tested on the JVM), the Compose views, her body in a WebView (the node's renderer page,
// copied into src/main/assets/renderer by Maven: see ../pom.xml), the voice (Android's on-device recognizer) and the phone's glue.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val joiVersionName = (findProperty("joi.versionName") as String?) ?: "0.1.0"

// the APKs are joi-<version>-debug.apk and joi-<version>-release.apk, not app-debug.apk
base {
    archivesName = "joi-$joiVersionName"
}

android {
    namespace = "io.github.enerccio.joi.app"
    // Compose 1.12 is compiled against API 37 (its AARs ask for it); the app still targets 36
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.enerccio.joi"
        minSdk = 30
        targetSdk = 36
        versionCode = (findProperty("joi.versionCode") as String?)?.toInt() ?: 1
        versionName = joiVersionName
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // signed only when the signing properties are given (joi.signing.*): never from the POM or Git
            val store = findProperty("joi.signing.storeFile") as String?
            if (store != null) {
                signingConfig = signingConfigs.create("release") {
                    storeFile = file(store)
                    storePassword = findProperty("joi.signing.storePassword") as String?
                    keyAlias = findProperty("joi.signing.keyAlias") as String?
                    keyPassword = findProperty("joi.signing.keyPassword") as String?
                }
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/versions/9/previous-compilation-data.bin")
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":client"))
    implementation(libs.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.process)
    implementation(libs.webkit)
    implementation(libs.zxing)
    // the pairing code scanned in the app: the phone's own camera app may skip a joi:// link (realme's does)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.exifinterface)
    implementation(libs.okhttp)
    debugImplementation(libs.compose.tooling)

    testImplementation(kotlin("test"))
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
