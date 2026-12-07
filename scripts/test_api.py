#!/usr/bin/env python3
"""Последовательная проверка API сценариев document-platform-poc.

Для каждого сценария из GET /api/v1/scenarios вызываются POST-методы
resolve, render/pdf, render/docx и compose, результаты сохраняются в файлы:

    <name>.resolved-layout.json
    <name>.pdf
    <name>.docx
    <name>.document-model.json

Примеры:
    python3 scripts/test_api.py
    python3 scripts/test_api.py --base-url http://localhost:8080 --output-dir result
"""

from __future__ import annotations

import argparse
import json
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

DOCX_MEDIA_TYPE = (
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
)

# (суффикс пути, шаблон имени файла, Accept)
REQUESTS = (
    ("/resolve", "{name}.resolved-layout.json", "*/*"),
    ("/render/pdf", "{name}.pdf", "application/pdf"),
    ("/render/docx", "{name}.docx", DOCX_MEDIA_TYPE),
    ("/compose", "{name}.document-model.json", "*/*"),
)


def http_request(
    url: str,
    method: str = "GET",
    accept: str = "*/*",
    body: dict | None = None,
    timeout: float = 60.0,
) -> tuple[int, bytes]:
    """Выполняет запрос и возвращает (статус, тело) без исключений на HTTP-ошибках."""
    headers = {"Accept": accept}
    data = None
    if body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode("utf-8")

    request = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return response.status, response.read()
    except urllib.error.HTTPError as exc:
        return exc.code, exc.read()


def fetch_scenarios(base_url: str, timeout: float) -> list[str]:
    """GET /api/v1/scenarios — список имён сценариев."""
    url = f"{base_url}/api/v1/scenarios"
    status, payload = http_request(url, accept="application/json", timeout=timeout)

    if not 200 <= status < 300:
        raise RuntimeError(f"GET {url} вернул {status}: {payload[:500]!r}")

    try:
        scenarios = json.loads(payload)
    except json.JSONDecodeError as exc:
        raise RuntimeError(f"GET {url} вернул не JSON: {payload[:500]!r}") from exc

    if not isinstance(scenarios, list) or not all(
        isinstance(item, str) for item in scenarios
    ):
        raise RuntimeError(f"GET {url} вернул не массив строк: {scenarios!r}")

    return scenarios


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Прогон всех сценариев через API document-platform-poc."
    )
    parser.add_argument(
        "--base-url",
        default="http://localhost:8080",
        help="Базовый адрес API (по умолчанию: http://localhost:8080)",
    )
    parser.add_argument(
        "--output-dir",
        default="result",
        help="Каталог для сохранения результатов (по умолчанию: result)",
    )
    parser.add_argument(
        "--timeout",
        type=float,
        default=60.0,
        help="Таймаут одного запроса в секундах (по умолчанию: 60)",
    )
    args = parser.parse_args()

    base_url = args.base_url.rstrip("/")
    output_dir = Path(args.output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)

    try:
        scenarios = fetch_scenarios(base_url, args.timeout)
    except (RuntimeError, urllib.error.URLError, TimeoutError) as exc:
        print(f"ОШИБКА: не удалось получить список сценариев: {exc}", file=sys.stderr)
        return 2

    print(f"Сценариев получено: {len(scenarios)}")
    print(f"Каталог результатов: {output_dir.resolve()}")

    failures: list[str] = []
    total_requests = 0

    for name in scenarios:
        print(f"\n[{name}]")
        quoted_name = urllib.parse.quote(name, safe="")

        for suffix, filename_template, accept in REQUESTS:
            url = f"{base_url}/api/v1/scenarios/{quoted_name}{suffix}"
            target = output_dir / filename_template.format(name=name)
            total_requests += 1

            try:
                status, payload = http_request(
                    url,
                    method="POST",
                    accept=accept,
                    body={},
                    timeout=args.timeout,
                )
            except (urllib.error.URLError, TimeoutError) as exc:
                failures.append(f"{name}{suffix}: {exc}")
                print(f"  FAIL {suffix}: {exc}")
                continue

            if 200 <= status < 300:
                target.write_bytes(payload)
                print(f"  OK   {status} {suffix} -> {target} ({len(payload)} байт)")
            else:
                detail = payload[:500].decode("utf-8", errors="replace")
                failures.append(f"{name}{suffix}: HTTP {status} {detail}")
                print(f"  FAIL {status} {suffix}: {detail}")

    print(
        f"\nИтого: сценариев {len(scenarios)}, запросов {total_requests}, "
        f"ошибок {len(failures)}"
    )

    if failures:
        print("\nОшибки:", file=sys.stderr)
        for failure in failures:
            print(f"  - {failure}", file=sys.stderr)
        return 1

    return 0


if __name__ == "__main__":
    sys.exit(main())
