# Debug signing key

`debug.keystore` — общий debug-ключ телефона и часов. Он не является секретом
и нужен только для того, чтобы `:mobile` и `:wear` в debug-сборке были
подписаны одинаково и могли обмениваться данными через Wearable Data Layer.

- store password: `android`
- key alias: `androiddebugkey`
- key password: `android`
- SHA-256: `fac61745dc0903786fb9ede62a962b399f7348f0bb6f899b8332667591033b9c`

Release-ключи в репозиторий не добавляются. Оба приложения подписываются одним
release-сертификатом через переменные окружения или `signing.properties`;
подробности — в корневом `README.md`.

## Release

Production release key is loaded from `LURG_ANDROID_SIGNING_PROPERTIES` or
`LURG_ANDROID_*` environment variables. It is shared by `:mobile` and `:wear`
and is never committed. Both apps pin its SHA-256
`053fe44fabe00e67309a277918606968f6225cf1c5a1eac31448f8c620b373c0` in the
in-app update verifier. If release variables are absent, release builds fall
back to this debug key with a warning and must not be published.
