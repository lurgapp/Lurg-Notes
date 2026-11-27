package pro.lurg.notes.api

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import pro.lurg.notes.security.E2eeV2Crypto
import pro.lurg.notes.security.E2eeEnvelope
import pro.lurg.notes.security.LurgRecovery
import pro.lurg.notes.security.SecureTokenStore
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.AEADBadTagException

data class E2eeDeviceStatus(val id: String, val name: String, val fingerprint: String, val status: String, val publicKey: String)
enum class E2eeAccess { NOT_CHECKED, NOT_REGISTERED, WAITING_FOR_APPROVAL, NEEDS_RECOVERY, NEEDS_KEY, READY }
data class E2eeSettings(val access: E2eeAccess, val devices: List<E2eeDeviceStatus> = emptyList())
class E2eeRecoveryRequiredException : IllegalStateException("Восстановите доверие с сохранённым ключом восстановления.")
class E2eeSetupRequiredException : IllegalStateException("Подключите облачную синхронизацию в разделе «Устройства и восстановление».")
class E2eeEnrollmentPendingException : IllegalStateException("Это устройство ожидает одобрения доверенным устройством.")
private class LurgRecoveryHttpException(val status: Int, val code: String?, message: String) : IllegalStateException(message)

/** Device registration and opaque UMK/recovery transport. Never logs requests. */
class E2eeDeviceClient(private val context: Context) {
  private val tokens = SecureTokenStore(context)
  private val crypto: E2eeV2Crypto get() = E2eeV2Crypto(context)
  private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

  suspend fun ensureActive(ownerId: String) = withContext(Dispatchers.IO) { registrationLock.withLock {
    val crypto = E2eeV2Crypto(context, ownerId)
    if (prepareAccountKey(ownerId, crypto)) return@withLock
    requireActive(ownerId, crypto)
    if (!crypto.hasUmk() && !downloadDeviceKey(ownerId, crypto)) throw E2eeSetupRequiredException()
    val now = android.os.SystemClock.elapsedRealtime()
    if (lastLinkOwner != ownerId || now - lastLinkAt >= TimeUnit.MINUTES.toMillis(15)) {
      lastLinkOwner = ownerId
      lastLinkAt = now
      try { linkAvailableCodes(ownerId, crypto) }
      catch (cancelled: CancellationException) { throw cancelled }
      catch (_: Exception) { /* Existing sync can proceed. Account settings can refresh the status. */ }
    }
  } }

  /** Initial setup checks the cloud envelope before creating any key material. */
  suspend fun bootstrapInitial(ownerId: String) = withContext(Dispatchers.IO) { registrationLock.withLock {
    verifyAccount(ownerId)
    val crypto = E2eeV2Crypto(context, ownerId)
    if (prepareAccountKey(ownerId, crypto)) return@withLock
    requireActive(ownerId, crypto)
    if (crypto.hasUmk() || downloadDeviceKey(ownerId, crypto)) error("Ключ заметок уже настроен.")
    val info = lurgCodesInfo(ownerId)
    val keys = info.getJSONArray("keys")
    if (hasRecovery(ownerId) || info.optBoolean("has_cloud") ||
      (0 until keys.length()).any { keys.getJSONObject(it).getBoolean("linked") }
    ) throw E2eeRecoveryRequiredException()
    check(keys.length() > 0) { "Выпустите recovery-коды в разделе «Безопасность Lurg ID», затем повторите подключение." }
    val umk = crypto.createUmk()
    try {
      crypto.commitRecovery(ownerId, requireCredential(ownerId), umk)
      uploadCapsules(ownerId, LurgRecovery.capsules(ownerId, keys, umk))
    } finally { umk.fill(0) }
  } }

