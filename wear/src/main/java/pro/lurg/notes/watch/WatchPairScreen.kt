package pro.lurg.notes.watch

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import pro.lurg.notes.shared.NotesRepository
import pro.lurg.notes.shared.LurgWatchChallenge
import pro.lurg.notes.shared.wearPairError
import java.io.IOException

@Composable
internal fun WatchPairScreen(repository: NotesRepository, expectedId: String? = null, back: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var challenge by remember(attempt) { mutableStateOf<LurgWatchChallenge?>(null) }
    var deadline by remember(attempt) { mutableLongStateOf(0L) }
    var failure by remember(attempt) { mutableStateOf<String?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current

    LaunchedEffect(attempt, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (failure != null) return@repeatOnLifecycle
            try {
                val pair = challenge ?: repository.createLurgWearPair(Build.MODEL).also {
                    deadline = SystemClock.elapsedRealtime() + it.expiresIn * 1_000L
                    challenge = it
                }
                while (SystemClock.elapsedRealtime() < deadline) {
                    delay(2_500)
                    val completed = try { repository.receiveLurgWearPair(pair, expectedId) } catch (_: IOException) { false }
                    if (completed) {
                        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                        return@repeatOnLifecycle
                    }
                }
                failure = "QR-код истёк."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = wearPairError(error)
            }
        }
    }

    val ready = challenge
    val keepAwake = ready != null && failure == null
    DisposableEffect(keepAwake, view) {
        val previous = view.keepScreenOn
        if (keepAwake) view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }

    if (keepAwake && ready != null) {
        val qr by produceState<Bitmap?>(null, ready.link) {
            value = withContext(Dispatchers.Default) { qrBitmap(ready.link) }
        }
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val qrSize = minOf(maxWidth, maxHeight) * 0.63f
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Сканируйте телефоном", style = MaterialTheme.typography.caption2, textAlign = TextAlign.Center)
                Box(Modifier.size(qrSize)) {
                    qr?.let {
                        Image(
                            painter = BitmapPainter(it.asImageBitmap(), filterQuality = FilterQuality.None),
                            contentDescription = "QR-код для входа на часах",
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Text(
                    ready.displayCode.chunked(3).joinToString(" "),
                    fontWeight = FontWeight.Bold, color = watchGold,
                    style = MaterialTheme.typography.title3,
                )
            }
        }
    } else WatchList {
        item { WatchHeading("Вход по QR") }
        item { WatchCaption(failure ?: "Получаем QR-код…") }
        if (failure != null) item { WatchAction("Обновить QR", primary = true) { attempt++ } }
        item { WatchAction("Назад", onClick = back) }
    }
}

private fun qrBitmap(link: String): Bitmap {
    val matrix = QRCodeWriter().encode(link, BarcodeFormat.QR_CODE, 0, 0,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
    val pixels = IntArray(matrix.width * matrix.height) { index ->
        if (matrix[index % matrix.width, index / matrix.width]) android.graphics.Color.BLACK
        else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
}
