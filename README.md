# Lurg Notes

Исходный код Lurg Notes. Android-приложения объединены в одно Gradle-монорепо:
телефонный клиент **0.5.21** (`:mobile`) и клиент **Wear OS 1.2.5** (`:wear`).
Оба приложения имеют `applicationId = pro.lurg.notes` и общий код в
библиотеке `:shared`. Для Play-пары и Wearable Data Layer release-APK должны
быть подписаны одним сертификатом; локальная debug-подпись у них уже общая.

В репозитории также сохранены сервер заметок, шлюз синхронизации LCP и
продуктовая страница.

## Состав

| Папка | Содержимое |
| --- | --- |
| `mobile/` | Нативный телефонный клиент: редактор, локальные данные, E2EE, HTTP/LCP sync, Lurg ID, Graph, FCM, обновления, QR-подтверждение входа на часах, ресурсы и тесты. |
| `wear/` | Самостоятельное Wear OS-приложение: заметки, Markdown/математика, вход по QR через Lurg ID, вход Self-Hosted, Data Layer, обновления. |
| `shared/` | Android-библиотека для обоих приложений: ядро заметок для часов, Markdown/LaTeX-рендеринг, обновление APK и модели общих API. |
| `gradle/libs.versions.toml` | Единый version catalog: AGP, Kotlin, Compose, Room, WorkManager, Firebase и остальные зависимости. |
| `server/` | Notes API и его зависимости: авторизация, AI, Graph, push, outbox, начальная схема БД и цепочка миграций. |
| `lcp/` | WebSocket-шлюз, Redis Streams, возобновление сессий, уведомления об изменениях и тесты. |
| `website/` | Исходники страницы Lurg Notes с общими компонентами и стилями Lurg. |
| `docs/` | Архитектура, описание продукта, протокол E2EE и тестирование. |

## Сборка Android и Wear OS

Нужны JDK 17 и Android SDK 36. Укажите SDK в `local.properties`
(`sdk.dir=/path/to/Android/Sdk`) или через `ANDROID_HOME`. Из корня
репозитория:

```bash
./gradlew :mobile:assembleDebug :wear:assembleDebug
```

Debug APK:

- `mobile/build/outputs/apk/debug/mobile-debug.apk`
- `wear/build/outputs/apk/debug/wear-debug.apk`

JVM-тесты и проверка сборки:

```bash
./gradlew :mobile:testDebugUnitTest :shared:testDebugUnitTest
./gradlew :mobile:assembleDebugAndroidTest
```

Подробности: [mobile/README.md](mobile/README.md) и
[wear/README.md](wear/README.md).

### Идентификаторы и подпись

Оба приложения используют `applicationId = pro.lurg.notes`; namespace часов —
`pro.lurg.notes.watch`, namespace общей библиотеки — `pro.lurg.notes.shared`.
Для установки пары «телефон + часы», Play и работы Data Layer APK должны быть
подписаны одним сертификатом. Корневой `build.gradle.kts` настраивает подпись
сразу для обоих модулей:

- `:mobile` предпочитает `LURG_ANDROID_SIGNING_PROPERTIES` и переменные
  `LURG_ANDROID_KEYSTORE_PATH`, `LURG_ANDROID_KEYSTORE_PASSWORD`,
  `LURG_ANDROID_KEY_ALIAS`, `LURG_ANDROID_KEY_PASSWORD`;
- `:wear` предпочитает `NOTES_SIGNING_PROPERTIES` и переменные `NOTES_KEYSTORE`,
  `NOTES_STORE_PASSWORD`, `NOTES_KEY_ALIAS`, `NOTES_KEY_PASSWORD`;
- если задан только один набор, он применяется к обоим приложениям;
- если заданы оба набора, мобильный модуль использует свой ключ, а часы — свой,
  что сохраняет текущие production-идентичности. Для Data Layer в release
  задайте обоим модулям один и тот же сертификат.

Release-сборка без настроенной для модуля подписи завершится с понятной
ошибкой. Debug-сборка всегда использует общий `keystore/debug.keystore`,
поэтому телефон и часы согласованы и в debug-варианте. Release-ключи в
репозиторий не добавляются.

### Firebase

Firebase необязателен для сборки. Для push-уведомлений положите собственный
`mobile/google-services.json`; его структура описана в
`mobile/google-services.json.example`. Файл исключён из Git. Без него
приложение собирается, а регистрация push корректно пропускается.

### Локальные API

Debug-сборка телефона по умолчанию использует публичные API Lurg. Для своего
сервера задайте при сборке:

```bash
LURG_DEBUG_API_URL=https://api.example.com \
LURG_DEBUG_AUTH_URL=https://auth.example.com/api/v1/auth \
LURG_DEBUG_LCP_WS_URL=wss://lcp.example.com/connect \
./gradlew :mobile:assembleDebug
```

Адреса Self-Hosted-режима часов задаются Gradle-свойствами
`-PnotesDebugUrl=...`, `-PnotesReleaseUrl=...` и `-PlurgNotesDebugUrl=...`;
URL должны заканчиваться на `/`, release-адреса — использовать HTTPS.

## Локальный сервер

Нужны Docker Engine и Docker Compose v2:

```bash
cp .env.example .env
# Заполните четыре обязательных секрета своими случайными значениями.
# Для каждого значения: python3 -c 'import secrets; print(secrets.token_hex(32))'
docker compose up --build
```

API будет доступен на `http://127.0.0.1:8000`, шлюз — на
`ws://127.0.0.1:8001/connect`. PostgreSQL и Redis доступны внутри Compose. На
новом пустом volume сначала применяется `server/schema.sql`, затем Alembic
выполняет миграции. Для существующей БД первоначальная схема не выполняется
повторно.

API-ключи AI, почтовая отправка Brevo и Firebase настраиваются отдельно. Для
регистрации/входа с почтовым кодом требуется рабочая почтовая конфигурация.
HTTPS/WSS и reverse proxy для собственного публичного сервера настраиваются
владельцем. Нативный клиент требует HTTPS для удалённых сервисов; локальные
UI-тесты используют отдельные эмуляторные настройки.

Ручной запуск и тесты: [server/README.md](server/README.md),
[lcp/README.md](lcp/README.md). Compose описывает самостоятельное локальное
окружение, не требует production-сетей Lurg и не разворачивает действующую
инфраструктуру компании.

## Страница продукта

```bash
cd website
npm ci
npm run build
npm start
```

## Документация

- [Архитектура и границы компонентов](docs/ARCHITECTURE.md).
- [Редактор, синхронизация и API](docs/LURG_NOTES.md).
- [Протокол E2EE v2](docs/lurg-notes-e2ee-v2.md).
- [Тестирование и проверенные ограничения](docs/TESTING.md).
