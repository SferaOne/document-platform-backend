# Table width contract — V3.3.3

`columnWidthsMm` is optional for tables. When omitted, the renderer infers the column count from the resolved rows and distributes the available width evenly. The renderer computes effective widths **at generation time**, allowing a template to follow changed Canvas margins or container width.

`format.widthMode`: `fixed` or `fill`. An existing table with explicit widths and no `widthMode` is `fixed` (backward compatibility). A table without explicit widths defaults to `fill`. `fill` uses all available width, not a one-time scaling of the saved array.

`format.fillStrategy` in `fill`: `proportional` by default, or `last` to preserve all columns except the final one. A nonpositive last column is rejected.

Both XSL-FO PDF and POI DOCX now resolve widths through `document-model/TableColumnSizing` and apply them to the output grid. PDF table-cell rendering and DOCX table-cell rendering pass the cell's resolved width to nested content; vertical and horizontal containers propagate available width.

Example for a printable width of 180 mm:

```json
{
  "type": "table",
  "columnWidthsMm": [30,30,30],
  "format": {"widthMode":"fill", "fillStrategy":"proportional", "align":"center"},
  "rows": [{"cells":[{},{},{}]}]
}
```

The effective widths are 60/60/60 mm. Setting `fillStrategy` to `last` changes them to 30/30/120 mm. Removing `columnWidthsMm` yields three equal columns automatically. Existing `[30,30,30]` without widthMode remains 30/30/30 mm, and align remains meaningful only for fixed-width tables smaller than the available area.

Fixture: `scenarios/52-table-fill-columns`. Unit tests in `document-model` and `document-api` cover fill, legacy fixed, and invalid last-column sizing.

**Known limitation**: `Container.format.heightMm` is recognized by validation and displayed by the editor as a minimum visual height, but PDF/DOCX minimum-height support is not yet equivalent. Do not rely on it for precise paginated output.

The Gradle wrapper JAR/properties were restored from an earlier project archive. Running Gradle in this environment is blocked by lack of network access to its distribution. Actual Java integration tests and reference output comparison remain necessary.
