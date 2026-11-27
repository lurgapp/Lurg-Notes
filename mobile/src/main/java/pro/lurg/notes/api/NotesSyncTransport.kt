package pro.lurg.notes.api

import java.io.IOException
import java.net.ProtocolException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request

/** Retries only the same authenticated, revision-checked request. */
internal class NotesSyncTransport(
  private val primary: OkHttpClient = OkHttpClient.Builder()
    .followRedirects(false).followSslRedirects(false)
    .connectTimeout(6, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS)
    .writeTimeout(8, TimeUnit.SECONDS).callTimeout(14, TimeUnit.SECONDS).build(),
  private val alternate: OkHttpClient = primary.newBuilder()
    .protocols(listOf(Protocol.HTTP_1_1)).readTimeout(12, TimeUnit.SECONDS)
    .writeTimeout(12, TimeUnit.SECONDS).callTimeout(18, TimeUnit.SECONDS).build(),
) {
  @Volatile private var preferAlternateUntil: Long? = null

  fun execute(request: Request, requireCurrentSession: () -> Unit): Pair<Int, String> {
    val fallback = fallbackUrl(request.url)?.let { request.newBuilder().url(it).build() }
    val reverse = fallback != null && preferAlternateUntil?.let { System.nanoTime() - it < 0 } == true
    val firstClient = if (reverse) alternate else primary
    val firstRequest = if (reverse) requireNotNull(fallback) else request
    requireCurrentSession()
    try {
      val response = exchange(firstClient, firstRequest)
      if (fallback == null || response.first !in retryableStatuses) return response
    } catch (error: IOException) {
      if (fallback == null || error is SSLHandshakeException || error is SSLPeerUnverifiedException ||
          error is ProtocolException) throw error
    }

    requireCurrentSession()
    val response = if (reverse) exchange(primary, request) else exchange(alternate, requireNotNull(fallback))
    if (response.first in 200..299) {
      preferAlternateUntil = if (reverse) null else System.nanoTime() + TimeUnit.MINUTES.toNanos(2)
    }
    return response
  }

  private fun exchange(client: OkHttpClient, request: Request): Pair<Int, String> =
    client.newCall(request).execute().use { response -> response.code to response.body?.string().orEmpty() }

  private fun fallbackUrl(url: HttpUrl): HttpUrl? {
    if (url.scheme != "https" || url.host != "api.lurg.pro" || url.port != 443 ||
        !url.encodedPath.startsWith("/notes/e2ee/")) return null
    return url.newBuilder().host("notes.lurg.pro").encodedPath("/cloud" + url.encodedPath).build()
  }

  private companion object { val retryableStatuses = setOf(408, 500, 502, 503, 504) }
}
