# AzLink Forge 1.7.10

Рабочий модуль под Forge **10.13.4.1614** / MC **1.7.10**.

Сборка **изолирована** (RetroFuturaGradle конфликтует с ForgeGradle 6 / NeoForge в одном multi-project).

```bash
# из корня репозитория
./gradlew buildForge1710
# или все платформы
./gradlew buildAllPlatforms

# напрямую
./gradlew -p forge-1.7.10 build
```

Готовый JAR находится в `forge-1.7.10/build/libs/AzLink-Forge-*-1.7.10.jar`.

## Установка на GTNH Alpha и Endgame

Ставьте один и тот же JAR на оба узла. Режим выбирается по настройкам инстанса.

- Alpha использует `config/azlink/config.json` для обычного обмена с сайтом и выдачи покупок.
- Endgame использует `config/azlink/spawn-teleport-link.json` с полями `siteUrl` и `siteKey` привязки GTNH. В этом режиме AzLink обрабатывает только переносы на спаун.

При обновлениях заменяйте JAR одной сборкой на обоих узлах и сохраняйте файлы привязки в `config/azlink`. После запуска проверьте, что сайт получил подтверждение переноса от `gtnh.alpha` и `gtnh.endgame`.