  suspend fun settings(ownerId: String): E2eeSettings = withContext(Dispatchers.IO) { registrationLock.withLock {
    verifyAccount(ownerId)
    prepareAccountKey(ownerId, E2eeV2Crypto(context, ownerId))
    val credential = tokens.getProtectedValue("device_credential", ownerId)
      ?: return@withLock E2eeSettings(E2eeAccess.NOT_REGISTERED)
    val me = deviceRequest(ownerId, "/notes/e2ee/devices/me", credential)
    when {
      me.first == 401 || me.first == 403 -> E2eeSettings(E2eeAccess.NEEDS_RECOVERY)
      me.first !in 200..299 -> error("Не удалось проверить статус устройства.")
      deviceStatus(me.second) == "pending" -> E2eeSettings(E2eeAccess.WAITING_FOR_APPROVAL)
      else -> {
        val crypto = E2eeV2Crypto(context, ownerId)
        val hasKey = crypto.hasUmk() || downloadDeviceKey(ownerId, crypto)
        val access = when {
          hasKey -> E2eeAccess.READY
          hasRecovery(ownerId) -> E2eeAccess.NEEDS_RECOVERY
          else -> E2eeAccess.NEEDS_KEY
        }
        val response = deviceRequest(ownerId, "/notes/e2ee/devices", credential)
        if (response.first == 401 || response.first == 403) return@withLock E2eeSettings(E2eeAccess.NEEDS_RECOVERY)
        require(response.first in 200..299) { "Не удалось загрузить устройства." }
        val devices = JSONObject(response.second).getJSONArray("devices")
        E2eeSettings(access, List(devices.length()) { index ->
          val item = devices.getJSONObject(index)
          E2eeDeviceStatus(item.getString("id"), item.optString("name", "Устройство"),
            item.optString("public_key_fingerprint"), item.getString("status"), item.optString("public_key"))
        })
      }
    }
  } }

  suspend fun openWithAccount(ownerId: String): Boolean = withContext(Dispatchers.IO) {
    registrationLock.withLock { prepareAccountKey(ownerId, E2eeV2Crypto(context, ownerId)) }
  }

  private fun prepareAccountKey(owner: String, local: E2eeV2Crypto): Boolean {
    val credential = tokens.getProtectedValue("device_credential", owner)
    if (credential != null && local.hasUmk()) {
      val device = local.deviceId()
      val now = android.os.SystemClock.elapsedRealtime()
      if (lastAccountOwner == owner && lastAccountDevice == device && now - lastAccountCheck < ACCOUNT_CHECK_INTERVAL) {
        return lastAccountAvailable
      }
      var imported = 0
      var failure = ""
      local.withUmk { key ->
        val response = deviceRequest(owner, ACCOUNT_KEY, credential, "PUT",
          JSONObject().put("key", LurgRecovery.encode(key)).toString())
        imported = response.first
        failure = response.second
      }
      when (imported) {
        204, 404 -> return rememberAccountKey(owner, device, imported == 204)
        401, 403 -> Unit // A revoked or outdated device may enroll again with the current account session.
        else -> recoveryResponse(imported to failure)
      }
    }

    if (credential != null) {
      when (provisionAccountDevice(owner, local, credential)) {
        null -> return true
        "ACCOUNT_KEY_DEVICE_CONFLICT" -> Unit
        else -> return false
      }
    }
    val saved = tokens.getProtectedValue(ACCOUNT_DEVICE_STAGE, owner)?.let(::JSONObject)
    val stage = saved ?: JSONObject()
      .put("id", UUID.randomUUID().toString()).put("credential", LurgRecovery.credential())
      .also { tokens.setProtectedValue(ACCOUNT_DEVICE_STAGE, it.toString(), owner) }
    val staged = E2eeV2Crypto(context, owner, stage.getString("id"))
    val reason = provisionAccountDevice(owner, staged, stage.getString("credential"))
    if (reason == null || reason == "ACCOUNT_KEY_DEVICE_CONFLICT") {
      tokens.removeProtectedValue(ACCOUNT_DEVICE_STAGE, owner)
    }
    return reason == null
  }

