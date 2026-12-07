# M4 — Dynamic Layout & Pagination

## Delivered

- 33 conditional-layout: composite conditions, branches, else, optional section.
- 34 dynamic-table: `for` in `rows`, nested `for` in `children`, variable-length lists.
- 35 reusable-fragments: `include` with local `with` bindings (typed path references or literal JSON values).
- 36 multipage-table: 90-row fixture, `headerRows: 1`, row-level `keepTogether: true`.
- LayoutProcessor: include-scoped parameters; missing `for` paths now report `LOOP_PATH_NOT_FOUND`.
- Unit tests for branches, nested loops, parameterized includes and missing paths.

## Renderer contracts (already implemented in baseline)

- PDF: `headerRows` becomes `fo:table-header`; `keepTogether` becomes `keep-together.within-page` on rows.
- DOCX: `headerRows` becomes `w:tblHeader`; `keepTogether` becomes `w:cantSplit` on rows.
- Page breaking is performed by FOP/Word, not composition.

## Limits / acceptance

- JSON AST supports `include` only from local `templates/*.json`; nested includes have depth and expansion limits.
- `test` uses Jinjava; strict missing-variable diagnostics in conditions are not guaranteed.
- Test via REST with scenario 33-36 and compare both PDF and DOCX; verify page count, header repetition and table geometry visually.
- Full Gradle build and integration render were not executed in this environment (Gradle wrapper JAR and system Gradle unavailable).
