import java.net.URI
import org.gradle.api.tasks.testing.Test

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

fun apiUrl(property: String, release: Boolean, default: String = "https://notes.lurg.pro/api/mvp/"): String {
    val value = providers.gradleProperty(property).getOrElse(default)
    val uri = URI.create(value)
    require(
        uri.host != null && uri.path.endsWith("/") && uri.userInfo == null &&
            uri.rawQuery == null && uri.rawFragment == null &&
            (uri.scheme == "https" || (!release && uri.scheme == "http")),
    ) { "Set -P$property to an HTTP API base URL ending in /; release URLs require HTTPS." }
    return "\"${uri.toASCIIString()}\""
}

android {
    namespace = "pro.lurg.notes.shared"
    compileSdk = 36

    defaultConfig {
        // Mobile supports API 23; shared code (Room, security-crypto, updater)
        // is kept compatible with that floor. Wear enforces API 30 itself.
        minSdk = 23
        consumerProguardFiles("consumer-rules.pro")
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    buildTypes {
        debug {
            buildConfigField("String", "API_URL", apiUrl("notesDebugUrl", false))
            buildConfigField(
                "String",
                "LURG_NOTES_URL",
                apiUrl("lurgNotesDebugUrl", false, "https://api.lurg.pro/notes/e2ee/wear/"),
            )
        }
        release {
            buildConfigField("String", "API_URL", apiUrl("notesReleaseUrl", true))
            buildConfigField("String", "LURG_NOTES_URL", "\"https://api.lurg.pro/notes/e2ee/wear/\"")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

tasks.withType<Test>().configureEach {
    // The checked-in Wear update manifest is validated with the real client parser.
    systemProperty("lurg.wear.manifest", rootProject.file("releases/lurg-notes-wear-update.json").absolutePath)
}

dependencies {
    api(libs.kotlinx.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.text)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    // The Room schema compiler calls the JSON API added in 1.7.
    ksp(libs.kotlinx.serialization.json.jvm)

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.apksig)

    implementation(libs.commonmark)
    implementation(libs.commonmark.ext.gfm.tables)
    implementation(libs.commonmark.ext.gfm.strikethrough)

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    testImplementation(libs.junit)
}
