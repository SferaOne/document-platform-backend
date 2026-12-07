# Image placement / editor integration (incremental)

## Existing backend contract

`image.format.placement`: `mode` = `inline` | `overlay` | `floating`; `anchor` = `cell` | `paragraph` | `container` | `page`; `layer` = `front` | `behind`; `wrap` = `none` | `square` | `topBottom`; offsets in millimetres.

**Compatibility limits:** DOCX converts non-inline images to OOXML anchors, with page positioning supported and other anchors approximated to paragraph/column. Alignment values are parsed but not applied; offsets are applied. PDF supports inline and overlay only when anchor is `cell` or `paragraph`, and rejects floating, rotation, and opacity != 1. PDF overlay coordinates are relative to the FO formatting context, not guaranteed equal to DOCX anchor coordinates. Never describe these as equivalent output.

## Multiple images

Use a horizontal `container` with multiple image children (scenario 50). This stays in normal flow and avoids absolute positioning. The editor exposes this through existing container and image Units.

## Next backend milestone

To get genuine portable page/container positioning and behind-text across PDF and DOCX, define coordinate spaces (`page`, `content-area`, `container`) and a compositing layer in the Document Model. Rendering must use resolved page/box geometry; for DOCX this requires anchoring rules, for PDF it requires explicit stacking contexts and layout. Add visual regression for overlapping text/images, page breaks, multi-image layering and table cells before claiming WYSIWYG parity.
