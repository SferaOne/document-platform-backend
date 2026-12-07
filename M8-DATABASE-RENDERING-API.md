# M8 — Rendering from PostgreSQL, additive REST API

## Principle

Both input sources call the **same** `ScenarioPipeline` (`resolve → compose → render PDF/DOCX`).

- File-based scenarios: `/api/v1/scenarios/{name}/...` — preserved unchanged.
- PostgreSQL templates: `/api/v1/templates/{id}/...` — published snapshots; **drafts are not used for production rendering**.

TemplateService reads either the currently active version or an explicit `?version=N`, then constructs the existing `ScenarioRepository.Scenario` with the version's `layout`, `canvas`, `data`, `style`, `meta`, `assets`, and `resources`. In particular, `canvas` comes from the **selected database version**, not the filesystem or a global configuration. At each operation the version is resolved exactly once.

## Endpoint parity

| Operation | File source | PostgreSQL source |
|---|---|---|
| Source | `GET /api/v1/scenarios` | `GET /api/v1/templates` |
| Validate | `POST /api/v1/scenarios/{name}/validate` | `POST /api/v1/templates/{id}/validate?version=N` |
| Inspect styles | `POST /api/v1/scenarios/{name}/inspect-styles` | `POST /api/v1/templates/{id}/inspect-styles?version=N` |
| Resolve layout | `POST /api/v1/scenarios/{name}/resolve` | `POST /api/v1/templates/{id}/resolve?version=N` |
| Compose DM | `POST /api/v1/scenarios/{name}/compose` | `POST /api/v1/templates/{id}/compose?version=N` |
| Generate PDF | `POST /api/v1/scenarios/{name}/render/pdf` | `POST /api/v1/templates/{id}/render/pdf?version=N` |
| Generate DOCX | `POST /api/v1/scenarios/{name}/render/docx` | `POST /api/v1/templates/{id}/render/docx?version=N` |

`?version=` is **optional** everywhere on the PostgreSQL branch: if omitted, the currently active published version is selected. Explicit version numbers refer to immutable stored snapshots even after activation changes.

## Request body

JSON object with business data, e.g. `{ "customer": { "name": "Ivan" } }`. An empty `{}` uses the snapshot's default `data` (formerly `data.json`). Request keys recursively override the stored defaults. Data is never persisted during rendering.

## Example

```bash
TEMPLATE_ID='<uuid-returned-by-POST-templates>'
curl -X POST "http://localhost:8080/api/v1/templates/$TEMPLATE_ID/validate" \
  -H 'Content-Type: application/json' -d '{}'
curl -X POST "http://localhost:8080/api/v1/templates/$TEMPLATE_ID/resolve?version=1" \
  -H 'Content-Type: application/json' -d '{}'
curl -X POST "http://localhost:8080/api/v1/templates/$TEMPLATE_ID/render/pdf" \
  -H 'Content-Type: application/json' -d '{"customer":{"name":"Ivan"}}' -o document.pdf
curl -X POST "http://localhost:8080/api/v1/templates/$TEMPLATE_ID/render/docx?version=1" \
  -H 'Content-Type: application/json' -d '{}' -o document.docx
```

Response content types: `application/pdf` and `application/vnd.openxmlformats-officedocument.wordprocessingml.document`. Rendering responds with `Content-Disposition` and `X-Template-Id`, `X-Template-Version`, `X-Template-Version-Id` to show the exact snapshot used.

## Scope and limitations

The API does not automatically call `/validate` before each render: it executes the normal pipeline, which may reject invalid content. The `validate` operation performs both source AST and resolved-layout checks and reports `checkedStage`. Repository read tests and real HTTP/DB integration tests remain necessary in the target runtime. No DB migration is required for these routes; no changes to the layout contract or style inheritance are introduced.
