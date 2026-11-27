# Lurg Notes Wear OS

Самостоятельное приложение Lurg Notes для Wear OS на Kotlin и Compose for Wear
OS.

| Параметр | Значение |
| --- | --- |
| namespace | `pro.lurg.notes.watch` |
| applicationId | `pro.lurg.notes` (совпадает с телефоном) |
| minSdk | 30 |
| compileSdk / targetSdk | 36 / 36 |
| versionCode / versionName | 9 / 1.2.6 |
| Java / Kotlin | JDK 17 / Kotlin 2.1.10 |
| UI | Compose BOM 2025.02.00, Wear Compose 1.4.1 |
| связь | Wearable Data Layer, Lurg ID QR, Self-Hosted API |

## Сборка

Из корня репозитория:

```bash
./gradlew :wear:assembleDebug
```

APK: `wear/build/outputs/apk/debug/wear-debug.apk`.

Release 1.2.6 (versionCode 9) подписывается общим ключом `LURG_ANDROID_*`.
Канонический update-манифест — `releases/lurg-notes-wear-update.json`; он
публикуется как `https://notes.lurg.pro/wear/update.json` вместе с APK.
Манифест проверяется тестом `:shared` через реальный `NativeUpdatePolicy`.

## Установка и пара

`applicationId` совпадает с `:mobile` — это требование Play-пары «телефон +
часы». Debug-сборки обоих модулей подписываются общим
`keystore/debug.keystore`. Для release оба модуля используют единый ключ из
`LURG_ANDROID_*` (общий с `:mobile`); `NOTES_*` — только legacy fallback. Без
release-ключа сборка откатывается на debug-ключ с предупреждением — такие APK
нельзя публиковать.

Основной вход — QR-код на часах: телефон сканирует его в настройках Lurg Notes
и подтверждает устройство. После подтверждения часы получают отдельный сеанс
и ключ заметок. Также доступны вход Self-Hosted по почте/паролю и получение
сеанса по Wearable Data Layer.

## Общий код

`:wear` зависит от `:shared`: база Room, репозиторий заметок, Markdown и
LaTeX-рендеринг, API часов и общий установщик обновлений. Отдельной копии этих
исходников в модуле нет.
