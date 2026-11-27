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
