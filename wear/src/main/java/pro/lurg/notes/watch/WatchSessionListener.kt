package pro.lurg.notes.watch

import android.content.Context
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import pro.lurg.notes.shared.NotesRepository
import pro.lurg.notes.shared.Session
import pro.lurg.notes.shared.SessionWire
import java.util.UUID

private data class Handoff(val source: String, val timestamp: Long, val id: String, val session: Session?)

private fun String?.uuid() = this?.takeIf { value ->
    runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)
}

private fun DataItem.sessionPacket(): Handoff? {
    if (uri.path != SessionWire.PATH) return null
    val source = uri.host ?: return null
    val data = DataMapItem.fromDataItem(this).dataMap
    val timestamp = data.getLong(SessionWire.TIME)
    if (timestamp <= 0) return null
    val id = data.getString(SessionWire.SESSION).uuid() ?: return null
    if (data.getBoolean(SessionWire.SIGNED_OUT)) return Handoff(source, timestamp, id, null)
    val owner = data.getString(SessionWire.USER).uuid() ?: return null
    val email = data.getString(SessionWire.EMAIL)?.takeIf { it.length in 3..254 && '@' in it } ?: return null
    val access = data.getString(SessionWire.ACCESS)?.takeIf { it.length in 20..2048 } ?: return null
    val refresh = data.getString(SessionWire.REFRESH)?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{43}")) } ?: return null
    return Handoff(source, timestamp, id, Session(access, refresh, email, owner, id, sharedWithPhone = true))
}

private fun NotesRepository.accept(packets: List<Handoff>): Boolean {
    var applied = false
    for (packet in packets.sortedWith(compareBy(Handoff::timestamp, Handoff::source))) {
        if (sessions.acceptHandoff(packet.timestamp, packet.source, packet.id, packet.session)) applied = true
    }
    if (applied) requestSync()
    return applied
}

class WatchSessionListener : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val packets = events.mapNotNull { event ->
            if (event.type != DataEvent.TYPE_CHANGED) null
            else runCatching { event.dataItem.sessionPacket() }.getOrNull()
        }
        if (packets.isNotEmpty()) NotesRepository.get(applicationContext).accept(packets)
    }
}

internal suspend fun checkConnection(context: Context, repository: NotesRepository): String {
    val buffer = Wearable.getDataClient(context).dataItems.await()
    val packets = try {
        buffer.mapNotNull { runCatching { it.sessionPacket() }.getOrNull() }
    } finally {
        buffer.release()
    }
    val applied = withContext(Dispatchers.IO) { repository.accept(packets) }
    if (applied && repository.sessions.session.value != null) return "Вход получен с телефона."
    val connected = Wearable.getNodeClient(context).connectedNodes.await().isNotEmpty()
    return when {
        connected && repository.sessions.session.value != null -> "Телефон подключён."
        connected -> "На телефоне откройте настройки Lurg Notes и отправьте вход."
        repository.sessions.session.value != null -> "Телефон вне связи. Заметки доступны на часах."
        else -> "Подключите часы к телефону и отправьте вход из Lurg Notes."
    }
}
