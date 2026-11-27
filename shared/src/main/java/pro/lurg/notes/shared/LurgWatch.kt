package pro.lurg.notes.shared

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.Retrofit
import retrofit2.HttpException
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import java.io.IOException
import java.net.ProtocolException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

class LurgWatchChallenge internal constructor(
    val link: String, val displayCode: String, val expiresIn: Int,
    internal val poll: String, internal val device: String, internal val credential: String,
) {
    override fun toString() = "LurgWatchChallenge([redacted])"
}

internal class LurgWatchApi(private val api: LurgWatchEndpoints = lurgWatchEndpoints()) {
    private val alternate = if (BuildConfig.LURG_NOTES_URL == PRIMARY_WEAR_URL) {
        lurgWatchEndpoints("https://notes.lurg.pro/cloud/notes/e2ee/wear/")
    } else null
    @Volatile private var alternateUntil: Long? = null

    private suspend fun <T> read(action: suspend (LurgWatchEndpoints) -> T): T {
        val fallback = alternate ?: return action(api)
        val reverse = alternateUntil?.let { System.nanoTime() - it < 0 } == true
        try {
            return action(if (reverse) fallback else api)
        } catch (error: IOException) {
            if (error is SSLHandshakeException || error is SSLPeerUnverifiedException || error is ProtocolException) throw error
            currentCoroutineContext().ensureActive()
            return action(if (reverse) api else fallback).also {
                alternateUntil = if (reverse) null else System.nanoTime() + TimeUnit.MINUTES.toNanos(2)
            }
        }
    }
    suspend fun start(name: String): LurgWatchChallenge = withContext(Dispatchers.IO) {
        val store = keyStore()
        store.aliases().toList().filter { it.startsWith(KEY_PREFIX) }.forEach(store::deleteEntry)
        val device = UUID.randomUUID().toString()
        val credential = randomCredential()
        val publicKey = KeyPairGenerator.getInstance("RSA", KEYSTORE).apply {
            initialize(KeyGenParameterSpec.Builder(alias(device), KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(2048)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build())
        }.generateKeyPair().public
        try {
            val challenge = api.pair(LurgPairRequest(device, name.take(120), encode(publicKey.encoded), digest(credential)))
            LurgWatchChallenge("https://notes.lurg.pro/wear/approve?account=lurg#${challenge.approval}",
                challenge.displayCode, challenge.expiresIn, challenge.poll, device, credential)
        } catch (failure: Exception) {
            withContext(NonCancellable) { forgetPair(device) }
            throw failure
        }
    }

    suspend fun exchange(challenge: LurgWatchChallenge): Session? = withContext(Dispatchers.IO) {
        val registration = api.exchange(WearPoll(challenge.poll))
        if (registration.status == "waiting") return@withContext null
        check(registration.status == "approved" && registration.device == challenge.device)
        val owner = UUID.fromString(registration.owner).toString()
        val expectedContext = "lurg-notes:v2:wear:$owner:${challenge.device}".toByteArray()
        val privateKey = keyStore().getKey(alias(challenge.device), null)
        val bytes = Cipher.getInstance("RSA/ECB/OAEPPadding").run {
            init(Cipher.DECRYPT_MODE, privateKey,
                OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT))
            doFinal(decode(requireNotNull(registration.wrapped)))
        }
        try {
            check(bytes.size == expectedContext.size + 32 &&
                MessageDigest.isEqual(expectedContext, bytes.copyOfRange(0, expectedContext.size)))
            val key = bytes.copyOfRange(expectedContext.size, bytes.size)
            try {
                Session(challenge.credential, "", requireNotNull(registration.email),
                    "lurg:$owner", challenge.device, lurgKey = encode(key))
            } finally { key.fill(0) }
        } finally { bytes.fill(0) }
    }

    suspend fun forgetPair(device: String) = withContext(Dispatchers.IO) {
        keyStore().deleteEntry(alias(device))
    }

