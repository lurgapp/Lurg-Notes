package pro.lurg.notes

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import pro.lurg.notes.api.AuthClient
import pro.lurg.notes.api.E2eeDeviceClient
import pro.lurg.notes.api.EncryptedNotesSyncClient
import pro.lurg.notes.data.NoteEntity
import pro.lurg.notes.security.SecureTokenStore
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class NativeNotesAccountKeyTest {
  @Test fun twoKeystoreIdentitiesOpenOneAccountKey(): Unit = runBlocking {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context = instrumentation.targetContext
    val args = InstrumentationRegistry.getArguments()
    val email = args.getString("notesAccountTestEmail")
    val password = args.getString("notesAccountTestPassword")
    assumeTrue(BuildConfig.DEBUG && context.packageName == "pro.lurg.notes.uitest" &&
      BuildConfig.API_BASE_URL == "http://127.0.0.1:18440" && email != null && password != null)

    val auth = AuthClient(context)
    val devices = E2eeDeviceClient(context)
    val owner = auth.login(requireNotNull(email), requireNotNull(password)).id
    devices.ensureActive(owner)
    val first = devices.currentDeviceId()
    val note = UUID.randomUUID().toString()
    val time = "2026-11-23T00:00:00Z"
    val markdown = "Заметка с первого телефона"
    EncryptedNotesSyncClient(context).upload(owner,
      NoteEntity(note, owner, "Notes account QA", markdown, 1, time, time, "local", true, 0), emptyList())

    // New installation identity and Keystore aliases in an isolated test package.
    val tokens = SecureTokenStore(context)
    for (name in listOf("device_id", "device_credential", "umk_cipher", "umk_nonce")) {
      tokens.removeProtectedValue(name, owner)
    }
    assertEquals(owner, auth.login(email, password).id)
    devices.ensureActive(owner)
    val second = devices.currentDeviceId()
    assertNotEquals(first, second)
    assertEquals(markdown, EncryptedNotesSyncClient(context).downloadOne(owner, note)?.note?.markdown)
    val active = devices.settings(owner).devices.filter { it.status == "active" }.map { it.id }.toSet()
    assertEquals(setOf(first, second), active)
  }
}
