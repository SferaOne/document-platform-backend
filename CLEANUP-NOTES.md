# YAML engine cleanup — Jinja filters

## Изменения

- Удалён нестандартный модификаторный pipeline: `FnBlockPreprocessorStrategy`, `ModifierStrategy`, `ModifierArgs`, `ModifierRegistry`.
- `TemplateEngine`: Include → ScalarEscape → Jinjava → YAML Validation. `if/for` остаются штатными конструкциями Jinjava.
- Удалены `$___` escape и guarded spans, а также маркеры стилей модификаторов.
- `DocumentFilters`: типизированные Jinja-фильтры `format_money`, `format_number`, `format_date`; `upper`, `lower`, `round`, `join` выполняет Jinjava.
- `format_money`/`format_number`: `BigDecimal`, явный масштаб и HALF_UP; даты — ISO LocalDate или OffsetDateTime с явной зоной в исходном значении, без systemDefault.
- Тесты старого `{%fn ... %}` заменены на Jinja-фильтры, добавлены тесты дат, чисел, строковых идентификаторов и отказа от legacy-синтаксиса.

## Проверка

```sh
./gradlew :yaml-template-engine:test :layout-processing:test
./gradlew :document-api:runScenarios
```

Сборка в текущем окружении не подтверждена: Gradle Wrapper пытается скачать Gradle 9.3.1, сеть недоступна (`UnknownHostException: services.gradle.org`).

## Открытые риски

- Стандартный `round` Jinjava может иметь отличающуюся семантику от прежнего модификатора. Используйте `format_number` для явного количества знаков.
- `ScalarEscapeStrategy` по-прежнему анализирует YAML-скаляры лексически, а не через YAML AST.
- `IncludeStrategy` остаётся текстовой предобработкой, с ограничениями при включениях внутри неисполняемых веток.
- Проверка корректности сценариев в PDF/DOCX требует локального интеграционного прогона.
