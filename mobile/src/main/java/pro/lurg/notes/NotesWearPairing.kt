package pro.lurg.notes

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import pro.lurg.notes.api.AuthClient
import pro.lurg.notes.api.AuthUser
import pro.lurg.notes.api.E2eeDeviceClient
import pro.lurg.notes.api.E2eeEnrollmentPendingException
import pro.lurg.notes.api.E2eeRecoveryRequiredException
import pro.lurg.notes.api.E2eeSetupRequiredException
import pro.lurg.notes.capture.PairConfirmationSheet
import pro.lurg.notes.security.E2eeV2Crypto
import pro.lurg.notes.security.SecureTokenStore
import java.security.KeyFactory
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

internal fun notesWearLink(uri: Uri): String? = uri.encodedFragment?.takeIf {
  uri.scheme == "https" && uri.encodedAuthority == "notes.lurg.pro" && uri.encodedPath == "/wear/approve" &&
    uri.encodedQuery == "account=lurg" && it.matches(Regex("[A-Za-z0-9_-]{43}"))
}

@Composable
internal fun NotesWearPairing(user: AuthUser, approval: String, close: () -> Unit, success: () -> Unit) {
  val context = LocalContext.current.applicationContext
  val client = remember(context, user.id) { NotesWearClient(context, user.id) }
  val scope = rememberCoroutineScope()
  var info by remember(approval, user.id) { mutableStateOf<WatchApproval?>(null) }
  var error by remember(approval, user.id) { mutableStateOf<String?>(null) }
  var busy by remember(approval, user.id) { mutableStateOf(false) }

  LaunchedEffect(approval, user.id) {
    try {
      info = client.inspect(approval)
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (failure: Exception) {
      error = wearError(failure)
    }
  }

  PairConfirmationSheet(
    device = info?.name, code = info?.displayCode, account = user.email, error = error, busy = busy,
    confirm = info?.let { watch ->
      {
        scope.launch {
          busy = true
          error = null
          try {
            client.approve(approval, watch)
            success()
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (failure: Exception) {
            error = wearError(failure)
            if (failure is WearHttpError && failure.status in setOf(409, 410)) info = null
          } finally {
            busy = false
          }
        }
        Unit
      }
    },
    close = close,
  )
}

private class WatchApproval(val id: String, val name: String, val displayCode: String, val publicKey: String)
private class WearHttpError(val status: Int) : Exception()

private fun wearError(failure: Exception): String = when (failure) {
  is E2eeEnrollmentPendingException ->
    "Этот телефон ещё не одобрен. Подтвердите его в разделе «Устройства и восстановление» с доверенного устройства или восстановите доступ ключом."
  is E2eeRecoveryRequiredException ->
    "Восстановите доступ к заметкам на телефоне в разделе «Устройства и восстановление»."
  is E2eeSetupRequiredException ->
    "Сначала настройте ключ восстановления в разделе «Устройства и восстановление», затем повторите вход на часах."
  is WearHttpError -> when (failure.status) {
    401 -> "Войдите в Lurg ID ещё раз."
    403 -> "Для входа на часах нужно одобрить телефон в разделе «Устройства и восстановление»."
    409 -> "Вход уже подтверждён или код заменён. Откройте новый QR на часах."
    410 -> "QR-код истёк. Обновите его на часах."
    429 -> "Слишком много попыток. Повторите через минуту."
    else -> "Сервис входа на часах временно недоступен."
  }
  else -> "Не удалось связаться с сервером часов."
}

private class NotesWearClient(private val context: Context, private val owner: String) {
  private val store = SecureTokenStore(context)
  private val devices = E2eeDeviceClient(context)
  private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).followRedirects(false).build()

  suspend fun inspect(code: String): WatchApproval = withContext(Dispatchers.IO) {
    val value = post("inspect", JSONObject().put("approval_code", code))
    WatchApproval(value.getString("device_id"), value.getString("device_name"), value.getString("display_code"), value.getString("public_key"))
  }

  suspend fun approve(code: String, watch: WatchApproval) = withContext(Dispatchers.IO) {
    if (AuthClient(context).me()?.id != owner) throw WearHttpError(401)
    devices.ensureActive(owner)
    val state = "lurg-notes:v2:wear:$owner:${watch.id}"
    val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.decode(watch.publicKey, Base64.NO_WRAP)))
    val cipher = Cipher.getInstance("RSA/ECB/OAEPPadding").apply {
      init(Cipher.ENCRYPT_MODE, key, OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT))
    }
    var wrapped = ""
    E2eeV2Crypto(context, owner).withUmk { umk ->
      val payload = state.toByteArray(Charsets.UTF_8) + umk
      try { wrapped = Base64.encodeToString(cipher.doFinal(payload), Base64.NO_WRAP) }
      finally { payload.fill(0) }
    }
    post("approve", JSONObject().put("approval_code", code).put("wrap_context", state)
      .put("wrapped_umk", wrapped), devices.deviceHeaders(owner))
    Unit
  }

  private suspend fun post(action: String, payload: JSONObject, device: Pair<String, String>? = null): JSONObject {
    fun call(): Pair<Int, String> {
      val token = store.getTokenForOwner(owner) ?: throw WearHttpError(401)
      val builder = Request.Builder().url("${BuildConfig.API_BASE_URL}/notes/e2ee/wear/$action")
        .header("Authorization", "Bearer $token")
        .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
      if (device != null) builder.header("X-Lurg-Notes-Device-Id", device.first)
        .header("X-Lurg-Notes-Device-Credential", device.second)
      return http.newCall(builder.build()).execute().use { response ->
        if (!store.isCurrentSession(owner, token)) throw WearHttpError(401)
        response.code to response.body?.string().orEmpty()
      }
    }
    var result = call()
    if (result.first == 401 && AuthClient(context).me()?.id == owner) result = call()
    if (result.first !in 200..299) throw WearHttpError(result.first)
    return JSONObject(result.second)
  }
}
