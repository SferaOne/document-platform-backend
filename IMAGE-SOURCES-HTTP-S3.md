# Image sources: HTTP(S), S3, and generated images

The `image.src` field accepts:

1. `data:image/png;base64,...` / `data:image/jpeg;base64,...` (existing behavior).
2. Asset key from the scenario/template `assets` object (existing behavior; keys can now resolve to URL or S3 URI as well).
3. Direct HTTP(S) URL returning PNG or JPEG.
4. S3 URI `s3://bucket/key` via AWS SDK default credentials chain.

GET endpoints generating QR codes, barcodes, stamps, etc., are ordinary HTTP image URLs; they must return PNG or JPEG bytes directly. An HTML page, a redirect, a JSON body, or SVG are not accepted. Both PDF and DOCX renderers receive a self-contained base64 data URI, with no network access during rendering. Image URLs are fetched during Composition, including `/scenarios`, `/templates` and `/editor` preview; `resolve` and `validate` do not download images.

## Configuration (environment variables on the Java process)

| Variable | Example | Purpose |
| --- | --- | --- |
| `DOCUMENT_IMAGE_ALLOWED_HOSTS` | `172.20.0.1,images.example.org` | Explicit allowlist; default empty (deny HTTP) |
| `DOCUMENT_IMAGE_ALLOW_PRIVATE_NETWORK` | `true` | Permit private, loopback and link-local IPs **only if the hostname is also on the allowlist**; default false |
| `DOCUMENT_IMAGE_S3_ALLOWED_BUCKETS` | `document-images,company-assets` | Explicit S3 bucket allowlist; default empty |
| `DOCUMENT_IMAGE_S3_REGION` | `eu-west-1` | AWS/S3 region (default `us-east-1`) |
| `DOCUMENT_IMAGE_S3_ENDPOINT` | `http://minio:9000` | Optional custom S3-compatible endpoint; omit for AWS S3 |

S3 authentication: AWS environment variables, profile or instance role via `DefaultCredentialsProvider`. For an S3-compatible endpoint, its location and credentials must be configured by the deployer; do not expose unrestricted endpoint override via document payload.

### Example for your stamp URL

```bash
export DOCUMENT_IMAGE_ALLOWED_HOSTS=172.20.0.1
export DOCUMENT_IMAGE_ALLOW_PRIVATE_NETWORK=true
# restart the Java server after changing environment variables
```

In Layout AST:

```json
{"type":"image", "src":"http://172.20.0.1:5085/uploads/stamp.png", "format":{"widthMm":30,"heightMm":15}}
```

For QR generation:

```json
{"type":"image", "src":"https://qr.example.org/qr?text={{ policy.number }}", "format":{"widthMm":25,"heightMm":25}}
```

For S3:

```json
{"type":"image", "src":"s3://document-images/stamps/stamp.png", "format":{"widthMm":30,"heightMm":15}}
```

The layout-processing stage must interpolate the URL before image source resolution; use the existing Jinja expression support. URL-encode dynamic query values as appropriate (Jinja filters depend on your chosen engine configuration).

## Security and limitations

* Source fetching uses GET only, with 4s connection timeout and 15s request timeout.
* HTTP redirects are rejected. HTTP host and S3 bucket allowlists are mandatory.
* Private network access requires additional explicit opt-in; never set it globally for public untrusted templates.
* HTTP host DNS addresses are checked before connecting, but the Java HTTP client resolves the hostname again during the actual request. In untrusted multi-tenant environments, enforce outbound restrictions and DNS pinning at network/proxy layer as well (to defend against DNS rebinding).
* A response larger than 10MB is rejected; no cookies or user-supplied authorization headers are forwarded.
* Only PNG/JPEG are supported by current document renderers; SVG, GIF, WEBP and PDF are out of scope.
* This version fetches the image afresh on each Composition. For long-term reproducibility, a future publication step should snapshot external assets into the immutable template version (content hash and bytes), or use immutable versioned object keys. External services may change over time.
* When S3 object access or HTTP fetch fails, rendering returns a `422` error and a stable `IMAGE_*` code. Check connectivity from the **Java server host/container**, not only the browser.
