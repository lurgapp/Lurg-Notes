package pro.lurg.notes

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pro.lurg.notes.api.AuthUser
import pro.lurg.notes.security.LurgRecovery
import pro.lurg.notes.api.E2eeAccess
import pro.lurg.notes.api.E2eeDeviceStatus

enum class NotesSettingsRoute(val title: String) {
  Home("Настройки"), Account("Аккаунт"), Privacy("Приватность"), Devices("Устройства и восстановление"),
  Sync("Синхронизация"), Editor("Редактор"), Updates("Обновления"), About("О приложении");
  fun parent(): NotesSettingsRoute? = if (this == Home) null else Home
}

private val Surface = Color(0xFF0B0B0D)
private val CardSurface = Color(0xFF16161A)
private val Border = Color(0xFF26262E)
private val Ink = Color(0xFFF5F6F8)
private val Subtle = Color(0xFF919BA9)
private val Accent = Color(0xFFFACC15)

@Composable
fun NotesSettingsScreen(
  user: AuthUser, checkingUpdate: Boolean, updateStatus: String?, updateAvailable: Boolean,
  onClose: () -> Unit, onLogout: () -> Unit, onGraph: () -> Unit,
  onCheckUpdate: () -> Unit, onDownloadUpdate: () -> Unit,
  e2eeStatus: String?, devices: List<E2eeDeviceStatus>, currentDeviceId: String,
  e2eeAccess: E2eeAccess, e2eeBusy: Boolean, onRefreshDevices: () -> Unit,
  onSetupE2ee: () -> Unit, onApproveE2ee: (E2eeDeviceStatus) -> Unit,
  onRevokeE2ee: (E2eeDeviceStatus) -> Unit, onRecoverE2ee: (String) -> Unit,
  onLinkLurgRecovery: () -> Unit, startWithDevices: Boolean,
  privateScreen: Boolean, onPrivateScreen: () -> Unit, syncStatus: String,
  onSync: () -> Unit, motionEnabled: Boolean,
  backgroundSync: Boolean, onBackgroundSync: (Boolean) -> Unit, onScanQr: () -> Unit
) {
  var routeName by rememberSaveable(user.id, startWithDevices) { mutableStateOf(if (startWithDevices) NotesSettingsRoute.Devices.name else NotesSettingsRoute.Home.name) }
  val route = NotesSettingsRoute.valueOf(routeName)
  LaunchedEffect(route, user.id) {
    if (route == NotesSettingsRoute.Devices) onRefreshDevices()
  }
  var recoveryInput by remember { mutableStateOf("") }
  var replacePrompt by remember { mutableStateOf<String?>(null) }
  val uriHandler = LocalUriHandler.current
  var logoutPrompt by remember { mutableStateOf(false) }
  var trustPrompt by remember { mutableStateOf<E2eeDeviceStatus?>(null) }
  var revokePrompt by remember { mutableStateOf<E2eeDeviceStatus?>(null) }
  val uri = LocalUriHandler.current
  fun back() { route.parent()?.let { routeName = it.name } ?: onClose() }
  BackHandler { back() }
  Column(Modifier.fillMaxSize().background(Surface).statusBarsPadding().navigationBarsPadding().imePadding()) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
      TextButton(onClick = { back() }, modifier = Modifier.size(48.dp).semantics { contentDescription = "Назад" }) { Text("←", color = Ink, fontSize = 26.sp) }
      Text(route.title, color = Ink, fontSize = 21.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.weight(1f).padding(start = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    AnimatedContent(route, transitionSpec = { fadeIn(tween(if (motionEnabled) 130 else 0)) togetherWith fadeOut(tween(if (motionEnabled) 90 else 0)) }, label = "settings-route", modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) { destination ->
      Column(Modifier.widthIn(max = 640.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (destination) {
          NotesSettingsRoute.Home -> {
            val name = user.name.ifBlank { user.email.substringBefore('@').ifBlank { "Lurg Notes" } }
            SettingsCard {
              Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(Accent), contentAlignment = Alignment.Center) {
                  Text(name.take(1).uppercase(), color = Surface, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f)) {
                  Text(name, color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                  if (user.email.isNotBlank()) Text(user.email, color = Subtle, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
              }
            }
            SettingsGroup("Профиль и безопасность") {
              SettingsRow("Аккаунт", "Lurg ID и личный Graph") { routeName = NotesSettingsRoute.Account.name }
              SettingsDivider()
              SettingsRow("Устройства и восстановление", "Доверенные устройства и ключ заметок") { routeName = NotesSettingsRoute.Devices.name }
              SettingsDivider()
              SettingsRow("Приватность", if (privateScreen) "Приватный экран включён" else "Защита экрана и облачной копии") { routeName = NotesSettingsRoute.Privacy.name }
            }
            SettingsGroup("Часы") {
              SettingsRow("Сканировать QR-код", "Подтвердить вход в Lurg Notes на часах", onClick = onScanQr)
            }
            SettingsGroup("Данные и работа") {
              SettingsRow("Синхронизация", syncStatus) { routeName = NotesSettingsRoute.Sync.name }
              SettingsDivider()
              SettingsRow("Редактор", "Markdown, форматирование и жесты") { routeName = NotesSettingsRoute.Editor.name }
            }
            SettingsGroup("Система") {
              SettingsRow("Обновления", "Lurg Notes ${BuildConfig.VERSION_NAME}") { routeName = NotesSettingsRoute.Updates.name }
              SettingsDivider()
              SettingsRow("О приложении", "Документация и условия") { routeName = NotesSettingsRoute.About.name }
            }
          }
          NotesSettingsRoute.Account -> {
            SettingsValue("Имя", user.name)
            SettingsValue("Почта", user.email)
            SettingsValue("Lurg ID", user.id)
            SettingsRow("Мой Graph", "Ваш подтверждённый личный контекст", onClick = onGraph)
            SettingsCaption("При смене аккаунта локальные заметки изолируются по Lurg ID. Они не отображаются другому пользователю.")
            SettingsAction("Выйти из аккаунта", danger = true) { logoutPrompt = true }
          }
          NotesSettingsRoute.Privacy -> {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
              Column(Modifier.weight(1f)) { Text("Приватный экран", color = Ink, fontSize = 18.sp); SettingsCaption("Скрывает содержимое в недавних приложениях и запрещает снимки экрана.") }
              Switch(checked = privateScreen, onCheckedChange = { onPrivateScreen() }, modifier = Modifier.semantics { contentDescription = "Приватный экран" })
            }
            SettingsValue("Облачная копия", "Шифрование на устройстве")
            SettingsCaption("Локальный текст хранится в базе приложения без отдельного шифрования. Фотографии пока остаются только на этом устройстве.")
            SettingsValue("Обработка AI", "Только после вашего разрешения")
            SettingsCaption("AI получает выбранный текст или текст заметки. Результат открывается в предпросмотре и применяется отдельно.")
            SettingsRow("Доверенные устройства", "Настройка ключей и восстановления") { routeName = NotesSettingsRoute.Devices.name }
          }
          NotesSettingsRoute.Devices -> {
            val accessText = when (e2eeAccess) {
              E2eeAccess.NOT_CHECKED -> "Проверьте состояние устройства"
              E2eeAccess.NOT_REGISTERED -> "Устройство ещё не подключено"
              E2eeAccess.WAITING_FOR_APPROVAL -> "Ожидает подтверждения"
              E2eeAccess.NEEDS_RECOVERY -> "Требуется восстановление доступа"
              E2eeAccess.NEEDS_KEY -> "Подключите облачную синхронизацию"
              E2eeAccess.READY -> "Устройство доверено"
            }
            SettingsCard {
              Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(accessText, color = if (e2eeAccess == E2eeAccess.READY) Ink else Accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (e2eeAccess == E2eeAccess.WAITING_FOR_APPROVAL) SettingsCaption("Откройте этот раздел на доверенном устройстве и подтвердите подключение.")
                e2eeStatus?.let { SettingsCaption(it) }
                SettingsAction(if (e2eeBusy) "Проверяем…" else "Обновить статус", enabled = !e2eeBusy, onClick = onRefreshDevices)
                if (e2eeAccess in setOf(E2eeAccess.NEEDS_KEY, E2eeAccess.NOT_REGISTERED)) {
                  SettingsAction(if (e2eeAccess == E2eeAccess.NOT_REGISTERED) "Подключить устройство" else "Подключить синхронизацию",
                    enabled = !e2eeBusy, onClick = onSetupE2ee)
                }
              }
            }
            SettingsGroup("Восстановление устройства") {
              Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsCaption("После переноса ключа в Lurg ID заметки открываются на любом телефоне после входа. Для восстановления старой копии введите связанный код Lurg ID или сохранённый ключ Notes.")
                BasicTextField(value = recoveryInput, onValueChange = { recoveryInput = it.take(256) }, enabled = !e2eeBusy, singleLine = true,
                  visualTransformation = PasswordVisualTransformation(), textStyle = androidx.compose.ui.text.TextStyle(color = Ink, fontSize = 16.sp),
                  cursorBrush = SolidColor(Accent), modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF22222A)).padding(14.dp).semantics { contentDescription = "Код Lurg ID или ключ Notes" },
                  decorationBox = { inner -> Box { if (recoveryInput.isBlank()) Text("Код Lurg ID или ключ Notes", color = Subtle, fontSize = 14.sp); inner() } })
                SettingsAction("Восстановить это устройство", enabled = recoveryInput.isNotBlank() && !e2eeBusy) {
                  val entered = recoveryInput
                  recoveryInput = ""
                  if (LurgRecovery.normalize(entered) != null) replacePrompt = entered else onRecoverE2ee(entered)
                }
                if (e2eeAccess == E2eeAccess.READY) {
                  SettingsAction("Подключить recovery-коды Lurg ID", enabled = !e2eeBusy, onClick = onLinkLurgRecovery)
                }
                SettingsAction("Открыть безопасность Lurg ID") { uriHandler.openUri("https://account.lurg.pro/#security") }
              }
            }
            if (devices.isNotEmpty()) SettingsGroup("Доверенные устройства") {
              devices.forEachIndexed { index, device ->
                if (index > 0) SettingsDivider()
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                  Text(device.name + if (device.id == currentDeviceId) " · это устройство" else "", color = Ink, fontSize = 16.sp)
                  SettingsCaption(when (device.status) {
                    "active" -> "Доверено"
                    "pending" -> "Ожидает подтверждения"
                    "revoked" -> "Доступ отозван"
                    else -> "Проверьте статус"
                  })
                  if (device.status == "pending" && e2eeAccess == E2eeAccess.READY) SettingsAction("Доверить", enabled = !e2eeBusy) { trustPrompt = device }
                  if (device.status == "active" && device.id != currentDeviceId && e2eeAccess == E2eeAccess.READY) {
                    SettingsAction("Отозвать доступ", danger = true, enabled = !e2eeBusy) { revokePrompt = device }
                  }
                }
              }
            }
          }
          NotesSettingsRoute.Sync -> {
            SettingsValue("Состояние", syncStatus)
            SettingsCard {
              Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                  Text("Фоновая проверка", color = Ink, fontSize = 16.sp)
                  SettingsCaption("Android проверяет облачную копию примерно каждые 15 минут при доступной сети.")
                }
                Switch(checked = backgroundSync, onCheckedChange = onBackgroundSync,
                  modifier = Modifier.semantics { contentDescription = "Фоновая проверка" })
              }
            }
            SettingsCaption("Заметки сохраняются сразу. Синхронизация запускается после правки, при открытии, восстановлении сети или получении изменений с другого устройства.")
            SettingsAction("Синхронизировать сейчас", onClick = onSync)
            SettingsCaption("Фотографии доступны на этом устройстве.")
          }
          NotesSettingsRoute.Editor -> {
            SettingsValue("Форматирование", "Выделите текст и нажмите Aa")
            SettingsCaption("Жирный, курсив, зачёркивание, код и ссылки применяются к выделению. H1–H3, списки, чек-листы, цитаты и таблицы — к блоку.")
            SettingsValue("Markdown", "Формат виден во время редактирования")
            SettingsCaption("Вставляйте Markdown из буфера. Заголовки и списки превращаются в блоки; завершённые inline-маркеры показываются как форматирование. Кнопка чтения открывает чистый предпросмотр.")
            SettingsValue("Сохранение", "Автоматически на устройстве")
            SettingsCaption("Стрелка и системный жест назад закрывают сначала открытое меню, затем заметку. Отмена и повтор работают в текущей сессии редактора.")
            SettingsValue("Анимации", if (motionEnabled) "С учётом системных настроек" else "Отключены в системе")
          }
          NotesSettingsRoute.Updates -> {
            SettingsValue("Установлено", "Lurg Notes ${BuildConfig.VERSION_NAME}")
            updateStatus?.let { SettingsCaption(it) }
            SettingsAction(if (checkingUpdate) "Проверяем…" else "Проверить обновления", enabled = !checkingUpdate, onClick = onCheckUpdate)
            if (updateAvailable) SettingsAction("Установить обновление", onClick = onDownloadUpdate)
            SettingsAction("Скачать APK с сайта") { uri.openUri("https://notes.lurg.pro/download/lurg-notes.apk") }
            SettingsCaption("Новый выпуск приходит пушем от Lurg Notes. После отказа обновление остаётся здесь. APK проверяется по размеру, SHA-256 и подписи перед установкой.")
          }
          NotesSettingsRoute.About -> {
            Text("Lurg Notes", color = Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            SettingsCaption("Версия ${BuildConfig.VERSION_NAME} · Android")
            SettingsRow("Документация", "Редактор, синхронизация и приватность") { uri.openUri("https://lurg.pro/docs/lurg-notes") }
            SettingsRow("Политика конфиденциальности", "lurg.pro") { uri.openUri("https://lurg.pro/privacy") }
            SettingsRow("Сайт Notes", "notes.lurg.pro") { uri.openUri("https://notes.lurg.pro") }
          }
        }
        Spacer(Modifier.height(20.dp))
      }
    }
  }
  if (logoutPrompt) SettingsConfirmation("Выйти из аккаунта?", "Локальная копия сохранится, но будет скрыта до повторного входа в этот Lurg ID.", { logoutPrompt = false }, { logoutPrompt = false; onLogout() })
  replacePrompt?.let { code -> SettingsConfirmation(
    "Перепривязать Lurg Notes?",
    "Этот телефон подключится к синхронизации. Прежние устройства сохранят доступ. Локальные заметки сохранятся.",
    { replacePrompt = null }, { replacePrompt = null; onRecoverE2ee(code) }
  ) }
  trustPrompt?.let { device -> SettingsConfirmation("Доверить устройству?", "${device.name} получит доступ к вашей облачной копии заметок. Сверьте отпечаток: ${device.fingerprint}", { trustPrompt = null }, { trustPrompt = null; onApproveE2ee(device) }) }
  revokePrompt?.let { device -> SettingsConfirmation("Отозвать доступ?", "${device.name} больше не сможет синхронизировать облачную копию.", { revokePrompt = null }, { revokePrompt = null; onRevokeE2ee(device) }) }
}

