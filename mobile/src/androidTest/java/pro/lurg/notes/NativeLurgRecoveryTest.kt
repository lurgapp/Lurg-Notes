package pro.lurg.notes

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import pro.lurg.notes.api.AuthClient
import pro.lurg.notes.api.E2eeDeviceClient
import pro.lurg.notes.api.EncryptedNotesSyncClient
import pro.lurg.notes.api.NotesAuthHttpException
import pro.lurg.notes.data.NoteEntity
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class NativeLurgRecoveryTest {
  @Test fun accountCodeReplacesDeviceAndOpensExistingCloudNotes(): Unit = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    assumeTrue(BuildConfig.DEBUG && context.packageName == "pro.lurg.notes.uitest" &&
      BuildConfig.API_BASE_URL == "http://127.0.0.1:18439")
    val fixtureFile = File(context.filesDir, "lurg-recovery-fixture.json")
    assumeTrue(fixtureFile.isFile)
    val fixture = JSONObject(fixtureFile.readText())
    val auth = AuthClient(context)
    val devices = E2eeDeviceClient(context)
    val sync = EncryptedNotesSyncClient(context)
    val email = fixture.getString("email")
    val password = fixture.getString("password")
    val existingLoginCode = fixture.getString("login_code")
    val owner = auth.login(email, password, existingLoginCode).id
    devices.bootstrapInitial(owner)
    val originalDevice = devices.currentDeviceId()
    val noteId = UUID.randomUUID().toString()
    val now = "2026-11-23T00:00:00Z"
    val markdown = "- [x] Сохранённая зашифрованная заметка"
    val note = NoteEntity(noteId, owner, "Recovery QA", markdown, 1, now, now, "local", true, 0)
    sync.upload(owner, note, emptyList())
    assertTrue(devices.linkLurgCodes(owner) > 0)

    // Rotate on the account portal while the trusted phone is still signed in.
    // The replacement code has no capsule until the recovery flow links it.
    val recoveryCode = rotateCodes(email, password, fixture)
    assertEquals(owner, auth.login(email, password, recoveryCode).id)
    devices.replaceDeviceWithLurgCode(owner, recoveryCode)

    val newDevice = devices.currentDeviceId()
    assertNotEquals(originalDevice, newDevice)
    assertEquals("revoked", devices.settings(owner).devices.single { it.id == originalDevice }.status)
    assertEquals("active", devices.settings(owner).devices.single { it.id == newDevice }.status)
    assertEquals(markdown, sync.downloadOne(owner, noteId)?.note?.markdown)
    val rejected = runCatching { auth.login(email, password, recoveryCode) }.exceptionOrNull()
    assertEquals("INVALID_SECOND_FACTOR", (rejected as? NotesAuthHttpException)?.detailCode)
  }

  private fun rotateCodes(email: String, password: String, fixture: JSONObject): String {
    val http = OkHttpClient()
    val url = "${BuildConfig.API_BASE_URL}/v1/auth/account"
    val json = "application/json".toMediaType()
    val login = JSONObject().put("email", email).put("password", password)
      .put("second_factor", fixture.getString("portal_code"))
    val cookie = http.newCall(Request.Builder().url("$url/login")
      .header("Origin", "https://auth.lurg.pro").post(login.toString().toRequestBody(json)).build())
      .execute().use { response ->
        assertEquals(204, response.code)
        requireNotNull(response.header("Set-Cookie")).substringBefore(';')
      }
    val rotate = JSONObject().put("password", password).put("second_factor", fixture.getString("rotate_code"))
    return http.newCall(Request.Builder().url("$url/recovery/rotate").header("Origin", "https://account.lurg.pro")
      .header("Cookie", cookie).post(rotate.toString().toRequestBody(json)).build()).execute().use { response ->
        assertEquals(200, response.code)
        JSONObject(requireNotNull(response.body).string()).getJSONArray("codes").getString(0)
    }
  }
}
