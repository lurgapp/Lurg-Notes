# Тестирование

## Android и Wear OS

Нужны JDK 17 и Android SDK 36. Из корня репозитория:

```bash
./gradlew :mobile:assembleDebug :wear:assembleDebug
./gradlew :mobile:testDebugUnitTest :shared:testDebugUnitTest
./gradlew :mobile:assembleDebugAndroidTest
```

JVM-тесты проверяют Markdown, состояние редактора, E2EE, синхронизацию и обновления. Instrumented tests требуют эмулятор или устройство и отдельные локальные сервисы; подробности — в [mobile/README.md](../mobile/README.md) и [wear/README.md](../wear/README.md). Проверка подписи внешнего production APK требует `LURG_UPDATE_TEST_APK`.

## Server

Из `server/`, после установки `requirements-dev.txt` в виртуальное окружение:

```bash
env -u LURG_TEST_DATABASE_URL .venv/bin/python -m pytest -q
```

Обычные тесты используют синтетические настройки и mock-сервисы. PostgreSQL integration tests включаются только через `LURG_TEST_DATABASE_URL`. Fixture принимает localhost-базу с именем `lurgtest` и создаёт временные схемы. Для неё требуется pgvector. Подробнее — в [Server README](../server/README.md).

## LCP

Из `lcp/`, после установки `.[dev]`:

```bash
.venv/bin/pytest -q
# Полный lifespan/WebSocket-тест требует отдельный локальный Redis:
LCP_TEST_REDIS_URL=redis://127.0.0.1:16479/0 .venv/bin/pytest -q
```

## Website

Из `website/`:

```bash
npm ci
NEXT_TELEMETRY_DISABLED=1 npm run build
```

## Проверенный снимок

Для Android-монорепо 0.5.21 / 1.2.5 проверки выполнены 27 ноября 2026 года:

| Компонент | Результат |
| --- | --- |
| `:mobile` | Debug APK и instrumented test APK собраны; JVM: 64 tests, 0 failed, 1 skipped. |
| `:wear` | Debug APK собран; minSdk 30, `android.hardware.type.watch`. |
| `:shared` | JVM: 11 tests passed. |
| Подпись | Debug APK обоих модулей подписаны одним сертификатом (`fac61745…`); release APK обоих модулей подписаны общим production-ключом `LURG_ANDROID_*` (`053fe44f…`). |

Для серверной части, LCP и website сохранён снимок предыдущей публикации 0.5.4 (14 октября 2026 года):

| Компонент | Результат |
| --- | --- |
| Server | 227 passed, 22 PostgreSQL integration tests skipped. |
| LCP | 48 passed, 1 native Redis test skipped. |
| Website | Production build, TypeScript и статическая генерация страницы прошли. |
| Alembic | 27 связанных ревизий, единственный head `20261008_0027`. |
| Compose | YAML, build contexts, пути и настройки проверены статически. |

Этот прогон не подтверждает запуск Compose, применение миграций в настоящей PostgreSQL, доставку email/FCM, реальные AI-провайдеры и полную HTTP/WebSocket-связку. Instrumented-тесты Android на устройстве не запускались. Release-подпись обоих APK проверена production-ключом, fallback без ключей — debug-сертификатом.