  private fun provisionAccountDevice(owner: String, target: E2eeV2Crypto, credential: String): String? {
    val response = accountRequest(owner, "$ACCOUNT_KEY/device", "POST", JSONObject()
      .put("device_id", target.deviceId()).put("name", android.os.Build.MODEL.take(120))
      .put("public_key", target.publicKey()).put("credential_hash", LurgRecovery.credentialHash(credential)).toString())
    if (response.first == 404) return "ACCOUNT_KEY_DISABLED"
    val body = try {
      recoveryResponse(response)
    } catch (error: LurgRecoveryHttpException) {
      if (error.code == "ACCOUNT_KEY_MIGRATION_REQUIRED" || error.code == "ACCOUNT_KEY_DEVICE_CONFLICT") return error.code
      throw error
    }
    target.commitAccountKey(owner, credential, body.getString("wrapped_umk"))
    rememberAccountKey(owner, target.deviceId(), true)
    return null
  }

  private fun rememberAccountKey(owner: String, device: String, available: Boolean): Boolean {
    lastAccountOwner = owner
    lastAccountDevice = device
    lastAccountCheck = android.os.SystemClock.elapsedRealtime()
    lastAccountAvailable = available
    return available
  }

  private suspend fun verifyAccount(ownerId: String) {
    check(AuthClient(context).me()?.id == ownerId) { "Войдите в этот Lurg ID ещё раз." }
  }

  private fun hasRecovery(ownerId: String): Boolean {
    val response = accountRequest(ownerId, "/notes/e2ee/recovery", "GET")
    return when (response.first) {
      200 -> true
      404 -> false
      else -> error("Не удалось проверить сохранённый ключ восстановления.")
    }
  }

  private fun requireActive(ownerId: String, crypto: E2eeV2Crypto) {
    check(tokens.ownerId() == ownerId) { "Сессия владельца изменилась" }
    val current = tokens.getProtectedValue("device_credential", ownerId)
    val status = if (current != null) {
      val response = deviceRequest(ownerId, "/notes/e2ee/devices/me", current)
      if (response.first in listOf(401, 403)) throw E2eeRecoveryRequiredException()
      require(response.first in 200..299) { "Не удалось проверить статус устройства." }
      deviceStatus(response.second)
    } else {
      val response = accountRequest(ownerId, "/notes/e2ee/devices", "POST", JSONObject()
        .put("device_id", crypto.deviceId()).put("name", android.os.Build.MODEL.take(120)).put("public_key", crypto.publicKey()).toString())
      if (response.first == 409) throw E2eeRecoveryRequiredException()
      require(response.first in 200..299) { "Не удалось зарегистрировать устройство." }
      val body = JSONObject(response.second)
      check(tokens.ownerId() == ownerId) { "Сессия владельца изменилась" }
      tokens.setProtectedValue("device_credential", body.getString("device_credential"), ownerId)
      deviceStatus(response.second)
    }
    if (status == "pending") throw E2eeEnrollmentPendingException()
    if (status != "active") throw E2eeRecoveryRequiredException()
  }

  private fun deviceStatus(json: String) = JSONObject(json).getJSONObject("device").getString("status")

  private fun downloadDeviceKey(ownerId: String, crypto: E2eeV2Crypto): Boolean {
    val response = deviceRequest(ownerId, "/notes/e2ee/key-envelope", requireCredential(ownerId))
    if (response.first == 409) return false
    if (response.first in listOf(401, 403)) throw E2eeRecoveryRequiredException()
    require(response.first in 200..299) { "Не удалось получить ключ доверенного устройства." }
    crypto.unwrapAndSaveUmk(JSONObject(response.second).getString("wrapped_umk"), ownerId, crypto.deviceId())
    return true
  }

