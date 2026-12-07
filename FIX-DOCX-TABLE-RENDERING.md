# DOCX table rendering fix

Reproduced on the supplied invoice-template.docx, resolved-layout.json and invoice-template.json. Compared with the supplied PDF.

Changes:
- Remove the unused initial paragraph when a cell starts with a nested table.
- Finish cells with a minimal terminal paragraph if their last content block is a table, recursively, including tables created by containers. This prevents the surrounding grid being flattened by LibreOffice.
- Remove POI default table borders: visible borders are specified by TableCellWriter; borderWidthPt=0 no longer leaves visible table-level edges.
- Separate adjacent top-level table units with a 1pt paragraph so readers do not merge different grids or mix final-column formatting.
- Set the surviving horizontally merged cell width to the sum of its grid columns.

Validation:
- All backend Java main sources, including YAML engine, compiled using javac --release 21 and cached dependencies.
- 23 JUnit methods from DocxRendererTest, TableGridPlannerTest and ScenarioRepositoryTest executed via the local reflection runner with real JUnit assertions.
- Added regression tests for nested table terminal paragraphs, zero borders and adjacent independent tables, and a merged width assertion.
- Updated one stale horizontal-container test: existing ContainerRenderer serializes homogeneous simple tables into one rendering grid; the former expectation of two nested tables contradicted that implementation.
- Generated the complete invoice from the supplied resolved layout through Composer and DocxRenderer. Used the stamp embedded in the supplied DOCX for offline reproduction. Rendered with bundled LibreOffice via render_docx.py and inspected the single page PNG: nested bank details retain the grid, borderless tables remain borderless, amount-column formatting is retained, no clipping or overlaps.
- Earlier PDF header-only and startup fixes are included. Empty directories are preserved in ZIP.

Limits: full Gradle/Spring/PostgreSQL startup and Microsoft Word rendering were not performed. PDF and DOCX may have font metric/line spacing differences; pixel equality is not claimed.
