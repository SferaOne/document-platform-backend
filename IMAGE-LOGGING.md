# DOCX image diagnostics

Set `DOCUMENT_LOG_LEVEL=DEBUG` (or `--logging.level.io.mioasis.document=DEBUG`) to see image placement dimensions, render stage and scenario request lifecycle. `INFO` logs request lifecycle, and `ERROR` logs complete exception stack traces. `TRACE` additionally logs the generated anchor XML; avoid it on production data.

On failure the API response retains `code` and `message` and adds `errorId`, `rootCause`, `rootMessage`. Server logs contain the full cause chain. Look for `DOCX_IMAGE_RENDER_FAILED stage=...`. The API intentionally does not return the full stack trace.

This is diagnostics only: it does not fix the underlying DrawingML issue.