    suspend fun pull(session: Session, cursor: Long, wait: Int? = null): LurgNotePage {
        val page = read { it.pull(session.id, session.access, cursor, wait, segmented = true) }
        val documents = page.documents.map { document ->
            val length = document.ciphertextLength
            if (document.ciphertext.isNotEmpty() || length == null) return@map document
            if (length !in 1..2_000_000) throw IOException("Invalid encrypted note size")
            val noteId = requireNotNull(document.id)
            val ciphertext = StringBuilder(length)
            coroutineScope {
                val count = (length + PART_SIZE - 1) / PART_SIZE
                for (batch in (0 until count).chunked(4)) {
                    val parts = batch.map { index ->
                        async {
                            val part = try {
                                read { endpoint ->
                                    endpoint.documentPart(session.id, session.access, noteId, document.revision, index)
                                        .use { it.string() }
                                }
                            } catch (error: HttpException) {
                                if (error.code() == 404) throw IOException("Encrypted note changed during download", error)
                                throw error
                            }
                            if (part.length != minOf(PART_SIZE, length - index * PART_SIZE)) {
                                throw IOException("Incomplete encrypted note part")
                            }
                            part
                        }
                    }.awaitAll()
                    parts.forEach { ciphertext.append(it) }
                }
            }
            document.copy(ciphertext = ciphertext.toString())
        }
        return page.copy(documents = documents)
    }

    suspend fun put(session: Session, note: NoteEntity) {
        val value = lurgDocument(note)
        val updated = api.put(session.id, session.access, note.id,
            withContext(Dispatchers.Default) { envelope(session, note, value) })
        check(updated.revision == note.version + 1)
    }

    suspend fun logout(device: String, credential: String) = api.logout(device, credential)

    private fun envelope(session: Session, note: NoteEntity, value: JSONObject): LurgNoteEnvelope {
        val bytes = value.toString().toByteArray(Charsets.UTF_8)
        try {
            return withKey(session) { key ->
                val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
                cipher.updateAAD(documentContext(session, note.id))
                val ciphertext = cipher.doFinal(bytes)
                val hash = Mac.getInstance("HmacSHA256").run {
                    init(SecretKeySpec(key.encoded, "HmacSHA256"))
                    doFinal(bytes)
                }
                LurgNoteEnvelope(2, 2, "AES-256-GCM", encode(cipher.iv), encode(ciphertext),
                    encode(hash), note.version + 1, note.version)
            }
        } finally { bytes.fill(0) }
    }

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val KEY_PREFIX = "lurg_notes_watch_pair_"
        private fun alias(device: String) = "$KEY_PREFIX$device"
        private fun keyStore() = KeyStore.getInstance(KEYSTORE).apply { load(null) }
    }
}

internal fun decodeLurgDocument(session: Session, document: LurgNoteEnvelope): NoteEntity {
    val id = requireNotNull(document.id)
    check(UUID.fromString(id).toString() == id && document.format == 2 && document.keyVersion == 2 &&
        document.algorithm == "AES-256-GCM")
    val bytes = withKey(session) { key ->
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, decode(document.nonce)))
            updateAAD(documentContext(session, id))
            doFinal(decode(document.ciphertext))
        }
    }
    val value = try { JSONObject(bytes.toString(Charsets.UTF_8)) } finally { bytes.fill(0) }
    return NoteEntity(
        session.owner, id, value.optString("title"), value.optString("markdown"), false,
        requireNotNull(document.updatedAt), null, document.revision, id, null, value.toString(),
    )
}

internal fun lurgDocument(note: NoteEntity): JSONObject =
    (note.lurgDocument?.let(::JSONObject) ?: JSONObject().put("blocks", JSONArray()))
        .put("title", note.title).put("markdown", note.markdown).put("updated_at", note.updatedAt)

internal fun toggleLurgDocument(note: NoteEntity, task: MarkdownTask, updatedMarkdown: String): String? {
    val value = lurgDocument(note)
    val blocks = value.optJSONArray("blocks")
    if (blocks != null && blocks.length() > 0) {
        val structuredTasks = (0 until blocks.length()).mapNotNull { blocks.optJSONObject(it) }
            .filter { it.optString("type") == "checklist" }
        val markdownTasks = parseMarkdown(note.markdown).mapNotNull { it.task }
        val index = markdownTasks.indexOf(task)
        if (markdownTasks.size != structuredTasks.size || index < 0) return null
        val content = structuredTasks[index].optJSONObject("content") ?: return null
        if (content.optBoolean("checked") != task.checked) return null
        content.put("checked", !task.checked)
    }
    return value.put("markdown", updatedMarkdown).toString()
}

