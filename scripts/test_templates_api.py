#!/usr/bin/env python3
"""Regression smoke test for published PostgreSQL templates in Document Platform.

GET /api/v1/templates, then POST validate, resolve, render/pdf and render/docx
for each selected template. Results and an execution summary are written to disk.

Examples:
  python3 scripts/test_templates_api.py
  python3 scripts/test_templates_api.py --output-dir result-db --timeout 120
  python3 scripts/test_templates_api.py --version 1 --code scenario.32-landscape-table
  python3 scripts/test_templates_api.py --data-file request-data.json
"""
from __future__ import annotations

import argparse
import json
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

DOCX_MEDIA_TYPE = 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
REQUESTS = (
    ('validate', '/validate', '.validate.json', 'application/json'),
    ('resolve', '/resolve', '.resolved-layout.json', 'application/json'),
    ('render/pdf', '/render/pdf', '.pdf', 'application/pdf'),
    ('render/docx', '/render/docx', '.docx', DOCX_MEDIA_TYPE),
)


def http_request(url: str, *, method: str = 'GET', accept: str = 'application/json',
                 body: dict[str, Any] | None = None, timeout: float = 60.0) -> tuple[int, bytes, dict[str, str]]:
    headers = {'Accept': accept}
    data = None
    if body is not None:
        headers['Content-Type'] = 'application/json'
        data = json.dumps(body, ensure_ascii=False).encode('utf-8')
    req = urllib.request.Request(url, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as response:
            return response.status, response.read(), dict(response.headers.items())
    except urllib.error.HTTPError as error:
        return error.code, error.read(), dict(error.headers.items())


def fetch_templates(base_url: str, timeout: float) -> list[dict[str, Any]]:
    url = f'{base_url}/api/v1/templates'
    status, content, _ = http_request(url, timeout=timeout)
    if not 200 <= status < 300:
        raise RuntimeError(f'GET {url}: HTTP {status}: {content[:500].decode("utf-8", errors="replace")}')
    try:
        result = json.loads(content)
    except (ValueError, UnicodeDecodeError) as error:
        raise RuntimeError('GET /api/v1/templates returned invalid JSON') from error
    if not isinstance(result, list) or any(not isinstance(t, dict) or not t.get('id') or not t.get('code') for t in result):
        raise RuntimeError('GET /api/v1/templates must return an array of {id, code, ...} objects')
    return result


def safe_name(value: str) -> str:
    return re.sub(r'[^A-Za-z0-9_.-]+', '_', value).strip('._')[:120] or 'template'


def load_body(path: str | None) -> dict[str, Any]:
    if path is None:
        return {}
    value = json.loads(Path(path).read_text(encoding='utf-8'))
    if not isinstance(value, dict):
        raise ValueError('--data-file must contain a JSON object')
    return value


def save_result(target: Path, content: bytes, is_json: bool) -> None:
    if is_json:
        # Validate JSON prior to saving: ensures an HTML error page cannot count as success.
        value = json.loads(content)
        target.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    else:
        target.write_bytes(content)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description='Validate, resolve and render all published DB templates.')
    parser.add_argument('--base-url', default='http://localhost:8080')
    parser.add_argument('--output-dir', default='result-db')
    parser.add_argument('--timeout', type=float, default=60.0)
    parser.add_argument('--version', type=int, help='Explicit published version for every selected template; default: active')
    parser.add_argument('--code', action='append', help='Run only matching template code(s), repeatable')
    parser.add_argument('--data-file', help='JSON object sent to each POST, default: {} (stored data defaults)')
    args = parser.parse_args(argv)
    if args.version is not None and args.version < 1:
        parser.error('--version must be >= 1')
    if args.timeout <= 0:
        parser.error('--timeout must be positive')

    try:
        body = load_body(args.data_file)
        templates = fetch_templates(args.base_url.rstrip('/'), args.timeout)
    except (OSError, ValueError, RuntimeError, urllib.error.URLError) as error:
        print(f'ERROR: {error}', file=sys.stderr)
        return 2

    selected = [t for t in templates if not args.code or t['code'] in args.code]
    output = Path(args.output_dir)
    output.mkdir(parents=True, exist_ok=True)
    print(f'Templates in DB: {len(templates)}; selected: {len(selected)}; output: {output.resolve()}')
    failures: list[str] = []
    results: list[dict[str, Any]] = []
    completed = 0
    base = args.base_url.rstrip('/')

    for template in selected:
        code = str(template['code'])
        template_id = str(template['id'])
        has_active = template.get('activeVersionId') is not None
        row: dict[str, Any] = {'id': template_id, 'code': code, 'activeVersionId': template.get('activeVersionId'), 'requests': {}}
        results.append(row)
        if not has_active and args.version is None:
            row['status'] = 'skipped-no-published-version'
            print(f'\nSKIP {code}: template has no active published version')
            continue

        folder = output / f'{safe_name(code)}--{safe_name(template_id)}'
        folder.mkdir(parents=True, exist_ok=True)
        query = ('?version=' + str(args.version)) if args.version is not None else ''
        endpoint = f'{base}/api/v1/templates/{urllib.parse.quote(template_id, safe="")}'
        print(f'\n[{code}] {template_id}' + (f' v{args.version}' if args.version else ' active'))
        row['status'] = 'ok'
        for action, suffix, ext, accept in REQUESTS:
            target = folder / ('template' + ext)
            url = endpoint + suffix + query
            record: dict[str, Any] = {'path': str(target), 'status': None}
            row['requests'][action] = record
            try:
                status, content, headers = http_request(url, method='POST', accept=accept, body=body, timeout=args.timeout)
                record['status'] = status
                if not 200 <= status < 300:
                    raise RuntimeError(f'HTTP {status}: {content[:700].decode("utf-8", errors="replace")}')
                if action == 'render/pdf' and not content.startswith(b'%PDF-'):
                    raise RuntimeError('HTTP success but response is not a PDF')
                if action == 'render/docx' and not content.startswith(b'PK'):
                    raise RuntimeError('HTTP success but response is not a DOCX ZIP')
                save_result(target, content, is_json=action in ('validate', 'resolve'))
                if action == 'validate':
                    validation = json.loads(content)
                    if not isinstance(validation, dict) or validation.get('valid') is not True or validation.get('issues'):
                        raise RuntimeError(f'Validation reported errors: {json.dumps(validation, ensure_ascii=False)[:700]}')
                record['bytes'] = len(content)
                if 'X-Template-Version' in headers:
                    record['version'] = headers['X-Template-Version']
                completed += 1
                print(f'  OK   {action:12} {status} -> {target} ({len(content)} bytes)')
            except (OSError, RuntimeError, ValueError, urllib.error.URLError, TimeoutError) as error:
                row['status'] = 'failed'
                record['error'] = str(error)
                failure = f'{code}/{action}: {error}'
                failures.append(failure)
                print(f'  FAIL {action:12} {failure}', file=sys.stderr)

    report = {
        'timestamp': datetime.now(timezone.utc).isoformat(),
        'baseUrl': base,
        'requestedVersion': args.version,
        'templatesFound': len(templates),
        'templatesSelected': len(selected),
        'templatesSkipped': sum(r['status'] == 'skipped-no-published-version' for r in results),
        'successfulRequests': completed,
        'failedRequests': len(failures),
        'failures': failures,
        'results': results,
    }
    (output / 'summary.json').write_text(json.dumps(report, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    print(f'\nDone: successful requests={completed}, failures={len(failures)}; report={output / "summary.json"}')
    return 1 if failures else 0


if __name__ == '__main__':
    sys.exit(main())
