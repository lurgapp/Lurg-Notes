package pro.lurg.notes.shared

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object SessionWire {
    const val PATH = "/auth/session"
    const val ACCESS = "access_token"
    const val REFRESH = "refresh_token"
    const val EMAIL = "user_email"
    const val USER = "user_id"
    const val SESSION = "session_id"
    const val TIME = "timestamp"
    const val SIGNED_OUT = "signed_out"
}

@Suppress("DEPRECATION")
class SessionStore internal constructor(context: Context) {
    private val prefs = EncryptedSharedPreferences.create(
        context, "self_hosted_notes_session",
        MasterKey.Builder(context, "self_hosted_notes_master").setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )
    private val gson = Gson()
    private val current = MutableStateFlow(prefs.getString("session", null)?.let { gson.fromJson(it, Session::class.java) })
    val session = current.asStateFlow()

    @Synchronized
    internal fun save(session: Session) {
        check(prefs.edit().putString("session", gson.toJson(session)).commit())
        current.value = session
    }

    @Synchronized
    internal fun saveIfEmpty(session: Session) {
        if (current.value == null) save(session)
    }

    @Synchronized
    internal fun saveIfCurrent(expectedId: String?, updated: Session): Boolean {
        if (current.value?.id != expectedId) return false
        save(updated)
        return true
    }

    @Synchronized
    internal fun replace(expected: Session, updated: Session): Boolean {
        if (current.value != expected || updated.id != expected.id || updated.owner != expected.owner) return false
        save(updated)
        return true
    }

    @Synchronized
    internal fun clear(expectedId: String, revoke: Boolean): Boolean {
        val old = current.value ?: return false
        if (old.id != expectedId) return false
        val edit = prefs.edit().remove("session")
        if (revoke && old.lurgKey == null) edit.putStringSet("revoke", pendingRevocations() + old.refresh)
        if (revoke && old.lurgKey != null) edit.putStringSet("lurg_revoke", pendingLurgRevocations() + "${old.id}:${old.access}")
        check(edit.commit())
        current.value = null
        return true
    }

    @Synchronized
    internal fun pendingRevocations(): Set<String> = prefs.getStringSet("revoke", emptySet()).orEmpty().toSet()

    @Synchronized
    internal fun acknowledgeRevocation(token: String) {
        check(prefs.edit().putStringSet("revoke", pendingRevocations() - token).commit())
    }

    @Synchronized
    internal fun pendingLurgRevocations(): Set<String> = prefs.getStringSet("lurg_revoke", emptySet()).orEmpty().toSet()

    @Synchronized
    internal fun acknowledgeLurgRevocation(token: String) {
        check(prefs.edit().putStringSet("lurg_revoke", pendingLurgRevocations() - token).commit())
    }

    @Synchronized
    fun outgoingTimestamp(): Long {
        val next = maxOf(System.currentTimeMillis(), prefs.getLong("sent_at", 0L) + 1L)
        check(prefs.edit().putLong("sent_at", next).commit())
        return next
    }

    @Synchronized
    fun acceptHandoff(timestamp: Long, source: String, sessionId: String, incoming: Session?): Boolean {
        if (current.value?.lurgKey != null) return false
        val lastTime = prefs.getLong("received_at", 0L)
        val lastSource = prefs.getString("received_source", "").orEmpty()
        if (timestamp < lastTime || (timestamp == lastTime && source <= lastSource)) return false
        if (incoming == null && current.value?.id != sessionId) {
            // A logout from a different phone must not displace the active login.
            if (current.value != null) return false
        }
        val edit = prefs.edit().putLong("received_at", timestamp).putString("received_source", source)
        if (incoming == null) edit.remove("session") else edit.putString("session", gson.toJson(incoming))
        check(edit.commit())
        current.value = incoming
        return true
    }
}
