# Image placement (experimental)

`format.rotationDeg` rotates clockwise around the image center in DOCX. Default: `0`.

`format.placement.mode`: `inline` (default), `overlay`, `floating`.
`anchor`: `cell`, `paragraph`, `container`, `page`; `layer`: `front` or `behind`.
`horizontal.offsetMm`, `vertical.offsetMm` provide signed offsets.
`wrap`: `square`, `topBottom`, `none` for floating DOCX images.

**Known limitations:** PDF/FOP currently rejects floating, rotation, and non-opaque images explicitly rather than silently ignoring them. PDF overlay supports absolute positioning relative to its containing formatting context, not guaranteed identical to Word cell anchoring. DOCX overlay uses anchored DrawingML; alignment keywords and opacity are parsed but not yet applied. `anchor: cell` maps to Word paragraph/column anchoring inside the cell. Verify resulting documents in Word and PDF before production use.

To test rotation in DOCX set `rotationDeg: -15`; for the shared PDF+DOCX scenario the value is `0` until PDF rotation is implemented.
