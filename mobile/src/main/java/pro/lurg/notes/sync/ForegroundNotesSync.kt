package pro.lurg.notes.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Foreground entry and a newly validated network trigger one catch-up pull. */
class ForegroundNotesSync(
  private val scope: CoroutineScope,
  private val hasSession: () -> Boolean,
  private val isOnline: () -> Boolean,
  private val requestSync: () -> Unit,
) {
  @Volatile private var foreground = false
  private var network: Any? = null

  @Synchronized fun setForeground(active: Boolean) {
    if (foreground == active) return
    foreground = active
    if (active) schedulePull()
  }

  @Synchronized fun networkAvailable(identity: Any) {
    if (network == identity) return
    network = identity
    schedulePull()
  }

  @Synchronized fun networkLost(identity: Any) {
    if (network == identity) network = null
  }

  private fun schedulePull() {
    if (!foreground) return
    scope.launch {
      if (foreground && hasSession() && isOnline()) requestSync()
    }
  }
}