private fun documentContext(session: Session, noteId: String) =
    "lurg-notes:v2:${session.owner.removePrefix("lurg:")}:$noteId".toByteArray(Charsets.UTF_8)

private inline fun <T> withKey(session: Session, block: (SecretKeySpec) -> T): T {
    val bytes = decode(requireNotNull(session.lurgKey))
    return try {
        require(bytes.size == 32)
        block(SecretKeySpec(bytes, "AES"))
    } finally { bytes.fill(0) }
}

private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
private fun decode(value: String) = Base64.decode(value, Base64.NO_WRAP)
private fun digest(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
    .joinToString("") { "%02x".format(it) }
private fun randomCredential(): String =
    Base64.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes), Base64.NO_WRAP or Base64.NO_PADDING or Base64.URL_SAFE)

internal data class LurgPairRequest(
    @SerializedName("device_id") val device: String, val name: String,
    @SerializedName("public_key") val publicKey: String,
    @SerializedName("credential_hash") val credential: String,
)

internal data class LurgPairExchange(
    val status: String,
    @SerializedName("device_id") val device: String?,
    @SerializedName("user_id") val owner: String?,
    val email: String?,
    @SerializedName("wrapped_umk") val wrapped: String?,
)

internal data class LurgNoteEnvelope(
    @SerializedName("format_version") val format: Int,
    @SerializedName("key_version") val keyVersion: Int,
    val algorithm: String, val nonce: String, val ciphertext: String,
    @SerializedName("content_hash") val hash: String,
    @SerializedName("document_revision") val revision: Int,
    @SerializedName("base_document_revision") val baseRevision: Int?,
    @SerializedName("note_id") val id: String? = null,
    @SerializedName("updated_at") val updatedAt: String? = null,
    @SerializedName("ciphertext_length") val ciphertextLength: Int? = null,
)

internal data class LurgTombstone(
    @SerializedName("note_id") val id: String,
    @SerializedName("deleted_at") val at: String,
)
internal data class LurgNotePage(
    val documents: List<LurgNoteEnvelope>, val tombstones: List<LurgTombstone>,
    @SerializedName("next_cursor") val next: Long,
    @SerializedName("has_more") val more: Boolean,
)

private const val DEVICE = "X-Lurg-Notes-Device-Id"
private const val CREDENTIAL = "X-Lurg-Notes-Device-Credential"
private const val PART_SIZE = 2048
private const val PRIMARY_WEAR_URL = "https://api.lurg.pro/notes/e2ee/wear/"
internal interface LurgWatchEndpoints {
    @POST("pair") suspend fun pair(@Body request: LurgPairRequest): WearChallenge
    @POST("exchange") suspend fun exchange(@Body request: WearPoll): LurgPairExchange
    @GET("sync") suspend fun pull(@Header(DEVICE) device: String, @Header(CREDENTIAL) credential: String,
        @Query("cursor") cursor: Long, @Query("wait") wait: Int?, @Query("segmented") segmented: Boolean): LurgNotePage
    @GET("documents/{noteId}/revisions/{revision}/parts/{index}")
    suspend fun documentPart(@Header(DEVICE) device: String, @Header(CREDENTIAL) credential: String,
        @Path("noteId") noteId: String, @Path("revision") revision: Int, @Path("index") index: Int): ResponseBody
    @PUT("documents/{noteId}") suspend fun put(@Header(DEVICE) device: String, @Header(CREDENTIAL) credential: String,
        @Path("noteId") noteId: String, @Body envelope: LurgNoteEnvelope): LurgNoteEnvelope
    @POST("logout") suspend fun logout(@Header(DEVICE) device: String, @Header(CREDENTIAL) credential: String)
}

private fun lurgWatchEndpoints(baseUrl: String = BuildConfig.LURG_NOTES_URL): LurgWatchEndpoints = Retrofit.Builder()
    .baseUrl(baseUrl)
    .client(OkHttpClient.Builder().callTimeout(40, TimeUnit.SECONDS).readTimeout(28, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false)
        .addInterceptor { chain ->
            val request = chain.request()
            val part = request.url.encodedPath.contains("/parts/")
            (if (part) chain.withReadTimeout(8, TimeUnit.SECONDS) else chain).proceed(request)
        }.build())
    .addConverterFactory(GsonConverterFactory.create()).build().create(LurgWatchEndpoints::class.java)
