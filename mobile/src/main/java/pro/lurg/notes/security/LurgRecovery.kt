package pro.lurg.notes.security

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPrivateKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal object LurgRecovery {
  private val order = BigInteger("FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16)
  private val format = Regex("[A-F0-9]{20}|[A-F0-9]{32}")

  fun normalize(raw: String): String? = raw.filterNot { it.isWhitespace() || it == '-' }
    .uppercase(Locale.ROOT).takeIf(format::matches)

  fun loginFactor(raw: String): String = normalize(raw)?.takeIf { it.length == 32 }
    ?.let { "proof:" + hex("lurg-recovery:proof:v1:$it") } ?: raw.trim()

  fun selector(code: String) = hex("lurg-recovery:selector:v1:$code")
  fun credentialHash(credential: String) = hex(credential)
  fun credential(): String = Base64.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes),
    Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

  fun attachProof(request: JSONObject, code: String): JSONObject = if (code.length == 20) {
    request.put("legacy_code", code)
  } else {
    request.put("selector", selector(code)).put("proof", hex("lurg-recovery:proof:v1:$code"))
  }

  fun capsules(owner: String, keys: JSONArray, umk: ByteArray, includeLinked: Boolean = false) = JSONArray().apply {
    for (index in 0 until keys.length()) {
      val row = keys.getJSONObject(index)
      if (!includeLinked && row.getBoolean("linked")) continue
      val selector = row.getString("selector")
      val recipient = publicKey(row.getString("public_key"))
      val sender = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
      val context = context(owner, selector)
      val key = envelopeKey(sender.private, recipient, context)
      try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
          init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
          updateAAD(context)
        }
        put(JSONObject().put("selector", selector).put("public_key", encode(sender.public.encoded))
          .put("nonce", encode(cipher.iv)).put("ciphertext", encode(cipher.doFinal(umk))))
      } finally { key.fill(0) }
    }
  }

  fun decrypt(owner: String, code: String, capsule: JSONObject): ByteArray {
    val sender = publicKey(capsule.getString("public_key"))
    val scalar = BigInteger(1, digest("lurg-recovery:p256:v1:$code")).mod(order - BigInteger.ONE) + BigInteger.ONE
    val privateKey = KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(scalar, sender.params))
    val context = context(owner, selector(code))
    val key = envelopeKey(privateKey, sender, context)
    try {
      return Cipher.getInstance("AES/GCM/NoPadding").run {
        init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, decode(capsule.getString("nonce"))))
        updateAAD(context)
        doFinal(decode(capsule.getString("ciphertext"))).also { check(it.size == 32) }
      }
    } finally { key.fill(0) }
  }

  fun encode(value: ByteArray) = Base64.encodeToString(value, Base64.NO_WRAP)
  fun decode(value: String) = Base64.decode(value, Base64.NO_WRAP)
  private fun digest(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
  private fun hex(value: String) = digest(value).joinToString("") { "%02x".format(it) }
  private fun context(owner: String, selector: String) =
    "lurg-notes:v2:lurg-recovery:$owner:$selector".toByteArray(Charsets.UTF_8)
  private fun publicKey(encoded: String) =
    KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decode(encoded))) as ECPublicKey

  private fun envelopeKey(local: PrivateKey, peer: ECPublicKey, context: ByteArray): ByteArray {
    val secret = KeyAgreement.getInstance("ECDH").run {
      init(local); doPhase(peer, true); generateSecret()
    }
    try {
      val prk = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(ByteArray(32), "HmacSHA256")); doFinal(secret)
      }
      try {
        return Mac.getInstance("HmacSHA256").run {
          init(SecretKeySpec(prk, "HmacSHA256")); update(context); doFinal(byteArrayOf(1))
        }
      } finally { prk.fill(0) }
    } finally { secret.fill(0) }
  }
}
