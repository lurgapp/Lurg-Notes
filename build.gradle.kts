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

// Both APKs use applicationId pro.lurg.notes and must share one release
// certificate for Google Play pairing and Wearable Data Layer. The phone key
// (LURG_ANDROID_*) is the canonical production identity. Legacy NOTES_* keys
// are accepted only as a fallback when no LURG_ANDROID_* key is configured.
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

// One common set for both modules. LURG_ANDROID_* wins; NOTES_* is a legacy
// fallback so self-hosted builds keep working when no phone key is present.
val commonStorePath = signingValue("LURG_ANDROID_KEYSTORE_PATH", "NOTES_KEYSTORE", "storeFile")
val commonStorePassword = signingValue("LURG_ANDROID_KEYSTORE_PASSWORD", "NOTES_STORE_PASSWORD", "storePassword")
val commonKeyAlias = signingValue("LURG_ANDROID_KEY_ALIAS", "NOTES_KEY_ALIAS", "keyAlias")
val commonKeyPassword = signingValue("LURG_ANDROID_KEY_PASSWORD", "NOTES_KEY_PASSWORD", "keyPassword")
val commonStoreFile = commonStorePath?.let { rootProject.file(it) }
val commonSigningReady = listOf(
    commonStorePath, commonStorePassword, commonKeyAlias, commonKeyPassword,
).all { !it.isNullOrBlank() } && commonStoreFile?.isFile == true

// Debug builds always share one public debug key so Data Layer works locally.
val debugKeystore = file("keystore/debug.keystore")

val releaseRequested = gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }
if (!commonSigningReady && releaseRequested) {
    logger.warn(
        "Release signing is not configured (LURG_ANDROID_* / NOTES_*). " +
            "Release APKs will fall back to keystore/debug.keystore or remain unsigned. " +
            "Do not publish fallback APKs.",
    )
}

subprojects {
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
                if (commonSigningReady) {
                    create("release") {
                        storeFile = requireNotNull(commonStoreFile)
                        storePassword = commonStorePassword
                        keyAlias = commonKeyAlias
                        keyPassword = commonKeyPassword
                    }
                }
            }

            buildTypes {
                getByName("debug") {
                    if (debugKeystore.exists()) signingConfig = signingConfigs.getByName("debug")
                }
                getByName("release") {
                    when {
                        commonSigningReady -> signingConfig = signingConfigs.getByName("release")
                        debugKeystore.exists() -> signingConfig = signingConfigs.getByName("debug")
                    }
                }
            }
        }
    }
}
