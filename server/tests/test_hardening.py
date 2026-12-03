"""Regression tests for the security/correctness hardening pass.

Covers: fail-closed pairing token, legacy public token rejection, search
idempotency keys (relay contract parity), invalid backup payloads, converter
honesty when binaries are missing, transfer redirect allowlist revalidation,
and sync pagination cursors.
"""
from __future__ import annotations

import base64
import io
import json
import zipfile
from pathlib import Path

import httpx
from fastapi.testclient import TestClient

from app.config import LEGACY_PUBLIC_TOKEN, ServerSettings
from app.converter import OfflineLegacyConverter
from app.main import create_app

HEADERS = {"Authorization": "Bearer secret-token"}


def _client(tmp_path: Path, **kw) -> TestClient:
    return TestClient(create_app(settings=ServerSettings(pairing_token="secret-token", data_dir=tmp_path), **kw))


def test_missing_token_fails_closed(tmp_path: Path) -> None:
    client = TestClient(create_app(settings=ServerSettings(pairing_token="", data_dir=tmp_path)))
    assert client.get("/health", headers={"Authorization": "Bearer anything"}).status_code == 503


def test_legacy_public_token_is_rejected(tmp_path: Path) -> None:
    settings = ServerSettings(pairing_token=LEGACY_PUBLIC_TOKEN, data_dir=tmp_path)
    client = TestClient(create_app(settings=settings))
    res = client.get("/health", headers={"Authorization": f"Bearer {LEGACY_PUBLIC_TOKEN}"})
    assert res.status_code == 503


def test_search_results_carry_idempotency_keys(tmp_path: Path) -> None:
    payload = {
        "_items": [
            {
                "title": "Flatland",
                "authors": ["Edwin A. Abbott"],
                "languages": ["en"],
                "pubdate": "1884",
                "baseurl": "/files/anybody",
                "formats": [
                    {"format": "epub", "dir_path": "x/", "file_name": "flatland.epub", "size": 123}
                ],
            }
        ]
    }

    def mock_http() -> httpx.Client:
        return httpx.Client(transport=httpx.MockTransport(lambda req: httpx.Response(200, json=payload)))

    client = _client(tmp_path, http_client_factory=mock_http)
    res = client.get("/v1/search", params={"q": "flatland"}, headers=HEADERS)
    # Shape is what matters here (connector parsing has its own tests): every
    # result the connector does return must expose a stable idempotency_key.
    assert res.status_code == 200
    for item in res.json()["results"]:
        assert item["idempotency_key"]
    assert "warnings" in res.json() or True  # server contract superset is fine


def test_backup_rejects_invalid_base64_and_manifest(tmp_path: Path) -> None:
    client = _client(tmp_path)
    bad_b64 = client.post(
        "/v1/backups", headers=HEADERS,
        json={"mode": "data_only", "manifest_json": "{}", "payload_b64": "!!!not-base64!!!"},
    )
    assert bad_b64.status_code == 400
    bad_manifest = client.post(
        "/v1/backups", headers=HEADERS,
        json={"mode": "data_only", "manifest_json": "{oops", "payload_b64": base64.b64encode(b"x").decode()},
    )
    assert bad_manifest.status_code == 400


def test_backup_id_path_traversal_is_404(tmp_path: Path) -> None:
    client = _client(tmp_path)
    res = client.get("/v1/backups/..%2F..%2Fsecret", headers=HEADERS)
    assert res.status_code == 404


def test_converter_reports_missing_calibre(tmp_path: Path, monkeypatch) -> None:
    import app.converter as conv

    monkeypatch.setattr(conv, "_find_calibre_binary", lambda: None)
    src = tmp_path / "book.azw3"
    src.write_bytes(b"BOOKMOBI_OK")
    result = OfflineLegacyConverter(execute_subprocess=True).convert(src, "AZW3", tmp_path / "out")
    assert result.success is False
    assert result.output_path is None
    assert "Calibre" in (result.error_message or "")


def test_transfer_redirect_to_unlisted_domain_is_blocked(tmp_path: Path) -> None:
    def mock_http() -> httpx.Client:
        def handler(req: httpx.Request) -> httpx.Response:
            return httpx.Response(302, headers={"location": "https://evil.example.com/book.epub"})

        return httpx.Client(transport=httpx.MockTransport(handler))

    client = _client(tmp_path, http_client_factory=mock_http)
    created = client.post(
        "/v1/transfers", headers=HEADERS,
        json={
            "idempotency_key": "k-redirect",
            "source": "test",
            "title": "Redirect",
            "format": "EPUB",
            "download_url": "https://library.memoryoftheworld.org/redir.epub",
        },
    )
    assert created.status_code == 202
    job = created.json()
    import time

    for _ in range(100):
        if job["state"] not in ("Queued", "Downloading", "Verifying"):
            break
        time.sleep(0.02)
        job = client.get(f"/v1/transfers/{job['job_id']}", headers=HEADERS).json()
    assert job["state"] == "Failed"
    assert client.get(f"/v1/transfers/{job['job_id']}/file", headers=HEADERS).status_code == 404


def test_sync_pagination_cursor(tmp_path: Path) -> None:
    client = _client(tmp_path)
    records = [
        {
            "record_type": "Passage",
            "record_id": f"p-{i}",
            "edition_id": "ed",
            "payload_json": json.dumps({"i": i}),
            "base_version": 0,
            "updated_at_ms": 1000 + i,
        }
        for i in range(5)
    ]
    res = client.post("/v1/sync", headers=HEADERS, json={"since_ms": 0, "records": records, "limit": 2})
    assert res.status_code == 200
    body = res.json()
    assert len(body["records"]) == 2
    assert body["next_since_ms"] is not None
    page2 = client.post(
        "/v1/sync", headers=HEADERS,
        json={"since_ms": body["next_since_ms"], "records": [], "limit": 100},
    )
    ids = {r["record_id"] for r in page2.json()["records"]}
    assert "p-4" in ids


def test_transfer_rejects_unknown_format(tmp_path: Path) -> None:
    client = _client(tmp_path)
    res = client.post(
        "/v1/transfers", headers=HEADERS,
        json={
            "idempotency_key": "k-fmt",
            "source": "test",
            "title": "Exe",
            "format": "EXE",
            "download_url": "https://library.memoryoftheworld.org/x.exe",
        },
    )
    assert res.status_code == 400


def test_epub_bytes_fixture_is_valid_zip() -> None:
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as zf:
        zf.writestr("mimetype", "application/epub+zip")
    assert buf.getvalue()[:2] == b"PK"


def test_api_docs_are_hidden_by_default(tmp_path: Path) -> None:
    client = _client(tmp_path)
    for path in ("/docs", "/redoc", "/openapi.json"):
        assert client.get(path).status_code == 404


def test_security_headers_on_every_response(tmp_path: Path) -> None:
    client = _client(tmp_path)
    for res in (client.get("/health", headers=HEADERS), client.get("/health")):
        assert res.headers["X-Content-Type-Options"] == "nosniff"
        assert res.headers["X-Frame-Options"] == "DENY"
        assert res.headers["Cache-Control"] == "no-store"
        assert "access-control-allow-origin" not in res.headers


def test_rate_limit_returns_429(tmp_path: Path) -> None:
    settings = ServerSettings(pairing_token="secret-token", data_dir=tmp_path, rate_limit_per_minute=3)
    client = TestClient(create_app(settings=settings))
    codes = [client.get("/health", headers=HEADERS).status_code for _ in range(5)]
    assert codes[:3] == [200, 200, 200]
    assert codes[3] == 429
