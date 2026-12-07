# M9 — Visual Editor MVP (Nuxt 3)

## Scope

`visual-editor/` — отдельный frontend-проект на Nuxt 3 / Vue 3, встроенный в архив Document Platform. Java-сервис и PostgreSQL остаются самостоятельными; браузер работает через одноимённый Nuxt server proxy, чтобы не требовать настройки CORS на backend.

### Реализовано

- Получение списка шаблонов `GET /api/v1/templates` с активной версией.
- Создание шаблона с пустым `section` и самостоятельным `canvas`.
- Загрузка `GET /templates/{id}/draft` и optimistic locking при `PUT /templates/{id}/draft?expectedRevision=...`.
- Дерево JSON Layout AST с выбором и перестановкой узлов (кнопками), добавлением и удалением; общие свойства JSON доступно редактировать на каждом узле без потери неизвестных полей.
- Графическое редактирование первого run абзаца, базовых стилей, контейнера, циклов, таблиц; продвинутые структуры `if`, `for`, таблицы со spans и вложенные узлы доступны через JSON инспектор.
- Настройки Canvas (размер, ориентация, поля), отдельные JSON-редакторы `data`, `resources`, `meta`, `style`, `assets`.
- `POST /api/v1/editor/validate`, `resolve` и `render/pdf|docx` для preview текущего **несохранённого** payload; публикация не требуется.
- PDF iframe предпросмотр в браузере, DOCX скачивается.
- Просмотр исторических публикаций, сохранение черновика, публикация отдельным действием; просмотр опубликованной версии только для чтения.

### Границы MVP

- Схематичный page canvas **не является WYSIWYG** и не воспроизводит точные переносы, шрифты, table spans, динамические `if/for` или пагинацию. Авторитетен PDF, сформированный backend-рендерером.
- Нет drag-and-drop, многопользовательского presence, rich-text редактирования нескольких runs, истории изменений черновика, inline-редактирования таблиц/ячеек и общего resolver именованных стилей.
- Для произвольных AST-структур предусмотрен JSON-инспектор узла.
- Сохранение не создаёт версию; она создаётся только при Publish. При конфликте ревизии приходит HTTP 409; интерфейс не перезаписывает чужие изменения автоматически.
- Нет клиентского доступа к БД. Изображения и includes используют ресурсы из payload в соответствии с M8.
- MVP не вводит дополнительных полей AST и не меняет семантику Layout Model.

## Запуск

Сначала запустить существующий Document Platform backend с PostgreSQL на `localhost:8080` и применённой Flyway-миграцией.

```bash
cd visual-editor
npm install
DOCUMENT_API_URL=http://localhost:8080 npm run dev
```

Открыть `http://localhost:3000`. Для проверки чистых AST-операций:

```bash
npm test
```

`DOCUMENT_API_URL` — **серверная** настройка Nuxt, не попадает в клиентский JavaScript. Proxy: `/api/backend/<path>` → `${DOCUMENT_API_URL}/api/v1/<path>`.

## Новый stateless preview API

В `document-api` добавлен `EditorPreviewController`:

```http
POST /api/v1/editor/validate
POST /api/v1/editor/resolve
POST /api/v1/editor/render/pdf
POST /api/v1/editor/render/docx
Content-Type: application/json
```

Тело запроса:

```json
{
  "payload": {
    "layout": {"type":"section","children":[]},
    "canvas": {"size":"A4","orientation":"portrait","margins":{"topMm":15,"bottomMm":15,"leftMm":15,"rightMm":15}},
    "data":{}, "style":{}, "meta":{}, "resources":{}, "assets":{}
  },
  "data": {}
}
```

Запрос **не изменяет** черновик или опубликованные версии. Он пропускает payload через существующие `TemplateService.validatePayload`, `SourceLayoutValidator`, `LayoutValidator` и `ScenarioPipeline` (нормализация входа, resolve, compose, PDF/DOCX). Это обеспечивает единую семантику с M8 API.

## Smoke test

1. Импортировать M8-сценарии (если отсутствуют), открыть редактор и выбрать шаблон.
2. Изменить текст, Canvas и сформировать PDF без сохранения: PDF должен отражать изменения, версия в PostgreSQL должна остаться прежней.
3. `Validate` должен возвращать `valid: true` для корректных данных; после ручного введения некорректного AST в инспекторе — диагностировать ошибку.
4. Сохранить черновик, перезагрузить страницу; проверить сохранённый payload.
5. Опубликовать vN, просмотреть её и убедиться, что она не редактируется.
6. Открыть черновик, внести новое изменение, не публикуя; повторное открытие vN должно показывать исходное содержимое.
7. Конкурентное сохранение старой `revision` должно завершиться HTTP 409 без перезаписи.

## Результаты доступных проверок

- `node --test`: 4 теста операций над JSON Layout и Canvas прошли.
- Nuxt production build и Java integration test c PostgreSQL не выполнялись (нужны установленные npm dependencies, Java/Gradle и рабочая БД).
