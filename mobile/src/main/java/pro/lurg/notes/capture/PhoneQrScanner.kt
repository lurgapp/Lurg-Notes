package pro.lurg.notes.capture

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun PhoneQrScanner(
    close: () -> Unit,
    codeFrom: (Uri) -> String?,
    onCode: (String) -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    var allowed by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var error by remember { mutableStateOf<String?>(null) }
    val cameraAvailable = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    val parse by rememberUpdatedState(codeFrom)
    val result by rememberUpdatedState(onCode)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    BackHandler(onBack = close)
    LaunchedEffect(Unit) { if (!allowed && cameraAvailable) permission.launch(Manifest.permission.CAMERA) }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF0B0B0D)).systemBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.widthIn(max = 600.dp).fillMaxWidth()) {
            TextButton(onClick = close, modifier = Modifier.align(Alignment.CenterStart)) { Text("‹ Назад") }
        }
        Text("Сканировать QR-код", color = Color(0xFFF4F4F6), style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 20.dp))
        if (allowed && cameraAvailable && error == null) {
            val controller = remember(context) { LifecycleCameraController(context) }
            DisposableEffect(owner, controller) {
                val executor = Executors.newSingleThreadExecutor()
                val done = AtomicBoolean(false)
                val main = ContextCompat.getMainExecutor(context)
                val decoder = QRCodeReader()
                val hints = mapOf(DecodeHintType.TRY_HARDER to true)
                var lastFrame = 0L
                try {
                    controller.cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
                    controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
                    controller.setImageAnalysisBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    controller.setImageAnalysisAnalyzer(executor) { frame ->
                        try {
                            val now = SystemClock.elapsedRealtime()
                            if (done.get() || now - lastFrame < 120L) return@setImageAnalysisAnalyzer
                            lastFrame = now
                            val value = decoder.decode(BinaryBitmap(HybridBinarizer(frame.luminance())), hints).text
                            val code = parse(Uri.parse(value))
                            if (code != null && done.compareAndSet(false, true)) main.execute {
                                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                result(code)
                            }
                        } catch (_: ReaderException) {
                            // Keep scanning as the camera moves.
                        } finally {
                            decoder.reset()
                            frame.close()
                        }
                    }
                    controller.bindToLifecycle(owner)
                } catch (_: Exception) {
                    error = "Камера недоступна на этом устройстве."
                }
                onDispose {
                    done.set(true)
                    controller.clearImageAnalysisAnalyzer()
                    controller.unbind()
                    executor.shutdown()
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f).padding(top = 16.dp), contentAlignment = Alignment.Center) {
                AndroidView(factory = { PreviewView(it).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    this.controller = controller
                } }, modifier = Modifier.fillMaxSize())
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val dimension = minOf(maxWidth, maxHeight, 360.dp) * 0.72f
                    Box(Modifier.size(dimension).border(2.dp, Color(0xFFFACC15), RoundedCornerShape(24.dp)))
                }
            }
            Text("Наведите камеру на QR-код Lurg Notes на экране часов.",
                color = Color(0xFFB7B9C0), textAlign = TextAlign.Center, modifier = Modifier.padding(18.dp))
        } else {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(error ?: if (cameraAvailable) "Разрешите доступ к камере для сканирования." else "На устройстве нет камеры.",
                        color = Color(0xFFF4F4F6), textAlign = TextAlign.Center)
                    if (!allowed && cameraAvailable) {
                        Button(onClick = { permission.launch(Manifest.permission.CAMERA) }) { Text("Разрешить доступ") }
                        TextButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                        }) { Text("Настройки Android") }
                    }
                }
            }
        }
    }
}

private fun ImageProxy.luminance(): PlanarYUVLuminanceSource {
    val plane = planes[0]
    val input = plane.buffer.duplicate()
    val start = input.position()
    val luminance = ByteArray(width * height)
    for (row in 0 until height) {
        val offset = start + row * plane.rowStride
        if (plane.pixelStride == 1) {
            input.position(offset)
            input.get(luminance, row * width, width)
        } else for (column in 0 until width) {
            luminance[row * width + column] = input.get(offset + column * plane.pixelStride)
        }
    }
    return PlanarYUVLuminanceSource(luminance, width, height, 0, 0, width, height, false)
}
