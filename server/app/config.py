from __future__ import annotations

import os
import secrets
from dataclasses import dataclass, field
from pathlib import Path

#: Token that used to be the built-in default. It is public knowledge (it shipped in
#: this repository and in the Android app), so it must never grant access again.
LEGACY_PUBLIC_TOKEN = "zeus-dev-pairing-token"

DEFAULT_STORAGE_QUOTA_BYTES = 20 * 1024 * 1024 * 1024


def _env_bool(name: str, default: str) -> bool:
    return os.environ.get(name, default).strip().lower() in ("1", "true", "yes", "on")


def _env_int(name: str, default: int) -> int:
    raw = os.environ.get(name, "").strip()
    try:
        return int(raw) if raw else default
    except ValueError:
        return default


def _env_quota_bytes() -> int:
    """Parse ZEUS_STORAGE_QUOTA_BYTES, falling back to the default on bad input."""
    raw = os.environ.get("ZEUS_STORAGE_QUOTA_BYTES", "").strip()
    if not raw:
        return DEFAULT_STORAGE_QUOTA_BYTES
    try:
        value = int(raw)
    except ValueError:
        return DEFAULT_STORAGE_QUOTA_BYTES
    return value if value > 0 else DEFAULT_STORAGE_QUOTA_BYTES


@dataclass(frozen=True)
class ServerSettings:
    # No usable default token: an unset/empty/legacy token means "not configured"
    # and every authenticated endpoint fails closed (see app.auth).
    pairing_token: str = field(default_factory=lambda: os.environ.get("ZEUS_PAIRING_TOKEN", ""))
    data_dir: Path = field(
        default_factory=lambda: Path(
            os.environ.get("ZEUS_SERVER_DATA_DIR", str(Path(__file__).resolve().parents[1] / "data"))
        )
    )
    allowed_provider_domains: tuple[str, ...] = field(
        default_factory=lambda: tuple(
            d.strip().lower()
            for d in os.environ.get(
                "ZEUS_ALLOWED_PROVIDER_DOMAINS",
                "library.memoryoftheworld.org,memoryoftheworld.org,open-slum.org,openlibrary.org,covers.openlibrary.org,oceanofpdf.com,media.oceanofpdf.com",
            ).split(",")
            if d.strip()
        )
    )
    # Env-backed flags use default_factory so they are read when settings are
    # constructed, not when this module is imported.
    doh_enabled: bool = field(default_factory=lambda: _env_bool("ZEUS_DOH_ENABLED", "true"))
    metadata_lookup_enabled: bool = field(
        default_factory=lambda: _env_bool("ZEUS_METADATA_LOOKUP_ENABLED", "true")
    )
    ai_enabled: bool = field(default_factory=lambda: _env_bool("ZEUS_AI_ENABLED", "false"))
    ollama_base_url: str = field(
        default_factory=lambda: os.environ.get("ZEUS_OLLAMA_URL", "http://127.0.0.1:11434")
    )
    ollama_translate_model: str = field(
        default_factory=lambda: os.environ.get("ZEUS_OLLAMA_TRANSLATE_MODEL", "sarvam-translate:q4")
    )
    ollama_instruct_model: str = field(
        default_factory=lambda: os.environ.get("ZEUS_OLLAMA_INSTRUCT_MODEL", "qwen2.5:7b-instruct")
    )
    storage_quota_bytes: int = field(default_factory=_env_quota_bytes)
    # Interactive API docs (/docs, /redoc, /openapi.json) map every endpoint for an attacker,
    # so they are off unless explicitly enabled for local development.
    expose_docs: bool = field(default_factory=lambda: _env_bool("ZEUS_EXPOSE_DOCS", "false"))
    # Requests per client IP per minute before 429 (0 disables the limiter).
    rate_limit_per_minute: int = field(default_factory=lambda: _env_int("ZEUS_RATE_LIMIT_PER_MIN", 120))
    # Downloads that may run at the same time; extra jobs wait in Queued.
    max_concurrent_transfers: int = field(default_factory=lambda: _env_int("ZEUS_MAX_CONCURRENT_TRANSFERS", 3))
    api_version: str = "1.0"
    min_supported_client_api: str = "1.0"

    @property
    def token_configured(self) -> bool:
        token = (self.pairing_token or "").strip()
        return bool(token) and token != LEGACY_PUBLIC_TOKEN

    @property
    def db_path(self) -> Path:
        return self.data_dir / "zeusreader_server.db"

    @property
    def books_dir(self) -> Path:
        return self.data_dir / "books"

    @property
    def backups_dir(self) -> Path:
        return self.data_dir / "backups"

    @property
    def converted_dir(self) -> Path:
        return self.data_dir / "converted"


def generate_pairing_token() -> str:
    """A fresh random pairing token for first-run setup."""
    return secrets.token_urlsafe(32)
