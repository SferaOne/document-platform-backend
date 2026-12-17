# Image placement (experimental)

`format.rotationDeg` rotates clockwise around the image center in DOCX. Default: `0`.

`format.placement.mode`: `inline` (default), `overlay`, `floating`.
`anchor`: `cell`, `paragraph`, `container`, `page`; `layer`: `front` or `behind`.
`horizontal.offsetMm`, `vertical.offsetMm` provide signed offsets.
`wrap`: `square`, `topBottom`, `none` for floating DOCX images.

The JSON Layout PDF and DOCX renderers preserve overlay offsets, front/behind placement and image order. Page anchors use the dimensions of the sheet containing the anchor. For the other scopes, use the offsets from the flow anchor or the beginning of the cell or container.

Floating images with text wrapping are available in DOCX. For shared PDF/DOCX output, keep rotation at zero and use a PNG with an alpha channel for transparency. See [image layering](IMAGE-Z-ORDER.md) for conversion to PMD and Typst.
