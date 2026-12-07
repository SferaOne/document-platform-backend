# Scenario 20: table geometry and image support

- Fixed DOCX table layout (`w:tblLayout=fixed`), exact `w:tblW`, `w:tblGrid`, and `w:tcW` from `columnWidthsMm`.
- Horizontal containers are layout-only, can contain arbitrary supported blocks, and use fixed width.
- PDF tables with explicit column widths use their actual summed width rather than 100%.
- `image` unit is supported in PDF/DOCX including inside tables and horizontal containers.

## Image contract

```yaml
type: image
src: "data:image/png;base64,iVBORw0KGgo..."
format:
  widthMm: 170
  heightMm: 18
```

The external GET/POST service is an **upstream image provider**. Its response must be resolved to a PNG/JPEG data URI **before** calling `/compose` or `/render`. Renderers do not make arbitrary outbound requests; this avoids SSRF, unstable results and secrets in templates. API-side GET/POST adapter is not yet implemented.

## Verification status

Static changes only. Java compilation, runtime PDF/DOCX rendering and visual comparison against the original are **not** verified in this environment. Pagination is intentionally unchanged. The source document has sensitive personal details; do not commit it into the repository.
