# M8 — PostgreSQL Template Management

## Scope

- `document_template`: identity and active version pointer, optimistic metadata revision, soft deletion.
- `document_template_draft`: mutable JSONB payload with independent `revision`.
- `document_template_version`: append-only published snapshots, monotonic version numbers, SHA-256 checksum; trigger prohibits update/delete.
- All publication/activation operations are transactional. Publication serializes per-template using `SELECT … FOR UPDATE`.
- File-backed `/api/v1/scenarios` remains unchanged and independent.
- No named styles, `styleRef`, `basedOn`, inheritance, visual editor, workflow or service split.

## Template payload

`payload` is an object containing `layout` (JSON AST) and optional `resources`, `canvas`, `style`, `meta`, `assets`, `data` objects. All are snapshotted together. `resources` provides embedded included JSON fragments by filename. External file paths and floating includes are unsupported. Images may be passed as data URIs through assets. This is the JSON Layout contract. PMD and Typst payloads use [migration V2 and their own source fields](TEXT-TEMPLATE-FORMATS.md). YAML scenarios still work via the fixture API.

Example payload:

```json
{
  "layout": {
    "type": "section",
    "children": [{"type":"paragraph","content":[{"value":"Hello {{ data.name }}"}]}]
  },
  "canvas": {"size":"A4","orientation":"portrait","margins":{"leftMm":12,"rightMm":12,"topMm":12,"bottomMm":12}},
  "style": {}, "meta": {}, "resources": {}, "assets": {}, "data": {}
}
```

## Boot

```
docker compose -f compose.m8.yaml up -d postgres
DOCUMENT_DB_URL=jdbc:postgresql://localhost:5432/document_platform \
DOCUMENT_DB_USER=document_platform DOCUMENT_DB_PASSWORD=document_platform \
./gradlew :document-api:bootRun
```

Flyway migration V1 is applied at startup. Java 21 and a working Gradle installation/Wrapper distribution are required. Gradle wrapper jar is not bundled in the baseline archive.

## REST contract

| Method | URL | Behavior |
| --- | --- | --- |
| POST | `/api/v1/templates` | Create template + mutable draft. Body: `{code,name,description,payload}` |
| GET | `/api/v1/templates` | List non-deleted template metadata |
| GET | `/api/v1/templates/{id}` | Read metadata + active version pointer |
| PATCH | `/api/v1/templates/{id}` | Metadata `{name,description,expectedRevision}` |
| GET | `/api/v1/templates/{id}/draft` | Mutable payload + revision |
| PUT | `/api/v1/templates/{id}/draft?expectedRevision=N` | Replace draft payload; increments revision |
| POST | `/api/v1/templates/{id}/publish` | `{comment,actor,expectedDraftRevision}` creates immutable numbered version and activates it |
| GET | `/api/v1/templates/{id}/versions` | Publication history |
| GET | `/api/v1/templates/{id}/versions/{number}` | Stored snapshot |
| POST | `/api/v1/templates/{id}/activate/{number}` | Activate a previous snapshot without changing history |
| DELETE | `/api/v1/templates/{id}?expectedRevision=N` | Soft-delete metadata |
| POST | `/api/v1/templates/{id}/validate?version=N` | Resolve and validate active/specified snapshot against request data |
| POST | `/api/v1/templates/{id}/compose?version=N` | DM from active/specified snapshot |
| POST | `/api/v1/templates/{id}/render/pdf?version=N` | Render PDF |
| POST | `/api/v1/templates/{id}/render/docx?version=N` | Render DOCX |

An omitted `version` resolves active version once per request. Explicit version selection yields reproducible template selection. `X-Template-Version` response header on rendering identifies resolved publication number. The render result itself may still depend on supplied data, assets, font configuration and runtime version.

### Example

```
curl -X POST http://localhost:8080/api/v1/templates -H 'Content-Type: application/json' \
 -d '{"code":"sample","name":"Sample","payload":{"layout":{"type":"section","children":[{"type":"paragraph","content":[{"value":"Hello {{ data.name }}"}]}]}}}'
# Take id from response and publish the first draft (revision 0):
curl -X POST http://localhost:8080/api/v1/templates/$ID/publish -H 'Content-Type: application/json' \
 -d '{"comment":"initial","actor":"demo","expectedDraftRevision":0}'
curl -X POST http://localhost:8080/api/v1/templates/$ID/render/pdf -H 'Content-Type: application/json' \
 -d '{"name":"World"}' --output out.pdf
```

