package pro.lurg.notes.watch

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme
import kotlinx.coroutines.launch
import pro.lurg.notes.shared.NotesRepository
import pro.lurg.notes.update.NativeUpdateActivity

internal val watchGold = Color(0xFFFFD60A)
internal val watchInk = Color(0xFFF5F5F7)
internal val watchMuted = Color(0xFFBCBAC8)
internal val watchSurface = Color(0xFF1C1C25)
internal val watchBlack = Color(0xFF08090D)

class MainActivity : ComponentActivity() {
    private val repository by lazy { NotesRepository.get(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val updater = (application as NotesWatchApplication).nativeApkUpdater
        NativeUpdateActivity(this, updater)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) { repository.observeLurgChanges() }
        }
        setContent {
            MaterialTheme(colors = Colors(
                primary = watchGold, primaryVariant = Color(0xFFE4BC03),
                secondary = Color(0xFFA4CDFF), secondaryVariant = Color(0xFF78A7DE),
                background = watchBlack, surface = watchSurface,
                onPrimary = Color(0xFF251C00), onSecondary = Color(0xFF112641),
                onBackground = watchInk, onSurface = watchInk, onSurfaceVariant = watchMuted,
            )) { WatchApp(repository, updater) }
        }
    }

    override fun onResume() {
        super.onResume()
        repository.requestSync()
    }
}
