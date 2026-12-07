# M5 validation patch

- Reuse `document-composition.TableGrid.validate` for resolved table occupancy, including `rowSpan`, `colSpan`, overlaps and gaps.
- Check literal spans and inactive `if` branches at source-AST stage.
- Negative JUnit tests assert exact error codes for scenarios 43–48.
- `validate` is a dry run; `compose` and `render` continue to return HTTP 422 for invalid input.
- If API still responds with `checkedStage: resolved-layout`, the server is running an older build; this source returns `source-layout` or `source+resolved-layout`. Rebuild and restart.

Run `gradle :document-api:test` from project root, then verify 43–48 through REST.