  suspend fun approve(device: E2eeDeviceStatus, ownerId: String) = withContext(Dispatchers.IO) {
    val crypto = E2eeV2Crypto(context, ownerId)
    check(tokens.ownerId() == ownerId) { "Сессия владельца изменилась" }
    require(device.status == "pending" && device.publicKey.isNotBlank())
    val wrapped = crypto.wrapUmkFor(device.publicKey, ownerId, device.id)
    val contextValue = "lurg-notes:v2:umk:$ownerId:${device.id}"
    val response = deviceRequest(ownerId, "/notes/e2ee/devices/${device.id}/approve", requireCredential(ownerId), "POST", JSONObject()
      .put("wrapped_umk", wrapped).put("wrap_algorithm", "RSA-OAEP-SHA-256").put("wrap_context", contextValue).toString())
    require(response.first in 200..299) { "Не удалось одобрить устройство (${response.first})" }
  }

  suspend fun revoke(deviceId: String) = withContext(Dispatchers.IO) {
    val ownerId = requireNotNull(tokens.ownerId())
    val response = deviceRequest(ownerId, "/notes/e2ee/devices/$deviceId/revoke", requireCredential(ownerId), "POST", "{}")
    require(response.first in 200..299) { "Не удалось отозвать устройство (${response.first})" }
  }

  /** Commit the new trusted device and key only after the server accepts the proof. */
  suspend fun recover(ownerId: String, recoverySecret: String) = withContext(Dispatchers.IO) { registrationLock.withLock {
    verifyAccount(ownerId)
    val response = accountRequest(ownerId, "/notes/e2ee/recovery", "GET")
    if (response.first == 404) error("Для этого Lurg ID ещё не настроен ключ восстановления.")
    require(response.first in 200..299) { "Не удалось получить данные восстановления." }
    val value = JSONObject(response.second)
    val salt = value.getString("recovery_salt")
    val envelope = E2eeEnvelope(value.getString("nonce"), value.getString("ciphertext"))
    val secret = recoverySecret.filterNot(Char::isWhitespace)
    val crypto = E2eeV2Crypto(context, ownerId)
    val umk = try {
      crypto.recoverUmk(secret, salt, envelope, ownerId)
    } catch (_: AEADBadTagException) {
      error("Ключ восстановления не подходит этому аккаунту.")
    } catch (_: IllegalArgumentException) {
      error("Проверьте формат ключа восстановления.")
    }
    try {
      var target = crypto
      var enrollment = enroll(target, ownerId, salt, secret)
      if (enrollment.first == 409) {
        target = E2eeV2Crypto(context, ownerId, UUID.randomUUID().toString())
        enrollment = enroll(target, ownerId, salt, secret)
      }
      if (enrollment.first == 403) error("Сервер отклонил ключ восстановления. Проверьте, что он сохранён для этого Lurg ID.")
      require(enrollment.first in 200..299) { "Не удалось восстановить доверие устройства." }
      target.commitRecovery(ownerId, JSONObject(enrollment.second).getString("device_credential"), umk)
    } finally { umk.fill(0) }
  } }

  suspend fun linkLurgCodes(ownerId: String): Int = withContext(Dispatchers.IO) { registrationLock.withLock {
    verifyAccount(ownerId)
    val crypto = E2eeV2Crypto(context, ownerId)
    requireActive(ownerId, crypto)
    if (!crypto.hasUmk() && !downloadDeviceKey(ownerId, crypto)) throw E2eeSetupRequiredException()
    linkAvailableCodes(ownerId, crypto)
  } }

  private fun linkAvailableCodes(ownerId: String, crypto: E2eeV2Crypto,
    keys: org.json.JSONArray = lurgCodesInfo(ownerId).getJSONArray("keys")): Int {
    if (keys.length() == 0) return 0
    crypto.withUmk { umk ->
      val missing = LurgRecovery.capsules(ownerId, keys, umk)
      if (missing.length() > 0) uploadCapsules(ownerId, missing)
    }
    return keys.length()
  }

  private fun lurgCodesInfo(ownerId: String): JSONObject {
    val response = deviceRequest(ownerId, "$LURG_RECOVERY/codes", requireCredential(ownerId))
    if (response.first == 404) return JSONObject().put("keys", org.json.JSONArray())
    return recoveryResponse(response)
  }

