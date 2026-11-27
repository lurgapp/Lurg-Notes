package pro.lurg.notes.watch

import android.app.Activity
import android.app.RemoteInput
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListAnchorType
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.material.*
import androidx.wear.input.RemoteInputIntentHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pro.lurg.notes.shared.*
import pro.lurg.notes.update.NativeApkUpdater

private const val LIST = "list"
private const val SETTINGS = "settings"
private const val CAPTURE = "capture"
private const val NOTE = "note/"
private const val INPUT_KEY = "note_text"

@Composable
internal fun WatchApp(repository: NotesRepository, updater: NativeApkUpdater) {
    val session by repository.sessions.session.collectAsStateWithLifecycle()
    var linkFrom by rememberSaveable { mutableStateOf<String?>(null) }
    var updates by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(watchBlack)) {
        val active = session
        if (updates) WatchUpdates(updater) { updates = false }
        else if (active == null) WatchSignIn(repository) { updates = true }
        else if (linkFrom == active.id) {
            BackHandler { linkFrom = null }
            WatchPairScreen(repository, active.id) { linkFrom = null }
        } else key(active.owner) {
            WatchWorkspace(repository, active, connectLurgId = { linkFrom = active.id }, openUpdates = { updates = true })
        }
        TimeText(modifier = Modifier.align(Alignment.TopCenter))
    }
}

@Composable
private fun WatchUpdates(updater: NativeApkUpdater, back: () -> Unit) {
    val state by updater.state.collectAsStateWithLifecycle()
    BackHandler(onBack = back)
    LaunchedEffect(updater) { updater.checkForUpdate() }
    WatchList {
        item { WatchHeading("Обновления") }
        item { WatchCaption("Lurg Notes ${BuildConfig.VERSION_NAME}") }
        item {
            val status = if (state.downloading && state.progress in 1..99) "${state.status} ${state.progress}%" else state.status
            WatchCaption(state.error ?: status)
        }
        if (state.release != null && !state.downloading && (!state.installing || state.pendingConfirmation)) {
            item {
                WatchAction(
                    when {
                        state.pendingConfirmation -> "Открыть установщик"
                        state.waitingPermission -> "Разрешить установку"
                        state.readyFile != null -> "Установить"
                        else -> "Скачать и установить"
                    },
                    primary = true,
                    enabled = !state.checking && !state.installRequested,
                    onClick = updater::approve,
                )
            }
        }
        if (!state.downloading && !state.installing) {
            item { WatchAction("Проверить обновления", enabled = !state.checking) { updater.checkForUpdate() } }
        }
        item { WatchAction("Назад", onClick = back) }
    }
}

@Composable
private fun WatchSignIn(repository: NotesRepository, openUpdates: () -> Unit) {
    var direct by rememberSaveable { mutableStateOf(false) }
    var qr by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val view = LocalView.current
    BackHandler(direct || qr) { direct = false; qr = false; message = "" }
    if (qr) {
        WatchPairScreen(repository) { qr = false }
        return
    }

    key(direct) {
        WatchList {
            item { WatchHeading(if (direct) "Вход Self-Hosted" else "Lurg Notes") }
            if (direct) {
                item { WatchField(email, { email = it.take(254) }, "Почта", KeyboardType.Email) }
                item { WatchField(password, { password = it.take(128) }, "Пароль", KeyboardType.Password) }
                item {
                    WatchAction(if (working) "Входим…" else "Войти", primary = true,
                        enabled = !working && '@' in email && password.isNotEmpty()) {
                        scope.launch {
                            working = true
                            message = ""
                            try {
                                repository.signIn(email, password, register = false)
                                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                message = authError(error)
                            } finally {
                                working = false
                            }
                        }
                    }
                }
                item { WatchAction("Назад") { direct = false; message = "" } }
            } else {
                item { WatchCaption("Отсканируйте QR телефоном, чтобы открыть заметки своего Lurg ID.") }
                item { WatchAction("Вход по QR", primary = true) { qr = true; message = "" } }
                item {
                    WatchAction(if (working) "Проверяем…" else "Проверить связь", enabled = !working) {
                        scope.launch {
                            working = true
                            message = connectionMessage(context, repository)
                            working = false
                        }
                    }
                }
                item { WatchAction("Вход Self-Hosted") { direct = true; message = "" } }
                item { WatchAction("Обновления", onClick = openUpdates) }
            }
            if (message.isNotEmpty()) item { WatchCaption(message) }
        }
    }
}

