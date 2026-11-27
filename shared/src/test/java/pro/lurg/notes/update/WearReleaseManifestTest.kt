package pro.lurg.notes.update

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Guards the checked-in Wear OS update manifest with the same parser and
 * validation rules that run on the watch. A mismatch here would make the
 * on-device updater reject an otherwise published release.
 */
class WearReleaseManifestTest {
    private val commonSigner = "053fe44fabe00e67309a277918606968f6225cf1c5a1eac31448f8c620b373c0"
    private val config = NativeUpdateConfig(
        appId = "notes-wear",
        packageName = "pro.lurg.notes",
        manifestUrl = "https://notes.lurg.pro/wear/update.json",
        apkHost = "notes.lurg.pro",
        apkPathPrefix = "/download/",
        filePrefix = "lurg-notes-wear",
        pinnedSignerSha256 = commonSigner,
        installedCode = 8,
        installedName = "1.2.5",
        minSdk = 30,
        updateChannelId = "lurg_notes_wear_updates",
    )

    private fun manifest(): String {
        val path = requireNotNull(System.getProperty("lurg.wear.manifest")) {
            "lurg.wear.manifest test system property is not configured"
        }
        return File(path).readText()
    }

    @Test
    fun checkedInWearManifestMatchesClientPolicy() {
        val release = NativeUpdatePolicy.parse(manifest(), config)

        assertEquals("android", release.platform)
        assertEquals("pro.lurg.notes", release.packageName)
        assertEquals(9, release.versionCode)
        assertEquals("1.2.6", release.versionName)
        assertEquals(commonSigner, release.signingCertificateSha256)
        assertEquals("Lurg Notes 1.2.6", release.title)
        assertTrue(release.changelog.isNotEmpty())
        assertTrue(release.sizeBytes in 1..NativeUpdatePolicy.MAX_APK_BYTES)
        assertEquals(
            "https://notes.lurg.pro/download/lurg-notes-wear-${release.versionCode}-${release.sha256}.apk",
            release.apkUrl,
        )
    }

    @Test
    fun manifestWithAnotherCertificateIsRejected() {
        try {
            NativeUpdatePolicy.parse(manifest(), config.copy(pinnedSignerSha256 = "b".repeat(64)))
            fail("Manifest with an unexpected signer was accepted")
        } catch (_: UpdateSecurityException) {
            // Expected: the on-device updater pins the shared certificate.
        }
    }
}
