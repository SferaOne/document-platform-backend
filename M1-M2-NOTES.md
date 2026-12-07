# M1 / M2 — изменения к работающему проекту

## M1: диагностика (read-only)

- `ScenarioDiagnostics`: независимый анализ уже построенной Document Model и готового DOCX/PDF.
- `runScenarios` сохраняет `diagnostics.json` в каталог каждого сценария и вкладывает результаты в `summary.json`.
- Метрики: количество блоков по типам, строк и логических ячеек таблиц, объединённых ячеек; размер файлов; количество таблиц, абзацев и изображений в DOCX.
- Опциональная секция `expect.json`: `structure: {table: 1, tableRows: 3, tableCells: 6, mergedCells: 2}`.
- Несовпадение структурных ожиданий маркируется `GAP`, но **не прерывает** генерацию и не влияет на документ или бизнес-логику. Старые проверки `contains`, `excludes`, `paragraphs` сохранены.
- Подсчёт страниц PDF и визуальное сравнение пока не реализованы; для этого нужен надёжный PDF-парсер и отдельная подсистема эталонного сравнения.

## M2: таблицы

- В `Composer` добавлена валидация логической сетки таблицы: `colSpan`, `rowSpan`, `columnWidthsMm`; обнаружение пропусков, пересечений и выхода за границы.
- В PDF (FOP) добавлены `number-columns-spanned`, `number-rows-spanned`, `fo:table-column` и цвет фона ячейки.
- В DOCX (POI) добавлены объединения по горизонтали/вертикали, ширины колонок и цвет фона.
- Добавлен сценарий `27-table-spans` и тесты `TableGridTest`.

### Пример

```yaml
type: table
columnWidthsMm: [40, 40, 40]
rows:
  - cells:
      - colSpan: 3
        format: {backgroundColor: '#DDEEFF'}
        children: [{type: paragraph, content: [{value: 'Общий заголовок'}]}]
  - cells:
      - rowSpan: 2
        children: [{type: paragraph, content: [{value: 'Категория'}]}]
      - children: [{type: paragraph, content: [{value: 'А'}]}]
      - children: [{type: paragraph, content: [{value: '100'}]}]
  - cells:
      - children: [{type: paragraph, content: [{value: 'Б'}]}]
      - children: [{type: paragraph, content: [{value: '200'}]}]
```

## Ограничения

- Компиляция и интеграционный прогон **не выполнены**: Gradle не установлен в текущей среде.
- Стиль границ и padding ячеек пока не параметризованы; текущие значения рендереров сохранены.
- Не реализованы повторение заголовка таблицы на следующей странице, управление разрывами, вложенные блоки в DOCX-ячейках и визуальное сравнение с эталоном.
- Параметры таблицы расширяют контракт; старые таблицы без span продолжают использовать стандартные значения 1.
