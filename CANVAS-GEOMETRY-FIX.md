# Canvas geometry normalization

- `CanvasGeometry` in `document-model` is the single source of page geometry.
- `Composer` resolves the canvas and stores `pageWidthMm`, `pageHeightMm` and four margins in the Document Model.
- Both renderers use `CanvasGeometry.from(documentModel.canvas())` to support DM clients that bypass Composer.
- Explicit `canvas.margins.{topMm,bottomMm,leftMm,rightMm}` take precedence over legacy `marginMm`.
- Legacy `marginMm` remains supported as a uniform-margin fallback.
- Defaults: A4 portrait, top/bottom 25.4 mm, left/right 31.75 mm (agreed Word-style baseline).
- Size A3 and Letter, portrait/landscape, and explicit `pageWidthMm` / `pageHeightMm` are supported.
- Invalid geometry fails with `CANVAS_DIMENSIONS_INVALID` instead of silently overflowing the page.
- Scenario 30 explicitly requests 8 mm margins and has a 194 mm table, exactly matching A4 printable content width. This is *not* guaranteed printer-safe: for 10 mm margins, its table must be reduced to 190 mm.

## Verification

Run `./gradlew :document-model:test :document-composition:test :renderer-pdf:test :renderer-docx:test` in an environment with Gradle wrapper distribution available. The supplied source archive lacks `gradle/wrapper/gradle-wrapper.jar`, so build/tests could not run in the preparation environment.
