package pro.lurg.notes.sync

import java.net.SocketTimeoutException
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import pro.lurg.notes.api.NotesSyncTransport

class NotesSyncTransportTest {
  @Test fun timeoutResendsTheSameEncryptedRevisionToTheFirstPartyFallback() {
    val body = """{"ciphertext":"synthetic-envelope","base_document_revision":3,"document_revision":4}"""
    val request = Request.Builder().url("https://api.lurg.pro/notes/e2ee/documents/test?key=value")
      .header("Authorization", "Bearer synthetic").header("X-Lurg-Notes-Device-Credential", "synthetic")
      .put(body.toRequestBody()).build()
    val primary = OkHttpClient.Builder().addInterceptor { throw SocketTimeoutException() }.build()
    val alternate = OkHttpClient.Builder().addInterceptor { chain ->
      val retry = chain.request()
      assertEquals("https://notes.lurg.pro/cloud/notes/e2ee/documents/test?key=value", retry.url.toString())
      assertEquals("PUT", retry.method)
      assertEquals(request.headers, retry.headers)
      assertSame(request.body, retry.body)
      val buffer = Buffer()
      retry.body!!.writeTo(buffer)
      assertEquals(body, buffer.readUtf8())
      response(retry, 200)
    }.build()
    var checks = 0
    assertEquals(200, NotesSyncTransport(primary, alternate).execute(request) { checks++ }.first)
    assertEquals(2, checks)
  }

  @Test fun conflictsAndNonProductionHostsNeverUseTheFallback() {
    val unusedAlternate = OkHttpClient.Builder().addInterceptor { error("Unexpected retry") }.build()
    val conflict = OkHttpClient.Builder().addInterceptor { response(it.request(), 409) }.build()
    val request = Request.Builder().url("https://api.lurg.pro/notes/e2ee/documents/test").build()
    assertEquals(409, NotesSyncTransport(conflict, unusedAlternate).execute(request) {}.first)

    val timeout = OkHttpClient.Builder().addInterceptor { throw SocketTimeoutException() }.build()
    val debug = request.newBuilder().url("https://example.test/notes/e2ee/documents/test").build()
    assertThrows(SocketTimeoutException::class.java) {
      NotesSyncTransport(timeout, unusedAlternate).execute(debug) {}
    }
  }

  private fun response(request: Request, code: Int) = Response.Builder()
    .request(request).protocol(Protocol.HTTP_1_1).code(code).message("Fixture")
    .body("{}".toResponseBody()).build()
}
