# M5 — negative validation coverage

The former scenario 41 uses a **valid** `layout.json`; its `invalid-layout.fixture.json` was never loaded by the REST endpoint. The positive response was therefore expected.

This patch adds source AST preflight validation and six intentionally invalid scenario directories (43–48). Invoke `POST /api/v1/scenarios/{name}/validate` with `{}`. All must return `valid: false` and nonempty `issues`.

- 43 unknown style property -> STYLE_UNSUPPORTED
- 44 negative column width -> COLUMN_WIDTH_INVALID
- 45 colSpan greater than grid -> COLSPAN_OVERFLOW / TABLE_GRID_OVERFLOW
- 46 unknown component -> UNKNOWN_COMPONENT_TYPE
- 47 oversized table -> TABLE_OVERFLOW (resolved stage)
- 48 invalid component inside a false branch -> UNKNOWN_COMPONENT_TYPE (source stage)

**Stage semantics:** `source-layout` when source preflight fails; `source+resolved-layout` when preflight passes and the resolved layout is inspected. Validation is still not equivalent to PDF/DOCX rendering.

**Limitations:** Source preflight currently validates static component properties and basic control-node shapes; complete expression type checking, all include targets and document-model geometry remain future work. Do not interpret a positive response as full semantic validation.
