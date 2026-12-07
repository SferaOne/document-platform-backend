# M5–M7: Validation, Style Inspection, Layout Contract

## Delivered in this iteration

- `POST /api/v1/scenarios/{name}/validate` resolves the selected layout, checks structural and style rules and reports `valid`, `issues[]`, `path`, `code`, `severity` without rendering. It does **not** validate the unexpanded JSON AST or guarantee that composition/rendering will succeed.
- `LayoutValidator` detects unknown components, missing paragraph runs, unsupported format/run style keys, invalid primitive types and table widths beyond available canvas width.
- `schema/layout-v1.schema.json` is a **candidate**, intended for offline authoring validation. It is not yet enforced by the service. It does not fully express the heterogeneous table-row AST or complete style applicability.
- Scenarios 37–42 added, including a negative fixture `41-validation/invalid-layout.fixture.json` (not a runnable scenario). Scenarios 37–40 and 42 are rendering samples.

## Source-based style inspection

| Style property | Scope | PDF | DOCX | Notes |
|---|---|---|---|---|
| `align` | paragraph.format | supported | supported | left, center, right, justify |
| `spaceAfterMm` | paragraph.format | supported | supported | Different defaults; set explicitly for parity |
| `pageBreakBefore` | paragraph.format | supported | supported | Pagination engines differ |
| `keepWithNext` | paragraph.format | supported | supported | Renderer-specific interpretation |
| `bold`, `italic` | run.style | supported | supported | Font availability matters |
| `fontFamily`, `fontSizePt`, `color` | run.style | supported | supported | PDF requires installed/registered font |
| `paddingMm`, `borderWidthPt`, `borderColor`, `backgroundColor` | table/cell.format | supported | supported | Cell overrides table |
| `verticalAlign` | cell.format | supported | supported | Value normalization differs; verify visually |
| `direction`, `gapMm` | container.format | partial | supported | PDF layout path requires separate verification |
| `widthMm`, `heightMm`, `rotationDeg` | image.format | partial | partial | Depends on image placement and renderer |
| `underline`, `lineHeight`, `letterSpacing`, `firstLineIndent` | text/paragraph | unsupported | unsupported | Not part of declared contract |
| `borderRadius`, `shadow`, CSS properties | container/table | unsupported | unsupported | Not part of declared contract |

The table above is based on renderer source inspection, **not** a completed rendering comparison. Unsupported means not implemented in the examined renderer paths, not that the underlying library cannot support it.

## M5 remaining
- Validate raw AST before resolving; add precise source-to-resolved node mapping.
- Validate spans and table grid in the endpoint (currently validated by Composition).
- Use structured HTTP error response for invalid documents; current endpoint returns HTTP 200 with `valid=false`.
- Validate strict types and all allowed values, include expansion limits, and invalid JSON fixture as an automated test.

## M6 remaining
- Add missing styling features only after agreeing on a bounded contract.
- Automate PDF/DOCX render comparison against reference forms, fonts and pagination.
- Close differences in container handling, paragraph defaults and image styling.

## M7 remaining
- Decide the final style schema and compatibility policy.
- Wire JSON Schema into API; version Layout independently of DM 0.3.
- Regression gate 1–42, negative tests, and publish a stable Layout 1.0.

## Verification
Static JSON parsing and archive integrity can be checked locally. Java compilation, REST execution, and PDF/DOCX visual tests are **not verified** here. Do not treat this archive as a completed M5–M7 release.
