# Document Platform PoC — scenario-driven M0 (v0.9)

Java 21 / Gradle / Spring Boot 3.5 / Jinjava / SnakeYAML / Apache POI / Apache FOP.

## Build and start

```bash
gradle :document-api:bootJar
java -jar document-api/build/libs/document-platform-poc.jar
```

Run from the project root. Or set `SCENARIOS_DIR` to an absolute directory containing fixtures.

At startup the app logs which build is running and which fixtures it reads:

```
Scenarios ready: dir=/.../scenarios count=12 build=0.9-M0 built 2026-10-29 17:10:50
```

Compare `build=` with the jar timestamp (`ls -l document-api/build/libs/`). A different value means an
old process is still serving the port — stop it (`pkill -f document-platform-poc.jar`) before starting
a rebuilt jar.

Swagger UI: http://localhost:8080/swagger-ui.html

## API

- `GET /api/v1/scenarios` — names
- `POST /api/v1/scenarios/{name}/resolve` — resolved layout JSON
- `POST /api/v1/scenarios/{name}/compose` — serialized Document Model JSON
- `POST /api/v1/scenarios/{name}/render/pdf` — PDF
- `POST /api/v1/scenarios/{name}/render/docx` — DOCX

POST body is **Data JSON itself**, without a wrapper. The body is deep-merged into the fixture's
`data.json`: absent body, `null` and `{}` keep the fixture, nested objects are merged key by key,
scalars and arrays replace the fixture value. A single `{"data": {...}}` envelope is unwrapped, so
the default empty body produced by Swagger UI can never blank the document.

```bash
curl -s http://localhost:8080/api/v1/scenarios
curl -s -X POST http://localhost:8080/api/v1/scenarios/01-paragraph/compose -H 'Content-Type: application/json' -d '{}' > dm.json
curl -s -X POST http://localhost:8080/api/v1/scenarios/01-paragraph/render/pdf -H 'Content-Type: application/json' \
  -d '{"customer":{"name":"Пётр Петров"}}' -o result.pdf
curl -s -X POST http://localhost:8080/api/v1/scenarios/01-paragraph/render/docx -H 'Content-Type: application/json' \
  -d '{"customer":{"name":"Пётр Петров"}}' -o result.docx
```

`-d '{}'` is valid and renders the fixture as is. Requests must send `Content-Type: application/json`;
a `POST` opened directly in a browser address bar answers `405` (both endpoints are POST).
The body must be a JSON **object**; a double-encoded body (a JSON string that itself contains the
data object) is unwrapped, so pre-serialized payloads also work. Anything else answers `422` with the
received body echoed back and a hint:
`{"code":"INVALID_DATA","message":"INVALID_DATA: request body must be a JSON object, got string \"string\"; send the data itself, e.g. {\"customer\":{\"name\":\"Иван Иванов\"}}, or {} to use data.json"}`.
Error responses are always JSON, even when the client sends `Accept: text/html`.
Swagger UI pre-fills the body with the documented object example, so "Try it out" works without edits.

Undefined values are reported instead of silently rendering empty text: a missing root name or
data field answers `422` with `{"code":"TEMPLATE_UNDEFINED_VARIABLE","message":"...: data.customer.inn"}`.
Use `{{ data.x | default('') }}` or `{% if data.x is defined %}` to allow an absent value.

## Sequential regression run

```bash
gradle :document-api:runScenarios
```

Outputs: `build/scenario-results/<scenario>/resolved-layout.json`, `document-model.json`, `result.pdf`, `result.docx`; summary at `build/scenario-results/summary.json`. The runner serializes the DM and **reads it back** before invoking both renderers.

Fixtures: `scenarios/<name>/layout.yaml`, optional `data.json`, `meta.json`, `style.json`, `canvas.json`, `assets.json`, plus other YAML resources for include/import.

## Known limitations

- This is an **M0 prototype**, not a full v0.9 implementation. Images, page fields, full styling and native DOCX numbering are not implemented.
- `{{ ... }}` placeholders are resolved in the Jinja lexical scope, including `{% for %}` loop variables and include/import fragments.
- Include/from import uses a limited textual preprocessor and should be tested for indentation and nested/conditional cases. No arbitrary file access: only YAML resources within the selected fixture directory.
- Out-of-range list indexes (`{{ data.items[9] }}`) are not reported as undefined; Jinjava returns empty text without touching the list.
- `{{ ... }}` must stay inside a YAML scalar: double-quoted, single-quoted, plain (the expression is the whole value) or a block scalar (`|`/`>`). Values are escaped for the enclosing style, so `'` is doubled in single quotes, `"`/`\`/newlines are escaped in double quotes, and plain scalars are emitted as JSON (valid YAML, types preserved). A `{{ ... }}` embedded into a longer plain scalar, or a newline inside a single-quoted scalar, fails with `TEMPLATE_SCALAR_STYLE_UNSUPPORTED`.
- PDF fonts are detected at first render from the system font directories (`/usr/share/fonts`, `/usr/local/share/fonts`, `~/.fonts`, `~/.local/share/fonts`, macOS `/Library/Fonts`, `C:/Windows/Fonts`) and embedded into the PDF. Preferred families: Liberation Sans, Arial, DejaVu Sans, Noto Sans. Override the search path with `-Ddocument.pdf.font.dirs=/path1:/path2` and the default family with `-Ddocument.pdf.font.family="DejaVu Sans"`. If no TTF/OTF font is found the renderer fails with `FONT_NOT_FOUND` instead of producing `#` instead of text.
- `gradle :document-api:bootJar` and `gradle :document-api:runScenarios` pass on JDK 21 (12/12 fixtures).
- Run the jar on JDK 21: Apache FOP 2.11 breaks on Java 25 with `Error reading event-model.xml ... FWK005 parse may not be called while parsing` (FOP-3275, fixed only in the unreleased FOP 2.12).

## Расширенная матрица проверки v0.9

Сценарии 01, 04–07, 09–12 теперь используют реальные выражения `{{ }}`, условия, циклы, вложенные циклы, include/import и входные данные. `09-escaping` проверяет кавычки, переносы и YAML-инъекцию в строковых значениях. `11-style-geometry` проверяет canvas, цвет, размер шрифта, выравнивание и интервалы. `12-combined` проверяет include внутри цикла с локальным контекстом.

Для сценариев с `expect.json` Runner проверяет содержимое и число параграфов в Resolved Layout **до** запуска Renderer. Все артефакты сохраняются для диагностики.

### Ограничения

Экранирование учитывает стиль скаляра: `value: "{{ data.name }}"` (double), `value: '{{ data.name }}'` (single), `value: {{ data.name }}` (plain, выражение должно быть всем значением) и `value: |` + `{{ data.name }}` (block). Произвольная генерация YAML через expression и подстановка в структурные поля не поддерживаются. Стиль наследуется не полностью; геометрия ограничена Canvas и интервалами параграфов. DOCX/PDF не гарантируют пиксельное совпадение.

### Portable Markdown и Typst

Выбор исходного формата, настройка рендереров, миграция PostgreSQL и изменения редактора описаны в [TEXT-TEMPLATE-FORMATS.md](TEXT-TEMPLATE-FORMATS.md).
