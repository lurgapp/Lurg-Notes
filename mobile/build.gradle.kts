plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.kapt)
}

// Firebase is optional for local builds. A checked-in example documents the
// expected shape; the real google-services.json is intentionally ignored.
if (!project.hasProperty("updaterTestPackage") && file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

val updaterTestPackage = project.hasProperty("updaterTestPackage")
val requestedReleaseBuild = gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }
if (requestedReleaseBuild && updaterTestPackage) {
    throw GradleException("Updater test package is only available for debug builds.")
}

fun buildConfigString(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "pro.lurg.notes"
    compileSdk = 36

    defaultConfig {
        applicationId = "pro.lurg.notes"
        minSdk = 23
        targetSdk = 36
        versionCode = 41
        versionName = "0.5.23"
        if (updaterTestPackage) {
            versionCode = providers.gradleProperty("updaterTestVersion").getOrElse("11").toInt()
        }

        buildConfigField(
            "String",
            "UPDATE_SIGNER_SHA256",
            buildConfigString("053fe44fabe00e67309a277918606968f6225cf1c5a1eac31448f8c620b373c0"),
        )
        buildConfigField("String", "API_BASE_URL", buildConfigString("https://api.lurg.pro"))
        buildConfigField("String", "AUTH_API_URL", buildConfigString("https://auth.lurg.pro/api/v1/auth"))
        buildConfigField("String", "LCP_WS_URL", buildConfigString("wss://lcp.lurg.pro/connect"))

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            if (updaterTestPackage) {
                applicationIdSuffix = ".updatertest"
                buildConfigField(
                    "String",
                    "UPDATE_SIGNER_SHA256",
                    buildConfigString("fac61745dc0903786fb9ede62a962b399f7348f0bb6f899b8332667591033b9c"),
                )
            }
            buildConfigField(
                "String",
                "LCP_WS_URL",
                buildConfigString(System.getenv("LURG_DEBUG_LCP_WS_URL") ?: ""),
            )
            buildConfigField(
                "String",
                "API_BASE_URL",
                buildConfigString(System.getenv("LURG_DEBUG_API_URL") ?: "https://api.lurg.pro"),
            )
            buildConfigField(
                "String",
                "AUTH_API_URL",
                buildConfigString(System.getenv("LURG_DEBUG_AUTH_URL") ?: "https://auth.lurg.pro/api/v1/auth"),
            )
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.all {
            it.systemProperty("lurg.fixture.apk", System.getenv("LURG_UPDATE_TEST_APK") ?: "")
        }
    }
}

dependencies {
    implementation(project(":shared"))

    implementation(platform(libs.compose.bom))
    androidTestImplementation(platform(libs.compose.bom))
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.work.runtime.ktx)
    kapt(libs.androidx.room.compiler)

    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    implementation(libs.compose.runtime.livedata)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    implementation(libs.camera.camera2)
    implementation(libs.camera.view)
    implementation(libs.zxing.core)
    implementation(libs.apksig)
    implementation(libs.mmkv)
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    implementation(libs.okhttp)
    implementation(libs.poi.scratchpad)
    implementation(libs.pdfbox.android)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core.ktx)
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.espresso.core)
}