@Composable private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
  val shape = RoundedCornerShape(16.dp)
  Column(Modifier.fillMaxWidth().clip(shape).background(CardSurface).border(1.dp, Border, shape), content = content)
}

@Composable private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
    Text(title, modifier = Modifier.padding(start = 3.dp), color = Subtle, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    SettingsCard(content)
  }
}

@Composable private fun SettingsDivider() = HorizontalDivider(color = Border, modifier = Modifier.padding(horizontal = 14.dp))

@Composable private fun SettingsRow(title: String, subtitle: String, onClick: () -> Unit) {
  Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 13.dp, horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(title, color = Ink, fontSize = 18.sp); Text(subtitle, color = Subtle, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
    Text("›", color = Subtle, fontSize = 26.sp, modifier = Modifier.padding(start = 12.dp))
  }
}
@Composable private fun SettingsValue(label: String, value: String) { Column(Modifier.padding(vertical = 6.dp)) { Text(label, color = Subtle, fontSize = 13.sp); Text(value, color = Ink, fontSize = 18.sp, modifier = Modifier.padding(top = 5.dp)) } }
@Composable private fun SettingsCaption(text: String) { Text(text, color = Subtle, fontSize = 14.sp, lineHeight = 21.sp) }
@Composable private fun SettingsAction(label: String, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
  TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(13.dp)).background(Color(0xFF222B35))) { Text(label, color = if (!enabled) Subtle else if (danger) Color(0xFFFF8797) else Accent, fontSize = 16.sp) }
}
@Composable private fun SettingsConfirmation(title: String, body: String, cancel: () -> Unit, confirm: () -> Unit) {
  AlertDialog(onDismissRequest = cancel, title = { Text(title) }, text = { Text(body) }, confirmButton = { TextButton(onClick = confirm) { Text("Да") } }, dismissButton = { TextButton(onClick = cancel) { Text("Отмена") } }, containerColor = Surface, titleContentColor = Ink, textContentColor = Ink)
}
