import com.android.build.api.dsl.ApplicationExtension
import java.util.Properties

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.kapt) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.google.services) apply false
}

group = "pro.lurg.notes"

// Both APKs use applicationId pro.lurg.notes. A shared certificate is required
// for Play pairing and Wearable Data Layer, and is what a normal build should
// use. The existing production identities are preserved when both key sets are
// supplied: :mobile prefers LURG_ANDROID_*, :wear prefers NOTES_*. If only one
// set is configured, it is applied to both modules.
val signing = Properties()
val signingFiles = listOfNotNull(
    System.getenv("LURG_ANDROID_SIGNING_PROPERTIES")?.let { file(it) },
    System.getenv("NOTES_SIGNING_PROPERTIES")?.let { file(it) },
).ifEmpty {
    listOf(file(System.getProperty("user.home") + "/.lurg/android-release/signing.properties"))
}.distinct()
signingFiles.filter { it.exists() }.forEach { it.inputStream().use(signing::load) }

fun signingValue(vararg names: String): String? = names.firstNotNullOfOrNull { name ->
    System.getenv(name)?.takeIf { it.isNotBlank() } ?: signing.getProperty(name)?.takeIf { it.isNotBlank() }
}

// Fallback order makes a single configured key work for both modules, while
// two configured key sets keep the current production signing identities.
val phoneStorePath = signingValue("LURG_ANDROID_KEYSTORE_PATH", "NOTES_KEYSTORE", "storeFile")
val phoneStorePassword = signingValue("LURG_ANDROID_KEYSTORE_PASSWORD", "NOTES_STORE_PASSWORD", "storePassword")
val phoneKeyAlias = signingValue("LURG_ANDROID_KEY_ALIAS", "NOTES_KEY_ALIAS", "keyAlias")
val phoneKeyPassword = signingValue("LURG_ANDROID_KEY_PASSWORD", "NOTES_KEY_PASSWORD", "keyPassword")
val phoneSigningReady = listOf(
    phoneStorePath, phoneStorePassword, phoneKeyAlias, phoneKeyPassword,
).all { !it.isNullOrBlank() }

val wearStorePath = signingValue("NOTES_KEYSTORE", "LURG_ANDROID_KEYSTORE_PATH", "storeFile")
val wearStorePassword = signingValue("NOTES_STORE_PASSWORD", "LURG_ANDROID_KEYSTORE_PASSWORD", "storePassword")
val wearKeyAlias = signingValue("NOTES_KEY_ALIAS", "LURG_ANDROID_KEY_ALIAS", "keyAlias")
val wearKeyPassword = signingValue("NOTES_KEY_PASSWORD", "LURG_ANDROID_KEY_PASSWORD", "keyPassword")
val wearSigningReady = listOf(
    wearStorePath, wearStorePassword, wearKeyAlias, wearKeyPassword,
).all { !it.isNullOrBlank() }

// Debug builds always share one public debug key so Data Layer works locally.
val debugKeystore = file("keystore/debug.keystore")

subprojects {
    val wearModule = name == "wear"
    val appStorePath = if (wearModule) wearStorePath else phoneStorePath
    val appStorePassword = if (wearModule) wearStorePassword else phoneStorePassword
    val appKeyAlias = if (wearModule) wearKeyAlias else phoneKeyAlias
    val appKeyPassword = if (wearModule) wearKeyPassword else phoneKeyPassword
    val appSigningReady = if (wearModule) wearSigningReady else phoneSigningReady

    plugins.withId("com.android.application") {
        extensions.configure<ApplicationExtension> {
            signingConfigs {
                if (debugKeystore.exists()) {
                    getByName("debug").apply {
                        storeFile = debugKeystore
                        storePassword = "android"
                        keyAlias = "androiddebugkey"
                        keyPassword = "android"
                    }
                }
                if (appSigningReady) {
                    create("release") {
                        storeFile = rootProject.file(requireNotNull(appStorePath))
                        storePassword = appStorePassword
                        keyAlias = appKeyAlias
                        keyPassword = appKeyPassword
                    }
                }
            }

            buildTypes {
                getByName("debug") {
                    if (debugKeystore.exists()) signingConfig = signingConfigs.getByName("debug")
                }
                getByName("release") {
                    if (appSigningReady) signingConfig = signingConfigs.getByName("release")
                }
            }
        }

        tasks.matching { it.name == "preReleaseBuild" }.configureEach {
            doFirst {
                check(appSigningReady) {
                    "Release signing is not configured for :$name. Set the matching signing " +
                        "properties (mobile: LURG_ANDROID_*, wear: NOTES_*) or one shared set. " +
                        "Use the same certificate for both APKs when Data Layer is required."
                }
            }
        }
    }
}
