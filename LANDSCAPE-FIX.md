# Landscape orientation verification

- Scenario 32: `canvas.json` specifies A4 landscape and 10/15 mm margins.
- `CanvasGeometry.from()` resolves A4 landscape to 297 x 210 mm.
- PDF XSL-FO already emits page-width=297mm and page-height=210mm.
- DOCX renderer now explicitly writes `w:orient="landscape"` (and portrait for portrait documents) alongside `w:w` and `w:h`.
- Scenario 32 metadata renamed from portrait to landscape.

Validation: source inspection and JSON parsing. Runtime build/render not performed: gradle/wrapper/gradle-wrapper.jar is absent in the provided archive. Check generated DOCX `word/document.xml` for `w:pgSz w:w="16838" w:h="11906" w:orient="landscape"` (twips rounding may differ), and generated PDF MediaBox approximately 841.89 x 595.28 pt.
