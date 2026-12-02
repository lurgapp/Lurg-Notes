# Lurg Notes Mobile

Нативный телефонный клиент Lurg Notes на Kotlin и Jetpack Compose.

| Параметр | Значение |
| --- | --- |
| namespace | `pro.lurg.notes` |
| applicationId | `pro.lurg.notes` |
| minSdk | 23 |
| compileSdk / targetSdk | 36 / 36 |
| versionCode / versionName | 41 / 0.5.23 |
| Java / Kotlin | JDK 17 / Kotlin 2.1.10 |
| UI | Compose BOM 2025.02.00, Material 3 |
| локальные данные | Room 2.7.2 |
| фоновая синхронизация | WorkManager 2.10.0 |

## Сборка

Из корня репозитория:

```bash
./gradlew :mobile:assembleDebug
```

APK: `mobile/build/outputs/apk/debug/mobile-debug.apk`.

JVM-тесты:

```bash
./gradlew :mobile:testDebugUnitTest
```

Instrumented test APK:

```bash
./gradlew :mobile:assembleDebugAndroidTest
```

Тесты запускаются на эмуляторе/устройстве с установленными локальными
сервисами; для проверки подписи внешнего APK задайте `LURG_UPDATE_TEST_APK`.

## Firebase

Push не обязателен для сборки. Чтобы включить FCM, положите
`mobile/google-services.json` (шаблон — `google-services.json.example`).
Файл исключён из Git: конфигурация у каждого окружения своя. Без него
`com.google.gms.google-services` не подключается, а приложение собирается.

## Подпись

Release-подпись настраивается в корневом `build.gradle.kts` и общая с `:wear`:
основной ключ берётся из `LURG_ANDROID_*`, `NOTES_*` — legacy fallback. Если
release-ключ не задан, APK подписывается общим `keystore/debug.keystore` с
предупреждением; публиковать такую сборку нельзя. Debug-сборка также
использует общий debug-ключ.

## Связь с часами

Телефон подтверждает вход Wear OS в Lurg ID: сканирует QR, показывает имя
устройства и код сверки, а затем передаёт часам зашифрованный ключ заметок.
Точка входа — `NotesWearPairing.kt`; серверный протокол — E2EE v2.