  private fun uploadCapsules(owner: String, capsules: org.json.JSONArray) {
    val body = JSONObject().put("capsules", capsules)
    recoveryResponse(deviceRequest(owner, "$LURG_RECOVERY/capsules", requireCredential(owner), "PUT", body.toString()))
  }

  suspend fun replaceDeviceWithLurgCode(owner: String, raw: String, keepOtherDevices: Boolean = false) = withContext(Dispatchers.IO) { registrationLock.withLock {
    verifyAccount(owner)
    val code = LurgRecovery.normalize(raw) ?: error("Введите полный recovery-код Lurg ID.")
    val selector = LurgRecovery.selector(code)
    val pending = tokens.getProtectedValue("lurg_recovery_stage", owner)?.let(::JSONObject)
    val stage = pending?.takeIf { it.optString("selector") == selector } ?: JSONObject()
      .put("selector", selector).put("device_id", UUID.randomUUID().toString()).put("credential", LurgRecovery.credential())
      .also { tokens.saveRecoveryStage(owner, it.toString()) }
    val id = stage.getString("device_id")
    val credential = stage.getString("credential")
    val request = LurgRecovery.attachProof(JSONObject().put("device_id", id)
      .put("credential_hash", LurgRecovery.credentialHash(credential)), code)
    val prepared = prepareRecovery(owner, selector, request)
    val crypto = E2eeV2Crypto(context, owner, id)
    val mode = prepared.getString("mode")
    val umk = when (mode) {
      "restore" -> LurgRecovery.decrypt(owner, code, prepared.getJSONObject("capsule"))
      "bootstrap", "retry" -> {
        val stored = stage.optString("key")
        if (stored.isNotBlank()) LurgRecovery.decode(stored) else {
          check(mode == "bootstrap") { "Нужен другой действующий recovery-код." }
          crypto.createUmk().also { value ->
            stage.put("key", LurgRecovery.encode(value))
            tokens.saveRecoveryStage(owner, stage.toString())
          }
        }
      }
      else -> error("Не удалось подготовить ключ заметок.")
    }
    try {
      val capsules = if (mode == "bootstrap")
        LurgRecovery.capsules(owner, prepared.getJSONArray("keys"), umk, includeLinked = true)
      else org.json.JSONArray()
      val body = request.put("name", android.os.Build.MODEL.take(120))
        .put("public_key", crypto.publicKey()).put("bootstrap", mode != "restore")
        .put("capsules", capsules).put("keep_devices", keepOtherDevices)
      val result = accountRequest(owner, "$LURG_RECOVERY/complete", "POST", body.toString())
      if (result.first == 409 && runCatching {
        JSONObject(result.second).optJSONObject("detail")?.optString("code")
      }.getOrNull() == "DEVICE_ID_CONFLICT") tokens.removeProtectedValue("lurg_recovery_stage", owner)
      recoveryResponse(result)
      crypto.commitRecovery(owner, credential, umk)
      tokens.removeProtectedValue("lurg_recovery_stage", owner)
      lastLinkOwner = null
    } finally { umk.fill(0) }
  } }

  private fun prepareRecovery(owner: String, selector: String, request: JSONObject): JSONObject {
    val path = "$LURG_RECOVERY/prepare"
    val payload = request.toString()
    try {
      return recoveryResponse(accountRequest(owner, path, "POST", payload))
    } catch (error: LurgRecoveryHttpException) {
      if (error.code != "CLOUD_KEY_NOT_LINKED") throw error
      val current = E2eeV2Crypto(context, owner)
      if (!current.hasUmk() || tokens.getProtectedValue("device_credential", owner) == null) throw error
      try {
        val keys = lurgCodesInfo(owner).getJSONArray("keys")
        if ((0 until keys.length()).none { keys.getJSONObject(it).getString("selector") == selector }) throw error
        linkAvailableCodes(owner, current, keys)
      } catch (linkError: LurgRecoveryHttpException) {
        if (linkError.status in listOf(401, 403)) throw error
        throw linkError
      }
      return recoveryResponse(accountRequest(owner, path, "POST", payload))
    }
  }

