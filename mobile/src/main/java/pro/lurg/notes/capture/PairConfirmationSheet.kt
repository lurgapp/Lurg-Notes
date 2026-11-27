package pro.lurg.notes.capture

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val sheetBackground = Color(0xFF1B1B21)
private val sheetInk = Color(0xFFF4F4F6)
private val sheetMuted = Color(0xFFB9BAC3)
private val sheetAccent = Color(0xFFFACC15)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairConfirmationSheet(
    device: String?,
    code: String?,
    account: String?,
    error: String?,
    busy: Boolean,
    confirm: (() -> Unit)?,
    close: () -> Unit,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val view = LocalView.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LaunchedEffect(Unit) { view.notesHaptic() }
    ModalBottomSheet(
        onDismissRequest = { if (!busy) close() },
        sheetState = sheet,
        containerColor = sheetBackground,
        contentColor = sheetInk,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = 520.dp).fillMaxWidth()
                .imePadding().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Подтвердить вход на часах", style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold)
            if (device != null && code != null) {
                Text(device, style = MaterialTheme.typography.titleMedium)
                Text("Сверьте код с экраном часов.", color = sheetMuted)
                Text(code.chunked(3).joinToString(" "), style = MaterialTheme.typography.headlineMedium,
                    color = sheetAccent, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(Color(0xFF2A2830), RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 9.dp))
                if (!account.isNullOrBlank()) Text(account, color = sheetMuted, style = MaterialTheme.typography.bodySmall)
            } else if (error == null && extra == null) Text("Проверяем запрос…", color = sheetMuted)
            extra?.invoke(this)
            if (error != null) Text(error, color = Color(0xFFFCA5A5))
            if (confirm != null) Button(
                onClick = { view.notesHaptic(confirm = true); confirm() },
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = sheetAccent, contentColor = sheetBackground),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(if (busy) "Подтверждаем…" else "Подтвердить вход") }
            TextButton(
                onClick = { view.notesHaptic(); close() }, enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Отмена", color = sheetMuted) }
        }
    }
}

fun View.notesHaptic(confirm: Boolean = false) {
    val feedback = if (confirm && Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.VIRTUAL_KEY
    performHapticFeedback(feedback)
}