@Composable
private fun WatchWorkspace(repository: NotesRepository, session: Session, connectLurgId: () -> Unit, openUpdates: () -> Unit) {
    var route by rememberSaveable { mutableStateOf(LIST) }
    var draft by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val view = LocalView.current

    fun open(next: String) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        message = ""
        route = next
    }

    fun record(text: String) {
        if (text.isBlank()) return
        draft = text.take(MAX_MARKDOWN)
        open(CAPTURE)
    }

    val keyboard = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.let(RemoteInput::getResultsFromIntent)?.getCharSequence(INPUT_KEY)?.toString()?.let(::record)
        }
    }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(::record)
        }
    }

    BackHandler(route != LIST) { open(LIST) }
    AnimatedContent(
        targetState = route,
        transitionSpec = {
            val direction = if (targetState == LIST) -1 else 1
            (fadeIn(tween(165)) + slideInHorizontally(tween(215)) { direction * it / 8 })
                .togetherWith(fadeOut(tween(115)) + slideOutHorizontally(tween(175)) { -direction * it / 10 })
        },
        label = "Переключение экранов",
    ) { screen ->
        when {
            screen == LIST -> WatchNotes(
                repository, session,
                open = { open(NOTE + it) },
                type = {
                    draft = ""
                    val input = RemoteInput.Builder(INPUT_KEY).setLabel("Текст заметки").setAllowFreeFormInput(true).build()
                    val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
                    RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(input))
                    RemoteInputIntentHelper.putTitleExtra(intent, "Новая заметка")
                    RemoteInputIntentHelper.putConfirmLabelExtra(intent, "Готово")
                    try { keyboard.launch(intent) } catch (_: ActivityNotFoundException) { open(CAPTURE) }
                },
                speak = {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Продиктуйте заметку")
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    }
                    try { voice.launch(intent) } catch (_: ActivityNotFoundException) {
                        draft = ""
                        open(CAPTURE)
                        message = "Диктовка недоступна. Введите текст."
                    }
                },
                settings = { open(SETTINGS) },
            )
            screen == CAPTURE -> WatchList {
                item { WatchHeading("Новая заметка") }
                item { WatchField(draft, { draft = it.take(MAX_MARKDOWN) }, "Текст заметки", KeyboardType.Text, multiline = true) }
                if (message.isNotEmpty()) item { WatchCaption(message) }
                item {
                    WatchAction("Сохранить", primary = true, enabled = draft.isNotBlank() && !busy) {
                        scope.launch {
                            busy = true
                            try {
                                val text = draft.trim()
                                val title = text.lineSequence().firstOrNull()?.take(44).orEmpty()
                                val id = repository.create(session, title, text)
                                if (id != null) {
                                    draft = ""
                                    message = ""
                                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                    route = NOTE + id
                                }
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
                item { WatchAction("К заметкам") { open(LIST) } }
            }
            screen == SETTINGS -> {
                val sync by repository.syncState.collectAsStateWithLifecycle()
                WatchList {
                    item { WatchHeading("Настройки") }
                    item { WatchCaption(session.email) }
                    if (!session.owner.startsWith("lurg:")) {
                        item { WatchAction("Подключить Lurg ID", onClick = connectLurgId) }
                    }
                    item { WatchCaption(when (sync) {
                        SyncState.IDLE -> "Заметки на устройстве"
                        SyncState.SYNCING -> "Синхронизация…"
                        SyncState.READY -> "Синхронизировано"
                        SyncState.RETRY -> "Синхронизация повторится"
                        SyncState.ERROR -> "Ошибка синхронизации"
                    }) }
                    item { WatchAction("Синхронизировать") { repository.requestSync() } }
                    item { WatchAction("Обновления", onClick = openUpdates) }
                    item {
                        WatchAction("Проверить связь", enabled = !busy) {
                            scope.launch {
                                busy = true
                                message = connectionMessage(context, repository)
                                busy = false
                            }
                        }
                    }
                    if (message.isNotEmpty()) item { WatchCaption(message) }
                    item {
                        WatchAction("Выйти на часах") { scope.launch { repository.signOut(session.id, revoke = !session.sharedWithPhone) } }
                    }
                    item { WatchAction("К заметкам") { open(LIST) } }
                }
            }
            else -> WatchViewer(repository, session, screen.removePrefix(NOTE)) { open(LIST) }
        }
    }
}

@Composable
private fun WatchNotes(
    repository: NotesRepository,
    session: Session,
    open: (String) -> Unit,
    type: () -> Unit,
    speak: () -> Unit,
    settings: () -> Unit,
) {
    val flow = remember(session.owner) { repository.summaries(session.owner) }
    val notes by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    WatchList {
        item { WatchHeading("Заметки") }
        item { WatchAction("Диктовать", primary = true, onClick = speak) }
        item { WatchAction("Ввести текст", onClick = type) }
        if (notes.isEmpty()) item { WatchCaption("Здесь будут ваши заметки") }
        items(notes, key = { it.id }) { note ->
            val title = note.title.ifBlank { "Без названия" }
            Card(onClick = { open(note.id) }, modifier = Modifier.fillMaxWidth()) {
                if (note.pinned) Text("Закреплено", color = watchGold, style = MaterialTheme.typography.caption3)
                Text(title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val preview = note.preview.lineSequence().firstOrNull { it.isNotBlank() }
                if (!preview.isNullOrBlank() && preview != title) {
                    Text(preview, color = watchMuted, style = MaterialTheme.typography.caption2,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        item { WatchAction("Настройки", onClick = settings) }
    }
}

@Composable
private fun WatchViewer(repository: NotesRepository, session: Session, id: String, close: () -> Unit) {
    val flow = remember(session.owner, id) { repository.note(session.owner, id) }
    val note by flow.collectAsStateWithLifecycle(initialValue = null)
    val current = note
    val source = current?.markdown.orEmpty()
    val rows by produceState(emptyList(), source) {
        value = withContext(Dispatchers.Default) { parseMarkdown(source).flatMap(::readableRows) }
    }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    WatchList {
        item { WatchHeading(current?.title?.ifBlank { "Без названия" } ?: "Заметка") }
        if (current != null && source.isBlank()) item { WatchCaption("Заметка пока пустая") }
        items(rows) { row ->
            val text = remember(row) {
                val spans = if (row.cells.isEmpty()) row.spans
                    else row.cells.flatMapIndexed { index, cell ->
                        if (index == 0) cell else listOf(MarkdownSpan("  ·  ")) + cell
                    }
                spans.styledMarkdown(watchGold, watchSurface)
            }
            val task = row.task
            val formula = row.math
            when {
                formula != null -> MathFormula(
                    formula,
                    style = MaterialTheme.typography.body2.copy(color = watchInk),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                )
                task != null -> ToggleChip(
                    modifier = Modifier.fillMaxWidth(),
                    checked = task.checked,
                    onCheckedChange = {
                        scope.launch {
                            if (repository.toggle(session, id, source, task)) {
                                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                            }
                        }
                    },
                    label = { Text(text, style = MaterialTheme.typography.body2) },
                    toggleControl = { Checkbox(checked = task.checked) },
                )
                row.rule -> Spacer(Modifier.fillMaxWidth().height(1.dp).background(watchSurface))
                else -> Row(
                    Modifier.fillMaxWidth().padding(start = (row.depth.coerceAtMost(3) * 6).dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    if (row.quote) Text("│ ", color = watchGold)
                    row.marker?.let { Text("$it ", color = watchGold) }
                    Text(text, style = if (row.heading == 0) MaterialTheme.typography.body2 else MaterialTheme.typography.title3,
                        color = if (row.tableHeader) watchGold else watchInk,
                        fontWeight = if (row.heading > 0 || row.tableHeader) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        item { WatchAction("К заметкам", onClick = close) }
    }
}

private fun readableRows(row: MarkdownRow): List<MarkdownRow> {
    if (row.spans.sumOf { it.text.length } <= 100) return listOf(row)
    val result = mutableListOf<MarkdownRow>()
    var buffer = mutableListOf<MarkdownSpan>()
    var remaining = 100
    for (span in row.spans) {
        var start = 0
        while (start < span.text.length) {
            var end = minOf(start + remaining, span.text.length)
            if (end < span.text.length) {
                val separator = span.text.lastIndexOf(' ', end - 1)
                if (separator > start + remaining / 2) end = separator + 1
                if (Character.isHighSurrogate(span.text[end - 1])) end--
            }
            if (end > start) buffer.add(span.copy(text = span.text.substring(start, end)))
            remaining -= end - start
            start = end
            if (start < span.text.length || remaining <= 1) {
                result.add(row.copy(spans = buffer, marker = row.marker.takeIf { result.isEmpty() },
                    task = row.task.takeIf { result.isEmpty() }))
                buffer = mutableListOf()
                remaining = 100
            }
        }
    }
    if (buffer.isNotEmpty()) result.add(row.copy(spans = buffer, marker = null, task = null))
    return result
}

@Composable
internal fun WatchList(content: ScalingLazyListScope.() -> Unit) {
    val round = LocalConfiguration.current.isScreenRound
    val scroll = rememberScalingLazyListState(initialCenterItemIndex = 0)
    Box(Modifier.fillMaxSize()) {
        ScalingLazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = scroll,
            contentPadding = PaddingValues(start = if (round) 20.dp else 12.dp, end = if (round) 20.dp else 12.dp,
                top = if (round) 41.dp else 31.dp, bottom = if (round) 38.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            anchorType = ScalingLazyListAnchorType.ItemStart,
            autoCentering = null,
            rotaryScrollableBehavior = RotaryScrollableDefaults.behavior(scroll),
            content = content,
        )
        PositionIndicator(scalingLazyListState = scroll)
    }
}

@Composable
internal fun WatchHeading(value: String) {
    Text(value, color = watchInk, style = MaterialTheme.typography.title2, fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(), maxLines = 4, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun WatchCaption(value: String) {
    Text(value, color = watchMuted, style = MaterialTheme.typography.caption2, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
}

@Composable
internal fun WatchAction(title: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Chip(
        label = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        enabled = enabled,
        colors = if (primary) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors(),
    )
}

@Composable
private fun WatchField(value: String, change: (String) -> Unit, hint: String, type: KeyboardType, multiline: Boolean = false) {
    val shape = RoundedCornerShape(15.dp)
    BasicTextField(
        value = value, onValueChange = change,
        modifier = Modifier.fillMaxWidth().border(1.dp, watchMuted, shape),
        singleLine = !multiline, minLines = if (multiline) 2 else 1, maxLines = if (multiline) 4 else 1,
        textStyle = MaterialTheme.typography.body2.copy(color = watchInk),
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
        cursorBrush = SolidColor(watchGold),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp)) {
                if (value.isEmpty()) Text(hint, color = watchMuted, style = MaterialTheme.typography.body2)
                inner()
            }
        },
    )
}

private suspend fun connectionMessage(context: android.content.Context, repository: NotesRepository): String = try {
    withTimeoutOrNull(8_000) { checkConnection(context, repository) } ?: "Часы не получили ответ от телефона."
} catch (error: CancellationException) {
    throw error
} catch (_: Exception) {
    "Не удалось проверить связь. Проверьте подключение часов."
}
