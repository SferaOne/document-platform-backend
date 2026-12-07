#!/usr/bin/env python3
"""Import valid JSON scenario fixtures as DB templates using the public M8 REST API.

No direct DB credentials required. Idempotent by code: existing templates are skipped.
Invalid/negative scenarios (43-48) are excluded by default because publication rejects them.
"""
import argparse
import base64
import json
import mimetypes
import re
import sys
from pathlib import Path
from urllib import error, request


def api(base, method, endpoint, data=None):
    body = None if data is None else json.dumps(data, ensure_ascii=False).encode('utf-8')
    req = request.Request(base.rstrip('/') + endpoint, data=body, method=method,
                          headers={'Content-Type': 'application/json', 'Accept': 'application/json'})
    try:
        with request.urlopen(req, timeout=45) as resp:
            content = resp.read()
            return json.loads(content) if content else None
    except error.HTTPError as exc:
        detail = exc.read().decode('utf-8', errors='replace')
        raise RuntimeError(f'{method} {endpoint}: HTTP {exc.code}: {detail}') from exc


def json_file(path):
    return json.loads(path.read_text(encoding='utf-8')) if path.is_file() else {}


def fixture_payload(folder):
    payload = {'layout': json_file(folder / 'layout.json')}
    for key in ('canvas', 'style', 'meta', 'assets', 'data'):
        payload[key] = json_file(folder / f'{key}.json')
        if not isinstance(payload[key], dict):
            raise ValueError(f'{folder}/{key}.json must be a JSON object')
    if not isinstance(payload['layout'], dict):
        raise ValueError(f'{folder}/layout.json must be a JSON object')
    resources = {}
    templates = folder / 'templates'
    if templates.is_dir():
        for path in sorted(templates.rglob('*.json')):
            resources[path.relative_to(folder).as_posix()] = json_file(path)
        for path in sorted(templates.rglob('*')):
            if not path.is_file() or path.suffix.lower() not in ('.png', '.jpg', '.jpeg'):
                continue
            raw = path.read_bytes()
            if not 0 < len(raw) <= 10_000_000:
                raise ValueError(f'Invalid picture size: {path}')
            mime = 'image/png' if path.suffix.lower() == '.png' else 'image/jpeg'
            payload['assets'][path.relative_to(folder).as_posix()] = (
                f'data:{mime};base64,' + base64.b64encode(raw).decode('ascii'))
    payload['resources'] = resources
    return payload


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--base-url', default='http://localhost:8080')
    parser.add_argument('--scenarios', type=Path, default=Path('scenarios'))
    parser.add_argument('--include-negative', action='store_true', help='Try to create negative fixtures (expected to fail)')
    parser.add_argument('--no-publish', action='store_true', help='Import only editable drafts')
    parser.add_argument('--dry-run', action='store_true', help='Inspect inputs without requests')
    parser.add_argument('--prefix', default='scenario.')
    args = parser.parse_args()
    if not args.scenarios.is_dir():
        parser.error(f'Scenarios folder not found: {args.scenarios}')
    existing = set()
    if not args.dry_run:
        existing = {item['code'] for item in api(args.base_url, 'GET', '/api/v1/templates')}
    totals = {'created': 0, 'skipped': 0, 'failed': 0}
    for folder in sorted(args.scenarios.iterdir()):
        if not folder.is_dir() or not (folder / 'layout.json').is_file():
            continue
        if not args.include_negative and re.match(r'^(43|44|45|46|47|48)-', folder.name):
            print(f'SKIP negative fixture: {folder.name}')
            totals['skipped'] += 1
            continue
        code = args.prefix + folder.name
        if code in existing:
            print(f'SKIP already exists: {code}')
            totals['skipped'] += 1
            continue
        try:
            payload = fixture_payload(folder)
            if args.dry_run:
                print(f'CHECK {code}: canvas={payload["canvas"]!r}, resources={len(payload["resources"])} assets={len(payload["assets"])}')
                continue
            result = api(args.base_url, 'POST', '/api/v1/templates', {
                'code': code, 'name': folder.name, 'description': f'Imported scenario {folder.name}',
                'payload': payload})
            template_id = result['id']
            if not args.no_publish:
                api(args.base_url, 'POST', f'/api/v1/templates/{template_id}/publish', {
                    'comment': f'Import from scenarios/{folder.name}', 'actor': 'scenario-import',
                    'expectedDraftRevision': 0})
            print(f'OK {code}: id={template_id}' + ('' if args.no_publish else ' published=v1'))
            totals['created'] += 1
        except (OSError, ValueError, RuntimeError) as exc:
            print(f'FAIL {code}: {exc}', file=sys.stderr)
            totals['failed'] += 1
    print(f'Summary: {totals}')
    return 1 if totals['failed'] else 0


if __name__ == '__main__':
    sys.exit(main())
