# Table width & alignment (V3.3.2 integration)

- The physical width of a table remains the sum of `columnWidthsMm`. No new width-mode field is persisted.
- The visual editor can adjust the total width, retaining column proportions, or fill the currently available width by rewriting numeric `columnWidthsMm`.
- `format.align` for a `table` can be `left` (default), `center`, or `right`. This was added to the JSON Schema and validators.
- DOCX sets `w:jc` on the table property. PDF uses an XSL-FO `start-indent` computed from the content region (it needs a real FOP rendering regression test).
- Explicit parent container widths, advanced nested table alignments and cross-row rowSpan preview have fidelity limitations. For authoritative output, compare the generated PDF and DOCX.
- Scenario 51 covers left, right, center and full-width tables. It must be validated and rendered with the updated Document API.
- Old documents with no `format.align` preserve left alignment.

**Validation status:** JSON syntax/schema and JS test suite can be checked locally; Gradle, actual PDF/DOCX rendering and browser snapshots require a Java toolchain and dependencies.