## Version invariants

1. Draft saves do not create history entries.
2. Publishing validates source layout and embedded include graph, then inserts a new immutable snapshot and atomically updates the active pointer.
3. Publication number is `max(version_number)+1`, serialized per-template by row lock.
4. Activation does not overwrite snapshots or create a new version; activation is recorded via template `updated_at`, but there is no separate activation history in this iteration.
5. Template metadata and draft have separate optimistic revisions. Stale writes return HTTP 409.
6. DB constraint/trigger protects history against accidental modifications.
7. Includes are embedded in each published payload; no unresolved external references are permitted.

## Known limitations / decisions

- Full JSON Schema and style property resolution from M7 are **not enforced on the storage layer**; structural checks use `SourceLayoutValidator` and include validation. This avoids prematurely freezing the style contract.
- Schema-less JSONB is intentional: valid payload structure is enforced by application and minimal DB JSONB checks.
- Publication doesn't execute dynamic expressions against live data. `/validate` does so with supplied input; source errors are rejected on write/publish.
- Service is embedded in `document-api` as a module/package, not an independent deployable microservice.
- DB-backed templates require a running PostgreSQL; no embedded database fallback.
- `actor` currently comes from request body for demo and is not authenticated audit metadata. Authentication/authorization must be integrated before production use.
- Assets are JSONB data URIs for PoC; object storage is out of scope.
- No automated PostgreSQL integration test was run in this environment; verify migration, transaction and REST integration against a real database.

## Scenario import and Canvas parity (M8 update)

Existing scenario folders have **multiple independent control files**, not just `layout.json`:
`layout.json`, `canvas.json`, `style.json`, `meta.json`, `assets.json`, `data.json`,
and optional `templates/**/*.json` fragments and `templates/pictures/*` images.
Their separation on disk does **not** require merging canvas properties into the layout AST.
In the database these are grouped into a single versioned `payload` JSONB **envelope**:

```json
{
  "layout": {"type":"section","children":[]},
  "canvas": {"size":"A4","orientation":"landscape","margins":{"leftMm":10,"rightMm":10}},
  "style": {}, "meta": {}, "assets": {}, "resources": {}, "data": {}
}
```

`layout-v1.schema.json` describes **only** `payload.layout`; it is **not** a schema
for the entire DB payload. The canvas remains a separate JSON object. The active
snapshot feeds `payload.canvas` into `ScenarioRepository.Scenario.canvas()`, and
`ScenarioPipeline.compose()` passes it to `Composer.compose(..., scenario.canvas(), ...)`.
Consequently page size, orientation and margins come from the **selected stored
version**, not current filesystem state or a global default. Only a missing/empty
canvas falls back to renderer geometry defaults.

`payload.data` now preserves the scenario's `data.json` and is used as default
render data. HTTP request data is merged over it using the same logic as fixture
scenarios. This corrects a parity gap in the first M8 archive.

### Import fixtures using REST API

Start PostgreSQL and `document-api` as described above, then from the project root:

```bash
python3 scripts/import_scenarios.py --dry-run
python3 scripts/import_scenarios.py --base-url http://localhost:8080
```

The script creates and publishes templates for all **valid JSON** fixtures,
using code `scenario.<folder-name>` and immutable version 1. It copies canvas,
layout, style, meta, assets, **data**, JSON include fragments and local image
files (converted to data URIs). As of this archive, 15 valid JSON fixtures
(29–42 and 49) are selected. The six deliberately invalid fixtures 43–48 are
skipped by default: those should remain on disk for negative validation tests.

The import is safe to rerun: an existing template code is skipped (not overwritten).
For draft-only import use `--no-publish`. The optional `--include-negative`
flag attempts the invalid fixtures but publication is expected to reject them;
prefer to leave them as test fixtures.

Example verification (substitute the UUID returned by import):

```bash
curl http://localhost:8080/api/v1/templates/$ID/versions/1
curl -X POST http://localhost:8080/api/v1/templates/$ID/render/pdf \
  -H 'Content-Type: application/json' -d '{}' -o result.pdf
```

The first response includes `payload.canvas`, which should exactly match the
scenario `canvas.json`. PDF/DOCX uses that canvas through Composition.

**Not implemented:** a general admin upload endpoint for bulk importing arbitrary
local/server paths; the importer is a local client script that calls the existing
public REST API. YAML-only scenarios are not migrated by this JSON importer.
