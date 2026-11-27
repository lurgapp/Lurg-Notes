package pro.lurg.notes.shared

import android.content.Context
import android.os.SystemClock
import androidx.room.Room
import androidx.room.withTransaction
import java.time.Instant
import java.time.format.DateTimeFormatterBuilder
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.HttpException

enum class SyncState { IDLE, SYNCING, READY, RETRY, ERROR }

private val instantMillis = DateTimeFormatterBuilder().appendInstant(3).toFormatter()
private fun timestamp() = instantMillis.format(Instant.now())
private fun freshId() = UUID.randomUUID().toString()
private fun clean(value: String, max: Int): String {
    val text = value.replace("\u0000", "")
    if (text.length <= max) return text
    return text.take(if (Character.isHighSurrogate(text[max - 1])) max - 1 else max)
}

class NotesRepository private constructor(private val context: Context) {
    private val db = Room.databaseBuilder(context, NotesDatabase::class.java, "self-hosted-notes.db")
        .addMigrations(notesMigration).build()
    private val dao = db.notes()
    private val api = notesApi()
    private val lurg = LurgWatchApi()
    private val syncMutex = Mutex()
    private val refreshMutex = Mutex()
    val sessions = SessionStore(context)
    private val status = MutableStateFlow(SyncState.IDLE)
    val syncState = status.asStateFlow()

    fun notes(owner: String) = dao.observe(owner)
    fun summaries(owner: String) = dao.summaries(owner)
    fun note(owner: String, id: String) = dao.observeNote(owner, id)

    suspend fun signIn(email: String, password: String, register: Boolean): Session {
        val credentials = Credentials(email.trim(), password)
        val session = if (register) api.register(credentials) else api.login(credentials)
        withContext(Dispatchers.IO) { sessions.save(session) }
        requestSync()
        return session
    }

    suspend fun createWearPair(device: String): WearChallenge = api.makeWearPair(WearDevice(device.take(80)))

    suspend fun inspectWearPair(session: Session, approval: String): WearPairInfo =
        authenticated(session) { api.inspectWearPair(it, WearApproval(approval)) }

    suspend fun approveWearPair(session: Session, approval: String) =
        authenticated(session) { api.approveWearPair(it, WearApproval(approval)) }

    suspend fun receiveWearPair(poll: String): Boolean {
        val result = api.exchangeWearPair(WearPoll(poll))
        if (result.status == "waiting") return false
        check(result.status == "approved")
        val session = requireNotNull(result.session)
        withContext(Dispatchers.IO) { sessions.saveIfEmpty(session) }
        requestSync()
        return true
    }

    suspend fun createLurgWearPair(name: String): LurgWatchChallenge = lurg.start(name)

    suspend fun receiveLurgWearPair(challenge: LurgWatchChallenge, expectedId: String?): Boolean {
        val session = lurg.exchange(challenge) ?: return false
        return withContext(Dispatchers.IO + NonCancellable) {
            val saved = sessions.saveIfCurrent(expectedId, session)
            if (saved) {
                requestSync()
                lurg.forgetPair(challenge.device)
            }
            saved
        }
    }

    private suspend fun <T> authenticated(session: Session, call: suspend (String) -> T): T {
        val active = currentSession(session.id)
        try {
            return call(active.bearer)
        } catch (error: HttpException) {
            if (error.code() != 401) throw error
        }
        val renewed = refreshMutex.withLock {
            val current = currentSession(session.id)
            if (current.access != active.access) return@withLock current
            val updated = api.refresh(Refresh(current.refresh)).copy(sharedWithPhone = current.sharedWithPhone)
            if (!withContext(Dispatchers.IO) { sessions.replace(current, updated) }) throw SessionChanged()
            updated
        }
        currentSession(renewed.id)
        return call(renewed.bearer)
    }

    private fun currentSession(id: String): Session = sessions.session.value?.takeIf { it.id == id }
        ?: throw SessionChanged()

    suspend fun signOut(expectedId: String, revoke: Boolean): Boolean = withContext(Dispatchers.IO) {
        val cleared = sessions.clear(expectedId, revoke)
        if (cleared) {
            NotesWork.stopPeriodic(context)
            if (revoke) NotesWork.revoke(context)
        }
        cleared
    }

    fun requestSync() {
        if (sessions.session.value != null) NotesWork.activate(context)
        else NotesWork.stopPeriodic(context)
        if (sessions.pendingRevocations().isNotEmpty() || sessions.pendingLurgRevocations().isNotEmpty()) NotesWork.revoke(context)
    }

    suspend fun create(session: Session, title: String = "", markdown: String = ""): String? {
        if (sessions.session.value?.id != session.id) return null
        val id = freshId()
        val note = NoteEntity(
            session.owner, id, clean(title, MAX_TITLE), clean(markdown, MAX_MARKDOWN),
            false, timestamp(), null, 0, id, freshId(),
        )
        dao.put(note)
        NotesWork.edited(context, lurg = session.lurgKey != null)
        return id
    }

