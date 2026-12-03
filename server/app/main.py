from __future__ import annotations

import base64
import binascii
import hashlib
import json
import re
import threading
import time
import uuid
from pathlib import Path
from typing import Any, Literal
from urllib.parse import urlparse

import httpx
from fastapi import Depends, FastAPI, Header, HTTPException, Query, Request, status
from fastapi.responses import FileResponse, JSONResponse
from pydantic import BaseModel, Field

from app.ai_client import OllamaClient
from app.auth import verify_pairing_token
from app.config import ServerSettings
from app.converter import OfflineLegacyConverter
from app.db import ServerDatabase
from spike.provider import (
    EditionCandidate,
    MemoryOfTheWorldConnector,
    OceanOfPdfConnector,
    query_variants,
    score_candidate,
    validate_magic_bytes_and_container,
)
from spike.slum_status import fetch_slum_status


#: Hard cap for a single downloaded book / backup payload (bytes).
MAX_DOWNLOAD_BYTES = 512 * 1024 * 1024
MAX_BACKUP_BYTES = 100 * 1024 * 1024
MAX_REDIRECTS = 5
#: Upper bound on corrected-query retries per search; each retry hits every connector.
MAX_SEARCH_CORRECTIONS = 3
SECURITY_HEADERS = {
    "X-Content-Type-Options": "nosniff",
    "X-Frame-Options": "DENY",
    "Referrer-Policy": "no-referrer",
    "Cache-Control": "no-store",
    "Content-Security-Policy": "default-src 'none'; frame-ancestors 'none'",
    "Cross-Origin-Resource-Policy": "same-origin",
}
ALLOWED_TRANSFER_FORMATS = {
    "EPUB", "PDF", "MOBI", "AZW", "AZW3", "KF8", "TXT", "HTML", "HTM", "CBZ", "CBR", "DOC", "DOCX",
}


class TransferCreateRequest(BaseModel):
    idempotency_key: str = Field(min_length=1, max_length=200)
    source: str = Field(min_length=1, max_length=200)
    title: str = Field(min_length=1, max_length=500)
    authors: list[str] = Field(default_factory=list, max_length=50)
    language: str = Field(default="", max_length=32)
    year: str = Field(default="", max_length=16)
    format: str = Field(min_length=1, max_length=16)
    download_url: str = Field(min_length=1, max_length=4096)


class TransferJobResponse(BaseModel):
    job_id: str
    idempotency_key: str
    source: str
    title: str
    authors: list[str]
    language: str
    year: str
    format: str
    state: str
    progress_percent: int
    error_message: str | None = None
    browser_url: str | None = None
    file_sha256: str | None = None
    byte_size: int | None = None
    created_at_ms: int
    updated_at_ms: int


class SyncRecordIn(BaseModel):
    record_type: str
    record_id: str
    edition_id: str = ""
    payload_json: str
    base_version: int = 0
    updated_at_ms: int
    deleted_at_ms: int | None = None


class SyncRequest(BaseModel):
    since_ms: int = 0
    records: list[SyncRecordIn] = Field(default_factory=list, max_length=1000)
    #: Page size for returned server records; response carries next_since_ms.
    limit: int = Field(default=500, ge=1, le=1000)


class BackupCreateRequest(BaseModel):
    mode: Literal["data_only", "full"]
    manifest_json: str
    payload_b64: str


class AiPassageRequest(BaseModel):
    passage_text: str
    book_title: str = ""
    target_language: str = "en"


def _now_ms() -> int:
    return int(time.time() * 1000)


def _dir_size_bytes(path: Path) -> int:
    if not path.exists():
        return 0
    return sum(p.stat().st_size for p in path.rglob("*") if p.is_file())


