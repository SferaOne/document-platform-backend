# Placeholder/Jinjava — изменения

## Диагноз

В проекте находились два параллельных механизма обработки YAML/Jinja:
`layout-processing/LayoutProcessor` и `jinja2/mioasis-yaml/TemplateEngine`.
`ScenarioPipeline` вызывал только первый. Изменения и тесты в `jinja2/`
не влияли на результат REST и `runScenarios`.

## Изменения

1. `LayoutProcessor` заменён адаптером к `TemplateEngine`.
2. Модуль `jinja2/mioasis-yaml` включён в корневую Gradle-сборку как
   `:yaml-template-engine`, подключён к `:layout-processing`.
3. Сохранены входные контракты `ScenarioRepository` и `ScenarioPipeline`.
4. Добавлены регрессионные тесты: кавычки в placeholder, локальная переменная
   цикла, placeholder во включённом YAML, ошибка отсутствующего поля.
5. Добавлен Gradle Wrapper JAR из приложенного референсного проекта и
   исправлен способ его вызова в `gradlew`.

## Проверить локально

```bash
./gradlew :yaml-template-engine:test :layout-processing:test
./gradlew :document-api:runScenarios
```

В `resolved-layout.json` значения должны быть вычисленными строками без
`{{ ... }}`. Особое внимание — сценариям 01, 05, 06, 09, 10, 12.

## Ограничение

Компиляция и запуск не подтверждены: окружение подготовки не смогло скачать
Gradle 9.3.1. Если локальные тесты выявят несовместимость Jinjava API,
потребуется адаптация в модуле YAML-движка.