    suspend fun edit(session: Session, id: String, title: String? = null, markdown: String? = null) {
        update(session, id) { old ->
            old.copy(title = title?.let { clean(it, MAX_TITLE) } ?: old.title,
                markdown = markdown?.let { clean(it, MAX_MARKDOWN) } ?: old.markdown)
        }
    }

    suspend fun pin(session: Session, id: String) {
        update(session, id) { it.copy(pinned = !it.pinned) }
    }

    suspend fun delete(session: Session, id: String) {
        update(session, id) { it.copy(deletedAt = timestamp()) }
    }

    suspend fun toggle(session: Session, id: String, source: String, task: MarkdownTask): Boolean =
        update(session, id) { note ->
            if (note.markdown != source) return@update note
            val markdown = toggleTask(source, task)
            if (markdown == source) return@update note
            val document = if (session.lurgKey != null) {
                toggleLurgDocument(note, task, markdown) ?: return@update note
            } else null
            note.copy(markdown = markdown, lurgDocument = document)
        }

    private suspend fun update(session: Session, id: String, change: (NoteEntity) -> NoteEntity): Boolean {
        val changed = db.withTransaction {
            if (sessions.session.value?.id != session.id) return@withTransaction false
            val old = dao.note(session.owner, id) ?: return@withTransaction false
            if (old.deletedAt != null) return@withTransaction false
            val edited = change(old)
            if (edited == old) return@withTransaction false
            val newer = maxOf(Instant.now(), Instant.parse(old.updatedAt).plusMillis(1))
            dao.put(edited.copy(updatedAt = instantMillis.format(newer), pending = freshId()))
            true
        }
        if (changed) NotesWork.edited(context, lurg = session.lurgKey != null)
        return changed
    }

    internal suspend fun revokePending() {
        for (entry in sessions.pendingLurgRevocations()) {
            try { lurg.logout(entry.substringBefore(':'), entry.substringAfter(':')) }
            catch (error: HttpException) { if (error.code() != 401) throw error }
            withContext(Dispatchers.IO) { sessions.acknowledgeLurgRevocation(entry) }
        }
        for (token in sessions.pendingRevocations()) {
            api.logout(Refresh(token))
            withContext(Dispatchers.IO) { sessions.acknowledgeRevocation(token) }
        }
    }

    internal suspend fun synchronize(): Boolean = syncMutex.withLock {
        val session = sessions.session.value ?: return@withLock true
        try {
            if (session.lurgKey != null) return@withLock synchronizeLurg(session)
            for (batch in 0 until 12) {
                val pending = dao.pending(session.owner)
                if (pending.isEmpty()) break
                status.value = SyncState.SYNCING
                val snapshots = pending.associateBy { it.id }
                val written = authenticated(session) { api.push(it, pending.map(NoteEntity::toChange)) }.notes
                check(written.map { it.id }.toSet() == snapshots.keys && written.size == pending.size)
                db.withTransaction {
                    if (sessions.session.value?.id != session.id) throw SessionChanged()
                    for (change in written) {
                        val sent = snapshots.getValue(change.id)
                        val local = dao.note(session.owner, change.id)
                        if (local?.pending == sent.pending) dao.put(change.toEntity(session.owner))
                        else if (local?.pending != null) dao.put(local.copy(version = change.version, mutation = change.mutation))
                    }
                }
            }
            var cursor = dao.cursor(session.owner)
            repeat(16) {
                val page = authenticated(session) { api.pull(it, cursor, 20) }
                check(!page.hasMore || page.next != cursor)
                db.withTransaction {
                    if (sessions.session.value?.id != session.id) throw SessionChanged()
                    for (change in page.notes) {
                        val local = dao.note(session.owner, change.id)
                        if (local?.pending == null) dao.put(change.toEntity(session.owner))
                    }
                    dao.put(Cursor(session.owner, page.next))
                }
                cursor = page.next
                if (!page.hasMore) {
                    val complete = dao.pending(session.owner).isEmpty()
                    status.value = if (complete) SyncState.READY else SyncState.RETRY
                    return@withLock complete
                }
            }
            status.value = SyncState.RETRY
            false
        } catch (_: SessionChanged) {
            status.value = SyncState.IDLE
            true
        } catch (error: HttpException) {
            when (error.code()) {
                401 -> {
                    signOut(session.id, revoke = false)
                    status.value = SyncState.IDLE
                    true
                }
                408, 425, 429, in 500..599 -> {
                    status.value = SyncState.RETRY
                    false
                }
                else -> {
                    status.value = SyncState.ERROR
                    true
                }
            }
        } catch (error: CancellationException) {
            status.value = SyncState.IDLE
            throw error
        } catch (_: java.io.IOException) {
            status.value = SyncState.RETRY
            false
        } catch (_: IllegalStateException) {
            status.value = SyncState.ERROR
            true
        } catch (_: java.security.GeneralSecurityException) {
            status.value = SyncState.ERROR
            true
        }
    }