class _RateLimiter:
    """Fixed one-minute window per client key; thread-safe and memory-bounded."""

    def __init__(self, per_minute: int) -> None:
        self.per_minute = per_minute
        self._lock = threading.Lock()
        self._hits: dict[str, tuple[int, int]] = {}

    def allow(self, key: str) -> tuple[bool, int]:
        if self.per_minute <= 0:
            return True, 0
        window = int(time.time() // 60)
        with self._lock:
            if len(self._hits) > 10_000:
                self._hits = {k: v for k, v in self._hits.items() if v[0] == window}
            start, count = self._hits.get(key, (window, 0))
            if start != window:
                start, count = window, 0
            count += 1
            self._hits[key] = (start, count)
            retry_after = 60 - int(time.time() % 60)
            return count <= self.per_minute, retry_after


def create_app(
    settings: ServerSettings | None = None,
    http_client_factory: Any | None = None,
) -> FastAPI:
    cfg = settings or ServerSettings()
    cfg.books_dir.mkdir(parents=True, exist_ok=True)
    cfg.backups_dir.mkdir(parents=True, exist_ok=True)
    cfg.converted_dir.mkdir(parents=True, exist_ok=True)

    db = ServerDatabase(cfg.db_path)
    db.recover_interrupted_transfers()

    app = FastAPI(
        title="ZeusReader Private Server",
        version=cfg.api_version,
        docs_url="/docs" if cfg.expose_docs else None,
        redoc_url="/redoc" if cfg.expose_docs else None,
        openapi_url="/openapi.json" if cfg.expose_docs else None,
    )
    limiter = _RateLimiter(cfg.rate_limit_per_minute)
    transfer_slots = threading.BoundedSemaphore(max(1, cfg.max_concurrent_transfers))

    @app.middleware("http")
    async def _guard(request: Request, call_next: Any) -> Any:
        client_key = request.client.host if request.client else "unknown"
        allowed, retry_after = limiter.allow(client_key)
        if not allowed:
            response = JSONResponse(
                {"detail": "Too many requests, slow down."},
                status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                headers={"Retry-After": str(retry_after)},
            )
        else:
            response = await call_next(request)
        for name, value in SECURITY_HEADERS.items():
            response.headers.setdefault(name, value)
        return response

    def require_token(
        authorization: str | None = Header(default=None),
        x_zeus_token: str | None = Header(default=None),
    ) -> str:
        return verify_pairing_token(cfg, authorization=authorization, x_zeus_token=x_zeus_token)

    def _row_to_job(row: Any) -> TransferJobResponse:
        return TransferJobResponse(
            job_id=row["job_id"],
            idempotency_key=row["idempotency_key"],
            source=row["source"],
            title=row["title"],
            authors=json.loads(row["authors_json"]),
            language=row["language"],
            year=row["year"],
            format=row["format"],
            state=row["state"],
            progress_percent=row["progress_percent"],
            error_message=row["error_message"],
            browser_url=row["browser_url"],
            file_sha256=row["file_sha256"],
            byte_size=row["byte_size"],
            created_at_ms=row["created_at_ms"],
            updated_at_ms=row["updated_at_ms"],
        )

    _health_cache: dict[str, Any] = {"at": 0.0, "used": 0}

    @app.get("/health")
    def health(_: str = Depends(require_token)) -> dict[str, Any]:
        # Walking the whole data dir on every health check is needlessly expensive
        # on large libraries; cache the size for a minute.
        if time.time() - float(_health_cache["at"]) > 60:
            _health_cache["used"] = _dir_size_bytes(cfg.data_dir)
            _health_cache["at"] = time.time()
        return {
            "status": "ok",
            "api_version": cfg.api_version,
            "min_supported_client_api": cfg.min_supported_client_api,
            "ai_enabled": cfg.ai_enabled,
            "storage_used_bytes": _health_cache["used"],
            "storage_quota_bytes": cfg.storage_quota_bytes,
        }

    @app.get("/v1/slum/status")
    def slum_status(_: str = Depends(require_token)) -> dict[str, Any]:
        cache_path = cfg.data_dir / "slum_cache.json"
        if http_client_factory is not None:
            with http_client_factory() as client:
                snap = fetch_slum_status(cache_path=cache_path, client=client)
        else:
            snap = fetch_slum_status(cache_path=cache_path)
        return {
            "fetched_at_utc": snap.fetched_at_utc,
            "stale": snap.stale,
            "providers": [
                {
                    "name": p.name,
                    "overall_status": p.overall_status,
                    "domains": [
                        {"host": d.host, "url": d.url, "role": d.role, "health": d.health}
                        for d in p.domains
                    ],
                }
                for p in snap.providers
            ],
        }

    @app.get("/v1/search")
    def search_books(
        q: str = Query(min_length=1, max_length=300),
        author: str = Query(default="", max_length=200),
        _: str = Depends(require_token),
    ) -> dict[str, Any]:
        """Search every shadow-library connector, rank by fuzzy title/author
        match, and -- when the (possibly mistyped) query matches nothing --
        retry with a corrected query (local AI when enabled, otherwise
        deterministic local variants)."""

        def run_all(query: str, auth: str, client: httpx.Client | None) -> tuple[list[EditionCandidate], list[str]]:
            found: list[EditionCandidate] = []
            warns: list[str] = []
            combined = f"{query} {auth}".strip()
            try:
                motw = MemoryOfTheWorldConnector()
                found.extend(motw.search(combined, client=client) if client is not None else motw.search(combined))
            except Exception:
                warns.append("Memory of the World timed out or unreachable")
            try:
                ocean = OceanOfPdfConnector()
                found.extend(ocean.search(query, auth, client=client))
            except Exception:
                warns.append("Ocean of PDF timed out or unreachable")
            return found, warns

        def ranked(query: str, auth: str, items: list[EditionCandidate]) -> list[tuple[float, EditionCandidate]]:
            scored = [(score_candidate(query, auth, item), item) for item in items]
            scored.sort(key=lambda pair: pair[0], reverse=True)
            return scored

        client_cm = http_client_factory() if http_client_factory is not None else None
        try:
            client = client_cm.__enter__() if client_cm is not None else None
            try:
                candidates, warnings = run_all(q, author, client)
                scored = ranked(q, author, candidates)
                corrected_query: str | None = None

                best = scored[0][0] if scored else 0.0
                if best < 0.45:
                    corrections: list[tuple[str, str]] = []
                    if cfg.ai_enabled:
                        ai_fix = OllamaClient(cfg).correct_query(q, author)
                        if ai_fix is not None:
                            corrections.append(ai_fix)
                    corrections.extend(query_variants(q, author))
                    seen_corr: set[tuple[str, str]] = set()
                    for corr_q, corr_a in corrections:
                        key = (corr_q.lower(), corr_a.lower())
                        if key in seen_corr or (corr_q == q and corr_a == author):
                            continue
                        if len(seen_corr) >= MAX_SEARCH_CORRECTIONS:
                            break
                        seen_corr.add(key)
                        alt, _ = run_all(corr_q, corr_a, client)
                        alt_scored = ranked(corr_q, corr_a, alt)
                        if alt_scored and alt_scored[0][0] > best:
                            best = alt_scored[0][0]
                            scored = alt_scored
                            corrected_query = f"{corr_q} by {corr_a}".strip() if corr_a else corr_q
                            if best >= 0.45:
                                break
                    if corrected_query:
                        warnings.insert(0, f"Showing results for '{corrected_query}'")
            finally:
                if client_cm is not None:
                    client_cm.__exit__(None, None, None)
        except Exception as exc:  # search must degrade, never 500 the reader
            candidates, warnings, scored, corrected_query = [], [f"Search failed: {exc}"[:200]], [], None

        return {
            "query": q,
            "author": author,
            "corrected_query": corrected_query,
            "warnings": warnings,
            "results": [
                {
                    "source": r.source,
                    "title": r.title,
                    "authors": r.authors,
                    "language": r.language,
                    "year": r.year,
                    "format": r.format,
                    "byte_size": r.byte_size,
                    "download_url": r.download_url,
                    "needs_browser": r.needs_browser,
                    "score": round(score, 3),
                    # Stable key shared with the relay contract (docs/api-contract.md).
                    "idempotency_key": "server:"
                    + hashlib.sha256(r.download_url.encode("utf-8")).hexdigest()[:24]
                    + f":{r.format.lower()}",
                }
                for score, r in scored[:30]
            ],
        }

    def _validate_provider_url(url: str) -> None:
        parsed = urlparse(url)
        host = (parsed.hostname or "").lower()
        # HTTPS only, and no credentials embedded in the URL.
        if parsed.scheme != "https" or not host or parsed.username or parsed.password:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="Invalid download URL")
        if not any(host == allowed or host.endswith(f".{allowed}") for allowed in cfg.allowed_provider_domains):
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail=f"Provider domain '{host}' is not in allowlist",
            )

    def _job_state(job_id: str) -> str | None:
        with db.connect() as conn:
            row = conn.execute("SELECT state FROM transfer_jobs WHERE job_id = ?", (job_id,)).fetchone()
            return None if row is None else str(row["state"])

    def _set_job(job_id: str, **fields: Any) -> None:
        if not fields:
            return
        cols = ", ".join(f"{k} = ?" for k in fields)
        with db.connect() as conn:
            conn.execute(
                f"UPDATE transfer_jobs SET {cols}, updated_at_ms = ? WHERE job_id = ?",
                (*fields.values(), _now_ms(), job_id),
            )

    def _execute_transfer(job_id: str) -> None:
        """Stream a provider file to disk (never fully in RAM), re-validating the
        allowlist on every redirect hop and honouring cancellation between chunks."""
        with db.connect() as conn:
            row = conn.execute("SELECT * FROM transfer_jobs WHERE job_id = ?", (job_id,)).fetchone()
            if row is None or row["state"] == "Cancelled":
                return
            download_url = row["download_url"]
            expected_format = row["format"]

        _set_job(job_id, state="Downloading", progress_percent=5)
        temp_path = cfg.books_dir / f"{job_id}.part"
        try:
            client_cm = http_client_factory() if http_client_factory is not None else httpx.Client(timeout=120.0)
            with client_cm as client:
                url = download_url
                resp = None
                for _hop in range(MAX_REDIRECTS + 1):
                    _validate_provider_url(url)
                    resp = client.send(client.build_request("GET", url), stream=True, follow_redirects=False)
                    if resp.status_code in (301, 302, 303, 307, 308) and resp.headers.get("location"):
                        url = str(resp.url.join(resp.headers["location"]))
                        resp.close()
                        continue
                    break
                if resp is None:
                    raise RuntimeError("Provider did not respond")
                try:
                    content_type = resp.headers.get("content-type", "").lower()
                    if resp.status_code in (403, 429) or "text/html" in content_type:
                        _set_job(
                            job_id,
                            state="NeedsBrowser",
                            browser_url=download_url,
                            error_message="Provider requires browser verification",
                        )
                        return
                    resp.raise_for_status()
                    declared = resp.headers.get("content-length")
                    if declared and int(declared) > MAX_DOWNLOAD_BYTES:
                        raise RuntimeError(f"File exceeds {MAX_DOWNLOAD_BYTES} byte limit")
                    hasher = hashlib.sha256()
                    written = 0
                    last_progress = 5
                    with temp_path.open("wb") as fh:
                        for chunk in resp.iter_bytes(chunk_size=256 * 1024):
                            if not chunk:
                                continue
                            if _job_state(job_id) == "Cancelled":
                                temp_path.unlink(missing_ok=True)
                                return
                            written += len(chunk)
                            if written > MAX_DOWNLOAD_BYTES:
                                raise RuntimeError(f"File exceeds {MAX_DOWNLOAD_BYTES} byte limit")
                            hasher.update(chunk)
                            fh.write(chunk)
                            if declared:
                                pct = 5 + int(80 * written / max(1, int(declared)))
                                if pct != last_progress:
                                    last_progress = pct
                                    _set_job(job_id, progress_percent=min(85, pct))

                finally:
                    resp.close()

            _set_job(job_id, state="Verifying", progress_percent=90)
            validation = validate_magic_bytes_and_container(temp_path, expected_format)
            if not validation.valid:
                temp_path.unlink(missing_ok=True)
                _set_job(job_id, state="Failed", error_message=validation.reason)
                return
            if _job_state(job_id) == "Cancelled":
                temp_path.unlink(missing_ok=True)
                return

            sha256 = hasher.hexdigest()
            final_path = cfg.books_dir / f"{sha256}.{expected_format.lower()}"
            temp_path.replace(final_path)
            _set_job(
                job_id,
                state="ReadyOnServer",
                progress_percent=100,
                file_sha256=sha256,
                byte_size=written,
                local_path=str(final_path),
                error_message=None,
            )
        except Exception as exc:
            temp_path.unlink(missing_ok=True)
            if _job_state(job_id) != "Cancelled":
                _set_job(job_id, state="Failed", error_message=str(exc)[:500])

    def _run_transfer_limited(job_id: str) -> None:
        # Bound how many downloads run at once so a burst of requests can't exhaust
        # sockets, disk bandwidth or threads; waiting jobs stay in their queued state.
        with transfer_slots:
            _execute_transfer(job_id)

    def _run_transfer_async(job_id: str) -> None:
        threading.Thread(target=_run_transfer_limited, args=(job_id,), daemon=True, name=f"transfer-{job_id[:8]}").start()

    @app.post("/v1/transfers", response_model=TransferJobResponse, status_code=status.HTTP_202_ACCEPTED)
    def create_transfer(
        req: TransferCreateRequest,
        _: str = Depends(require_token),
    ) -> TransferJobResponse:
        if req.format.upper().lstrip(".") not in ALLOWED_TRANSFER_FORMATS:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=f"Unsupported format '{req.format}'")
        _validate_provider_url(req.download_url)
        if _dir_size_bytes(cfg.data_dir) >= cfg.storage_quota_bytes:
            raise HTTPException(status_code=status.HTTP_507_INSUFFICIENT_STORAGE, detail="Server storage quota reached")

        with db.connect() as conn:
            existing = conn.execute(
                "SELECT * FROM transfer_jobs WHERE idempotency_key = ?",
                (req.idempotency_key,),
            ).fetchone()
            if existing is not None:
                return _row_to_job(existing)

            job_id = str(uuid.uuid4())
            now = _now_ms()
            conn.execute(
                """
                INSERT INTO transfer_jobs (
                    job_id, idempotency_key, source, title, authors_json, language, year,
                    format, download_url, state, progress_percent, created_at_ms, updated_at_ms
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'Queued', 0, ?, ?)
                """,
                (
                    job_id,
                    req.idempotency_key,
                    req.source,
                    req.title,
                    json.dumps(req.authors),
                    req.language,
                    req.year,
                    req.format.upper(),
                    req.download_url,
                    now,
                    now,
                ),
            )

        # Return 202 immediately and download in the background; clients poll
        # GET /v1/transfers/{job_id}. Running this synchronously made real
        # shadow-library downloads die on the phone's read timeout.
        _run_transfer_async(job_id)
        with db.connect() as conn:
            row = conn.execute("SELECT * FROM transfer_jobs WHERE job_id = ?", (job_id,)).fetchone()
            return _row_to_job(row)

    @app.get("/v1/transfers", response_model=list[TransferJobResponse])
    def list_transfers(_: str = Depends(require_token)) -> list[TransferJobResponse]:
        with db.connect() as conn:
            rows = conn.execute("SELECT * FROM transfer_jobs ORDER BY created_at_ms DESC").fetchall()
            return [_row_to_job(r) for r in rows]

    @app.get("/v1/transfers/{job_id}", response_model=TransferJobResponse)
    def get_transfer(job_id: str, _: str = Depends(require_token)) -> TransferJobResponse:
        with db.connect() as conn:
            row = conn.execute("SELECT * FROM transfer_jobs WHERE job_id = ?", (job_id,)).fetchone()
            if row is None:
                raise HTTPException(status_code=404, detail="Transfer job not found")
            return _row_to_job(row)

    @app.post("/v1/transfers/{job_id}/cancel", response_model=TransferJobResponse)
    def cancel_transfer(job_id: str, _: str = Depends(require_token)) -> TransferJobResponse:
        with db.connect() as conn:
            row = conn.execute("SELECT * FROM transfer_jobs WHERE job_id = ?", (job_id,)).fetchone()
            if row is None:
                raise HTTPException(status_code=404, detail="Transfer job not found")
            conn.execute(
                "UPDATE transfer_jobs SET state = 'Cancelled', updated_at_ms = ? WHERE job_id = ?",
                (_now_ms(), job_id),
            )
            updated = conn.execute("SELECT * FROM transfer_jobs WHERE job_id = ?", (job_id,)).fetchone()
            job = _row_to_job(updated)
        (cfg.books_dir / f"{job_id}.part").unlink(missing_ok=True)
        return job

    @app.post("/v1/transfers/{job_id}/retry", response_model=TransferJobResponse, status_code=status.HTTP_202_ACCEPTED)
    def retry_transfer(job_id: str, _: str = Depends(require_token)) -> TransferJobResponse:
        with db.connect() as conn:
            row = conn.execute("SELECT * FROM transfer_jobs WHERE job_id = ?", (job_id,)).fetchone()
            if row is None:
                raise HTTPException(status_code=404, detail="Transfer job not found")
            conn.execute(
                "UPDATE transfer_jobs SET state = 'Queued', error_message = NULL, updated_at_ms = ? WHERE job_id = ?",
                (_now_ms(), job_id),
            )
        _run_transfer_async(job_id)
        with db.connect() as conn:
            updated = conn.execute("SELECT * FROM transfer_jobs WHERE job_id = ?", (job_id,)).fetchone()
            return _row_to_job(updated)

    @app.get("/v1/transfers/{job_id}/file")
    def download_transfer_file(job_id: str, _: str = Depends(require_token)) -> FileResponse:
        with db.connect() as conn:
            row = conn.execute("SELECT * FROM transfer_jobs WHERE job_id = ?", (job_id,)).fetchone()
            if row is None or row["state"] != "ReadyOnServer" or not row["local_path"]:
                raise HTTPException(status_code=404, detail="Verified file not ready")
            file_path = Path(row["local_path"]).resolve()
            if cfg.books_dir.resolve() not in file_path.parents or not file_path.exists():
                raise HTTPException(status_code=404, detail="File missing on server")
            safe_title = re.sub(r"[\r\n\"\\/]+", "_", str(row["title"])).strip()[:120] or "book"
            return FileResponse(
                path=str(file_path),
                filename=f"{safe_title}.{row['format'].lower()}",
                headers={"X-File-Sha256": row["file_sha256"] or ""},
            )

    @app.post("/v1/sync")
    def sync_records(req: SyncRequest, _: str = Depends(require_token)) -> dict[str, Any]:
        """
        Versioned + tombstone sync covering library, highlights, vocab,
        and PassageFolder / Passage / PassageTag (SCOPE-ADDENDUM-v2 §B.6).
        """
        with db.connect() as conn:
            for item in req.records:
                existing = conn.execute(
                    "SELECT * FROM sync_records WHERE record_type = ? AND record_id = ?",
                    (item.record_type, item.record_id),
                ).fetchone()

                if existing is None:
                    conn.execute(
                        """
                        INSERT INTO sync_records (
                            record_type, record_id, edition_id, payload_json, version, updated_at_ms, deleted_at_ms
                        ) VALUES (?, ?, ?, ?, 1, ?, ?)
                        """,
                        (
                            item.record_type,
                            item.record_id,
                            item.edition_id,
                            item.payload_json,
                            item.updated_at_ms,
                            item.deleted_at_ms,
                        ),
                    )
                else:
                    server_ver = int(existing["version"])
                    if item.base_version == server_ver:
                        # Idempotent check: if payload & deleted_at match, keep version unchanged
                        if (
                            existing["payload_json"] == item.payload_json
                            and existing["deleted_at_ms"] == item.deleted_at_ms
                        ):
                            continue
                        conn.execute(
                            """
                            UPDATE sync_records
                            SET payload_json = ?, edition_id = ?, version = ?, updated_at_ms = ?, deleted_at_ms = ?
                            WHERE record_type = ? AND record_id = ?
                            """,
                            (
                                item.payload_json,
                                item.edition_id,
                                server_ver + 1,
                                item.updated_at_ms,
                                item.deleted_at_ms,
                                item.record_type,
                                item.record_id,
                            ),
                        )
                    else:
                        # Concurrent edit conflict: retain both versions for user review
                        conn.execute(
                            """
                            INSERT INTO sync_conflicts (
                                conflict_id, record_type, record_id, server_payload_json, client_payload_json,
                                server_version, client_base_version, resolved, created_at_ms
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?)
                            """,
                            (
                                str(uuid.uuid4()),
                                item.record_type,
                                item.record_id,
                                existing["payload_json"],
                                item.payload_json,
                                server_ver,
                                item.base_version,
                                _now_ms(),
                            ),
                        )

            server_rows = conn.execute(
                "SELECT * FROM sync_records WHERE updated_at_ms >= ? "
                "ORDER BY updated_at_ms ASC, record_type ASC, record_id ASC LIMIT ?",
                (req.since_ms, req.limit + 1),
            ).fetchall()
            conflicts = conn.execute(
                "SELECT * FROM sync_conflicts WHERE resolved = 0 ORDER BY created_at_ms DESC LIMIT 100"
            ).fetchall()

        has_more = len(server_rows) > req.limit
        page_rows = server_rows[: req.limit]
        return {
            "server_time_ms": _now_ms(),
            "next_since_ms": int(page_rows[-1]["updated_at_ms"]) if has_more and page_rows else None,
            "warnings": [],
            "records": [
                {
                    "record_type": r["record_type"],
                    "record_id": r["record_id"],
                    "edition_id": r["edition_id"],
                    "payload_json": r["payload_json"],
                    "version": r["version"],
                    "updated_at_ms": r["updated_at_ms"],
                    "deleted_at_ms": r["deleted_at_ms"],
                }
                for r in page_rows
            ],
            "conflicts": [
                {
                    "conflict_id": c["conflict_id"],
                    "record_type": c["record_type"],
                    "record_id": c["record_id"],
                    "server_payload_json": c["server_payload_json"],
                    "client_payload_json": c["client_payload_json"],
                    "server_version": c["server_version"],
                    "client_base_version": c["client_base_version"],
                }
                for c in conflicts
            ],
        }

    @app.post("/v1/backups")
    def create_backup(req: BackupCreateRequest, _: str = Depends(require_token)) -> dict[str, Any]:
        if len(req.payload_b64) > (MAX_BACKUP_BYTES * 4 // 3) + 4096:
            raise HTTPException(status_code=status.HTTP_413_REQUEST_TOO_LARGE, detail="Backup payload too large")
        try:
            raw = base64.b64decode(req.payload_b64, validate=True)
        except (binascii.Error, ValueError):
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="payload_b64 is not valid base64")
        if len(raw) > MAX_BACKUP_BYTES:
            raise HTTPException(status_code=status.HTTP_413_REQUEST_TOO_LARGE, detail="Backup payload too large")
        try:
            manifest = json.loads(req.manifest_json)
        except (json.JSONDecodeError, TypeError):
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="manifest_json is not valid JSON")
        sha256 = hashlib.sha256(raw).hexdigest()
        backup_id = f"{int(time.time())}_{uuid.uuid4().hex[:8]}"
        meta = {
            "backup_id": backup_id,
            "mode": req.mode,
            "sha256": sha256,
            "byte_size": len(raw),
            "created_at_ms": _now_ms(),
            "manifest": manifest,
        }
        (cfg.backups_dir / f"{backup_id}.meta.json").write_text(json.dumps(meta), encoding="utf-8")
        (cfg.backups_dir / f"{backup_id}.bin").write_bytes(raw)
        return meta

    @app.get("/v1/backups")
    def list_backups(_: str = Depends(require_token)) -> list[dict[str, Any]]:
        items = []
        for meta_file in sorted(cfg.backups_dir.glob("*.meta.json"), reverse=True):
            items.append(json.loads(meta_file.read_text(encoding="utf-8")))
        return items

    @app.get("/v1/backups/{backup_id}")
    def get_backup(backup_id: str, _: str = Depends(require_token)) -> dict[str, Any]:
        if Path(backup_id).name != backup_id:
            raise HTTPException(status_code=404, detail="Backup not found")
        meta_file = cfg.backups_dir / f"{backup_id}.meta.json"
        bin_file = cfg.backups_dir / f"{backup_id}.bin"
        if not meta_file.exists() or not bin_file.exists():
            raise HTTPException(status_code=404, detail="Backup not found")
        meta = json.loads(meta_file.read_text(encoding="utf-8"))
        meta["payload_b64"] = base64.b64encode(bin_file.read_bytes()).decode("ascii")
        return meta

    @app.post("/v1/ai/explain-passage")
    def explain_passage(req: AiPassageRequest, _: str = Depends(require_token)) -> dict[str, Any]:
        if not cfg.ai_enabled:
            raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE, detail="Server AI is disabled")
        explanation, model = OllamaClient(cfg).explain_passage(req.book_title, req.passage_text)
        if not explanation:
            raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE, detail="AI backend unavailable")
        return {"explanation": explanation, "model": model}

    @app.post("/v1/ai/suggest-tags")
    def suggest_tags(req: AiPassageRequest, _: str = Depends(require_token)) -> dict[str, Any]:
        if not cfg.ai_enabled:
            raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE, detail="Server AI is disabled")
        tags, model = OllamaClient(cfg).suggest_tags(req.book_title, req.passage_text)
        if not tags:
            raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE, detail="AI backend unavailable")
        return {"tags": tags, "model": model}

    @app.post("/v1/convert")
    def convert_legacy_book(
        filename: str,
        source_format: str,
        _: str = Depends(require_token),
    ) -> dict[str, Any]:
        safe_name = Path(filename).name
        source_path = (cfg.books_dir / safe_name).resolve()
        if cfg.books_dir.resolve() not in source_path.parents:
            raise HTTPException(status_code=400, detail="Invalid filename")
        result = OfflineLegacyConverter().convert(source_path, source_format, cfg.converted_dir)
        if not result.success:
            raise HTTPException(status_code=422, detail=result.error_message or "Conversion failed")
        return {
            "success": True,
            "target_format": result.target_format,
            "output_file": result.output_path.name if result.output_path else "",
        }

    # Transfers left Queued by a previous run are resumed instead of sitting
    # forever with no worker (see ServerDatabase.recover_interrupted_transfers).
    for queued_id in db.queued_transfer_ids():
        _run_transfer_async(queued_id)

    return app


app = create_app()