  private fun recoveryResponse(response: Pair<Int, String>): JSONObject {
    if (response.first in 200..299) return if (response.second.isEmpty()) JSONObject() else JSONObject(response.second)
    val detail = runCatching { JSONObject(response.second).opt("detail") }.getOrNull()
    val message = when (detail) {
      is JSONObject -> detail.optString("message")
      is String -> detail
      else -> ""
    }
    throw LurgRecoveryHttpException(response.first, (detail as? JSONObject)?.optString("code"),
      message.ifBlank { "Не удалось проверить коды Lurg ID. Повторите позже." })
  }

  private fun enroll(crypto: E2eeV2Crypto, ownerId: String, salt: String, secret: String): Pair<Int, String> {
    val id = crypto.deviceId()
    val key = crypto.publicKey()
    val proof = crypto.recoveryProof(secret, salt, ownerId, id, key)
    return accountRequest(ownerId, "/notes/e2ee/recovery/enroll", "POST", JSONObject()
      .put("device_id", id).put("name", android.os.Build.MODEL.take(120)).put("public_key", key)
      .put("recovery_proof", proof).toString())
  }

  fun deviceHeaders(ownerId: String): Pair<String, String> = E2eeV2Crypto(context, ownerId).deviceId() to requireCredential(ownerId)
  fun currentDeviceId(): String = crypto.deviceId()
  fun crypto(): E2eeV2Crypto = crypto

  private fun requireCredential(ownerId: String) = requireNotNull(tokens.getProtectedValue("device_credential", ownerId)) { "Устройство E2EE не зарегистрировано" }
  private fun accountRequest(ownerId: String, path: String, method: String, json: String? = null): Pair<Int, String> = request(ownerId, path, method, json, null)
  private fun deviceRequest(ownerId: String, path: String, credential: String, method: String = "GET", json: String? = null): Pair<Int, String> = request(ownerId, path, method, json, credential)
  private fun request(ownerId: String, path: String, method: String, json: String?, credential: String?): Pair<Int, String> {
    val token = tokens.getTokenForOwner(ownerId)
    val builder = Request.Builder().url(pro.lurg.notes.BuildConfig.API_BASE_URL + path).addHeader("Authorization", "Bearer $token")
    if (credential != null) builder.addHeader("X-Lurg-Notes-Device-Id", E2eeV2Crypto(context, ownerId).deviceId()).addHeader("X-Lurg-Notes-Device-Credential", credential)
    when (method) { "GET" -> builder.get(); "PUT" -> builder.put(requireNotNull(json).toRequestBody(JSON)); else -> builder.post(requireNotNull(json).toRequestBody(JSON)) }
    http.newCall(builder.build()).execute().use {
      val value = it.code to it.body?.string().orEmpty()
      check(tokens.isCurrentSession(ownerId, token)) { "Сессия владельца изменилась" }
      return value
    }
  }
  private companion object {
    const val ACCOUNT_KEY = "/notes/e2ee/account-key"
    const val ACCOUNT_DEVICE_STAGE = "account_device_stage"
    val ACCOUNT_CHECK_INTERVAL = TimeUnit.MINUTES.toMillis(5)
    var lastAccountOwner: String? = null
    var lastAccountDevice: String? = null
    var lastAccountCheck = 0L
    var lastAccountAvailable = false
    const val LURG_RECOVERY = "/notes/e2ee/lurg-recovery"
    var lastLinkOwner: String? = null
    var lastLinkAt = 0L
    val JSON = "application/json; charset=utf-8".toMediaType()
    // Manual first-device setup and background sync use separate client instances.
    // Serialize the registration and recovery/key commit across those instances.
    val registrationLock = Mutex()
  }
}