    private suspend fun synchronizeLurg(session: Session): Boolean {
        status.value = SyncState.SYNCING
        for (batch in 0 until 3) {
            val pending = dao.pending(session.owner)
            if (pending.isEmpty()) break
            for (sent in pending) {
                currentSession(session.id)
                try {
                    lurg.put(session, sent)
                    db.withTransaction {
                        currentSession(session.id)
                        val local = dao.note(session.owner, sent.id) ?: return@withTransaction
                        dao.put(local.copy(version = sent.version + 1,
                            pending = local.pending.takeUnless { it == sent.pending }))
                    }
                } catch (error: HttpException) {
                    if (error.code() !in setOf(409, 410)) throw error
                    db.withTransaction {
                        currentSession(session.id)
                        val local = dao.note(session.owner, sent.id) ?: return@withTransaction
                        // Preserve the watch edit and download the server's version of the original.
                        val newId = freshId()
                        dao.put(local.copy(id = newId, version = 0, mutation = newId))
                        dao.put(local.copy(pending = null))
                        dao.put(Cursor(session.owner, "0"))
                    }
                }
            }
        }
        var cursor = dao.cursor(session.owner)?.toLongOrNull() ?: 0
        repeat(16) {
            currentSession(session.id)
            val page = lurg.pull(session, cursor)
            applyLurgPage(session, cursor, page)
            cursor = page.next
            if (!page.more) {
                val complete = dao.pending(session.owner).isEmpty()
                status.value = if (complete) SyncState.READY else SyncState.RETRY
                return complete
            }
        }
        status.value = SyncState.RETRY
        return false
    }

    /** The caller cancels this collector when the watch is no longer visible. */
    suspend fun observeLurgChanges() = sessions.session.collectLatest { session ->
        if (session?.lurgKey == null) return@collectLatest
        var retry = 500L
        while (currentCoroutineContext().isActive) {
            try {
                val cursor = dao.cursor(session.owner)?.toLongOrNull() ?: 0
                val started = SystemClock.elapsedRealtime()
                // Leave the mutex free while waiting, so a local edit can upload immediately.
                val page = lurg.pull(session, cursor, wait = 20)
                if (page.next != cursor || page.more) {
                    syncMutex.withLock {
                        currentSession(session.id)
                        if ((dao.cursor(session.owner)?.toLongOrNull() ?: 0) == cursor) {
                            applyLurgPage(session, cursor, page)
                        }
                    }
                } else {
                    // Older servers may return immediately without honoring wait.
                    delay((2_000 - (SystemClock.elapsedRealtime() - started)).coerceAtLeast(0))
                }
                retry = 500L
            } catch (_: SessionChanged) {
                return@collectLatest
            } catch (error: HttpException) {
                when (error.code()) {
                    401 -> {
                        signOut(session.id, revoke = false)
                        return@collectLatest
                    }
                    408, 425, 429, in 500..599 -> Unit
                    else -> return@collectLatest
                }
                delay(retry)
                retry = (retry * 2).coerceAtMost(8_000L)
            } catch (_: java.io.IOException) {
                delay(retry)
                retry = (retry * 2).coerceAtMost(8_000L)
            } catch (_: IllegalStateException) {
                status.value = SyncState.ERROR
                return@collectLatest
            } catch (_: java.security.GeneralSecurityException) {
                status.value = SyncState.ERROR
                return@collectLatest
            }
        }
    }

    private suspend fun applyLurgPage(session: Session, cursor: Long, page: LurgNotePage) {
        check(page.next >= cursor && (!page.more || page.next > cursor))
        val decoded = withContext(Dispatchers.Default) { page.documents.map { decodeLurgDocument(session, it) } }
        db.withTransaction {
            currentSession(session.id)
            for (remote in decoded) {
                val local = dao.note(session.owner, remote.id)
                if (local?.pending == null) dao.put(remote.copy(pinned = local?.pinned ?: false))
            }
            for (tombstone in page.tombstones) {
                val local = dao.note(session.owner, tombstone.id) ?: continue
                if (local.pending == null) dao.put(local.copy(deletedAt = tombstone.at))
            }
            dao.put(Cursor(session.owner, page.next.toString()))
        }
    }

    private class SessionChanged : Exception()

    companion object {
        @Volatile private var instance: NotesRepository? = null

        fun get(context: Context): NotesRepository = instance ?: synchronized(this) {
            instance ?: NotesRepository(context.applicationContext).also { instance = it }
        }
    }
}
