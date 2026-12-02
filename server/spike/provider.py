from __future__ import annotations

import hashlib
import os
import re
from difflib import SequenceMatcher
import socket
import zipfile
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Protocol
from urllib.parse import quote, urlparse

import httpx
from lxml import html as lh

ZIP_MAGIC = b"PK\x03\x04"
PDF_MAGIC = b"%PDF-"
ELF_MAGIC = b"\x7fELF"
PE_EXE_MAGIC = b"MZ"
SHEBANG_MAGIC = b"#!"


@dataclass(frozen=True)
class ProviderCapabilities:
    search: bool
    server_download: bool
    continue_in_browser: bool


@dataclass(frozen=True)
class EditionCandidate:
    source: str
    title: str
    authors: list[str]
    language: str
    year: str
    format: str
    byte_size: int | None
    download_url: str
    needs_browser: bool = False


@dataclass(frozen=True)
class MagicByteValidation:
    valid: bool
    detected_type: str
    reason: str


@dataclass(frozen=True)
class DownloadVerification:
    file_path: Path
    sha256: str
    byte_size: int
    validation: MagicByteValidation
    needs_browser: bool


class ProviderConnector(Protocol):
    name: str
    capabilities: ProviderCapabilities

    def search(self, query: str) -> list[EditionCandidate]: ...
    def download(self, candidate: EditionCandidate, dest_dir: Path) -> DownloadVerification: ...


def resolve_via_doh(hostname: str, doh_url: str = "https://cloudflare-dns.com/dns-query") -> str | None:
    """Resolve an A record via DNS-over-HTTPS when ISP DNS blocks a provider domain."""
    try:
        resp = httpx.get(
            doh_url,
            params={"name": hostname, "type": "A"},
            headers={"Accept": "application/dns-json"},
            timeout=8.0,
        )
        resp.raise_for_status()
        answers = resp.json().get("Answer", [])
        for ans in answers:
            if ans.get("type") == 1 and ans.get("data"):
                return str(ans["data"])
    except Exception:
        return None
    return None


def validate_magic_bytes_and_container(file_path: Path, expected_format: str) -> MagicByteValidation:
    """Inspect file header magic bytes and ZIP container structure; reject disguised executables."""
    fmt = expected_format.lower().strip().lstrip(".")
    with file_path.open("rb") as f:
        header = f.read(64)

    if not header:
        return MagicByteValidation(valid=False, detected_type="empty", reason="File is empty")

    if header.startswith(PE_EXE_MAGIC) or header.startswith(ELF_MAGIC) or header.startswith(SHEBANG_MAGIC):
        return MagicByteValidation(
            valid=False,
            detected_type="executable_or_script",
            reason="Rejected executable/script signature",
        )

    if fmt == "pdf":
        if header.startswith(PDF_MAGIC):
            return MagicByteValidation(valid=True, detected_type="pdf", reason="Valid %PDF- header")
        if header.startswith(ZIP_MAGIC):
            return MagicByteValidation(
                valid=False,
                detected_type="zip_or_apk",
                reason="Expected PDF but found ZIP/APK container magic bytes",
            )
        return MagicByteValidation(valid=False, detected_type="unknown", reason="Missing %PDF- header")

    if fmt == "epub":
        if not header.startswith(ZIP_MAGIC):
            return MagicByteValidation(valid=False, detected_type="not_zip", reason="Missing PK ZIP header")
        try:
            with zipfile.ZipFile(file_path, "r") as zf:
                names = set(zf.namelist())
                if "AndroidManifest.xml" in names or "classes.dex" in names:
                    return MagicByteValidation(
                        valid=False,
                        detected_type="android_apk",
                        reason="Rejected disguised Android APK inside ZIP container",
                    )
                if "mimetype" not in names:
                    return MagicByteValidation(
                        valid=False,
                        detected_type="zip_non_epub",
                        reason="EPUB container missing mimetype entry",
                    )
                mimetype_bytes = zf.read("mimetype").strip()
                if mimetype_bytes != b"application/epub+zip":
                    return MagicByteValidation(
                        valid=False,
                        detected_type=mimetype_bytes.decode("utf-8", errors="replace"),
                        reason="EPUB mimetype is not application/epub+zip",
                    )
                if "META-INF/container.xml" not in names:
                    return MagicByteValidation(
                        valid=False,
                        detected_type="epub_incomplete",
                        reason="EPUB missing META-INF/container.xml",
                    )
                return MagicByteValidation(
                    valid=True,
                    detected_type="epub",
                    reason="Valid PK ZIP + application/epub+zip + META-INF/container.xml",
                )
        except zipfile.BadZipFile as exc:
            return MagicByteValidation(valid=False, detected_type="corrupt_zip", reason=str(exc))

    return MagicByteValidation(valid=False, detected_type="unsupported", reason=f"Unsupported format: {fmt}")


class MemoryOfTheWorldConnector:
    """Connector for Memory of the World (library.memoryoftheworld.org), listed UP on open-slum.org."""

    name = "Memory of the World"
    base_url = "https://library.memoryoftheworld.org"
    capabilities = ProviderCapabilities(search=True, server_download=True, continue_in_browser=False)

    def __init__(
        self,
        proxy: str | None = None,
        use_doh: bool = False,
        timeout_s: float = 30.0,
        client: httpx.Client | None = None,
    ) -> None:
        self.proxy = proxy
        self.use_doh = use_doh
        self.timeout_s = timeout_s
        self._client = client

    def _get_client(self) -> tuple[httpx.Client, bool]:
        if self._client is not None:
            return self._client, False
        # Optional DoH reachability check when ISP DNS fails locally
        if self.use_doh:
            host = urlparse(self.base_url).hostname
            if host:
                try:
                    socket.getaddrinfo(host, 443)
                except OSError:
                    _ = resolve_via_doh(host)
        client = httpx.Client(
            follow_redirects=True,
            timeout=self.timeout_s,
            proxy=self.proxy,
            headers={"User-Agent": "ZeusReader-Phase0-Spike/0.1"},
        )
        return client, True

    @staticmethod
    def parse_search_payload(payload: dict, base_url: str = "https://library.memoryoftheworld.org") -> list[EditionCandidate]:
        candidates: list[EditionCandidate] = []
        for item in payload.get("_items", []):
            title = str(item.get("title") or "").strip()
            authors = [str(a).strip() for a in item.get("authors", []) if str(a).strip()]
            raw_langs = item.get("languages") or []
            language = ", ".join(str(x) for x in raw_langs) if isinstance(raw_langs, list) else str(raw_langs)
            pubdate = str(item.get("pubdate") or "")
            year = pubdate[:4] if len(pubdate) >= 4 else ""
            item_baseurl = str(item.get("baseurl") or "").rstrip("/")

            for fmt_entry in item.get("formats", []):
                fmt = str(fmt_entry.get("format") or "").lower().strip()
                if fmt not in {"epub", "pdf"}:
                    continue
                dir_path = str(fmt_entry.get("dir_path") or "").lstrip("/")
                file_name = str(fmt_entry.get("file_name") or "").lstrip("/")
                if not dir_path or not file_name:
                    continue
                rel_path = quote(f"{dir_path}{file_name}", safe="/")
                dl_url = f"{base_url.rstrip('/')}{item_baseurl}/{rel_path}"
                candidates.append(
                    EditionCandidate(
                        source=MemoryOfTheWorldConnector.name,
                        title=title,
                        authors=authors,
                        language=language,
                        year=year,
                        format=fmt,
                        byte_size=int(fmt_entry["size"]) if fmt_entry.get("size") is not None else None,
                        download_url=dl_url,
                        needs_browser=False,
                    )
                )
        return candidates

    def search_raw(self, query: str, client: httpx.Client | None = None) -> dict:
        if client is not None:
            encoded = quote(query.strip(), safe="")
            response = client.get(f"{self.base_url}/search/titles/{encoded}")
            response.raise_for_status()
            return response.json()
        owned, should_close = self._get_client()
        try:
            encoded = quote(query.strip(), safe="")
            response = owned.get(f"{self.base_url}/search/titles/{encoded}")
            response.raise_for_status()
            return response.json()
        finally:
            if should_close:
                owned.close()

    def search(self, query: str, client: httpx.Client | None = None) -> list[EditionCandidate]:
        return self.parse_search_payload(self.search_raw(query, client=client), base_url=self.base_url)

    def download(self, candidate: EditionCandidate, dest_dir: Path) -> DownloadVerification:
        dest_dir.mkdir(parents=True, exist_ok=True)
        safe_name = "".join(c if c.isalnum() or c in "._- " else "_" for c in candidate.title).strip() or "book"
        final_path = dest_dir / f"{safe_name}.{candidate.format}"
        part_path = dest_dir / f"{safe_name}.{candidate.format}.part"

        client, should_close = self._get_client()
        sha256_hash = hashlib.sha256()
        total_bytes = 0
        try:
            with client.stream("GET", candidate.download_url) as resp:
                resp.raise_for_status()
                with part_path.open("wb") as out:
                    for chunk in resp.iter_bytes(chunk_size=65536):
                        if chunk:
                            out.write(chunk)
                            sha256_hash.update(chunk)
                            total_bytes += len(chunk)

            validation = validate_magic_bytes_and_container(part_path, candidate.format)
            if not validation.valid:
                part_path.unlink(missing_ok=True)
                raise ValueError(f"Magic-byte/container validation failed: {validation.reason}")

            os.replace(part_path, final_path)
            return DownloadVerification(
                file_path=final_path,
                sha256=sha256_hash.hexdigest(),
                byte_size=total_bytes,
                validation=validation,
                needs_browser=candidate.needs_browser,
            )
        except Exception:
            part_path.unlink(missing_ok=True)
            raise
        finally:
            if should_close:
                client.close()


def verification_to_dict(ver: DownloadVerification) -> dict:
    data = asdict(ver)
    data["file_path"] = str(ver.file_path)
    return data


# ---------------------------------------------------------------------------
# Shared search-quality helpers (used for every shadow-library source)
# ---------------------------------------------------------------------------

def normalize_search_text(value: str) -> str:
    """Lowercase, drop punctuation, collapse whitespace for fuzzy matching."""
    lowered = value.lower()
    cleaned = re.sub(r"[^a-z0-9\s]", " ", lowered)
    return re.sub(r"\s+", " ", cleaned).strip()


def text_similarity(a: str, b: str) -> float:
    """Blend of character-sequence ratio and token overlap, in [0, 1]."""
    na, nb = normalize_search_text(a), normalize_search_text(b)
    if not na or not nb:
        return 0.0
    seq = SequenceMatcher(None, na, nb).ratio()
    tokens_a, tokens_b = set(na.split()), set(nb.split())
    overlap = len(tokens_a & tokens_b) / max(1, len(tokens_a | tokens_b))
    return 0.6 * seq + 0.4 * overlap


def score_candidate(query: str, author: str, candidate: "EditionCandidate") -> float:
    """Rank a result for a (possibly mistyped) title + optional author."""
    title_score = text_similarity(query, candidate.title)
    if not author.strip():
        return title_score
    author_score = max(
        (text_similarity(author, a) for a in candidate.authors),
        default=0.0,
    )
    return 0.72 * title_score + 0.28 * author_score


def query_variants(query: str, author: str = "") -> list[tuple[str, str]]:
    """Deterministic local corrections tried when the first search is weak.

    No AI needed: handle 'Title by Author', stray punctuation, duplicated
    words and 'Author, Title' orderings. AI correction (server Ollama /
    Cloudflare Workers AI) is attempted separately by the API layer.
    """
    variants: list[tuple[str, str]] = []
    seen: set[tuple[str, str]] = set()

    def add(q: str, a: str) -> None:
        key = (normalize_search_text(q), normalize_search_text(a))
        if key[0] and key not in seen:
            seen.add(key)
            variants.append((q.strip(), a.strip()))

    raw = query.strip()
    by_split = re.split(r"\s+by\s+", raw, flags=re.IGNORECASE)
    if len(by_split) == 2 and not author:
        add(by_split[0], by_split[1])
    if "," in raw and not author:
        left, right = raw.split(",", 1)
        add(right, left)  # "Herbert, Dune" -> title=Dune, author=Herbert
    deduped = " ".join(dict.fromkeys(normalize_search_text(raw).split()))
    add(deduped, author)
    add(re.sub(r"[^A-Za-z0-9\s]", " ", raw), author)
    return variants


class OceanOfPdfConnector:
    """Connector for Ocean of PDF (oceanofpdf.com), a WordPress shadow library.

    Search is `/?s=<title author>`; each result links to a book page under
    `/authors/<author>/pdf-epub-<slug>-download.../`. The book page either
    exposes direct file links (usually media.oceanofpdf.com) or gates the
    download behind an interactive button, in which case the candidate is
    flagged ``needs_browser`` so the app can offer "Continue in browser"
    instead of failing with an HTML file masquerading as a book.
    """

    name = "Ocean of PDF"
    base_url = "https://oceanofpdf.com"
    capabilities = ProviderCapabilities(search=True, server_download=True, continue_in_browser=True)
    _BOOK_HREF = re.compile(r"/authors/[^/]+/pdf-epub-.+-download", re.IGNORECASE)
    _SIZE_RX = re.compile(r"(PDF|EPUB) File Size\s*:?\s*([\d.]+)\s*(KB|MB|GB)", re.IGNORECASE)

    def __init__(self, timeout_s: float = 20.0, client: httpx.Client | None = None, max_resolve: int = 5) -> None:
        self.timeout_s = timeout_s
        self._client = client
        self.max_resolve = max_resolve

    # -- parsing (pure, fixture-testable) -----------------------------------
    @staticmethod
    def _clean_title(raw: str) -> tuple[str, list[str]]:
        formats = [m.lower() for m in re.findall(r"\[(PDF|EPUB)\]", raw, flags=re.IGNORECASE)]
        title = re.sub(r"\[(PDF|EPUB)\]", "", raw, flags=re.IGNORECASE)
        title = re.sub(r"\s+Download\s*$", "", title.strip(), flags=re.IGNORECASE)
        return re.sub(r"\s+", " ", title).strip(), formats

    @classmethod
    def parse_search_page(cls, raw_html: str, base_url: str = "https://oceanofpdf.com") -> list[dict]:
        doc = lh.fromstring(raw_html)
        out: list[dict] = []
        seen: set[str] = set()
        for anchor in doc.xpath("//a[@href]"):
            href = str(anchor.get("href") or "").split("#")[0]
            if not cls._BOOK_HREF.search(href) or href in seen:
                continue
            seen.add(href)
            title, formats = cls._clean_title(" ".join(anchor.itertext()))
            if not title:
                continue
            container = anchor
            ancestors = list(anchor.iterancestors())
            for ancestor in ancestors:
                if ancestor.tag == "article":
                    container = ancestor
                    break
            else:
                for ancestor in ancestors:
                    cls = str(ancestor.get("class") or "")
                    if "entry-content" in cls or "post" in cls:
                        container = ancestor
                        break
            lines = [
                str(el.text).strip()
                for el in container.iter()
                if el.text and str(el.text).strip()
            ]
            author_m = next((re.match(r"Author:\s*(.+)", ln) for ln in lines if ln.startswith("Author:")), None)
            lang_m = next((re.match(r"Language:\s*(.+)", ln) for ln in lines if ln.startswith("Language:")), None)
            out.append(
                {
                    "title": title,
                    "authors": [author_m.group(1).strip()] if author_m else [],
                    "language": lang_m.group(1).strip() if lang_m else "",
                    "formats": formats or ["epub", "pdf"],
                    "page_url": href if href.startswith("http") else f"{base_url.rstrip('/')}{href}",
                }
            )
        return out

    @classmethod
    def parse_book_page(cls, raw_html: str, page_url: str) -> dict[str, str]:
        """Map format -> direct file URL from a book page (empty when gated)."""
        doc = lh.fromstring(raw_html)
        found: dict[str, str] = {}
        for anchor in doc.xpath("//a[@href]"):
            href = str(anchor.get("href") or "").strip()
            path = href.split("?")[0].lower()
            fmt = "epub" if path.endswith(".epub") else "pdf" if path.endswith(".pdf") else ""
            if fmt and fmt not in found:
                found[fmt] = href
        return found

    @classmethod
    def parse_book_sizes(cls, raw_html: str) -> dict[str, int]:
        # File sizes sit inside <strong> tags in the page markup, so match
        # against the flattened text, not the raw HTML.
        text = lh.fromstring(raw_html).text_content()
        sizes: dict[str, int] = {}
        for fmt, value, unit in cls._SIZE_RX.findall(text):
            factor = {"kb": 1024, "mb": 1024**2, "gb": 1024**3}[unit.lower()]
            sizes[fmt.lower()] = int(float(value) * factor)
        return sizes

    # -- network -------------------------------------------------------------
    def _get(self, url: str, client: httpx.Client | None) -> str:
        if client is not None:
            resp = client.get(url)
            resp.raise_for_status()
            return resp.text
        owned = self._client or httpx.Client(
            follow_redirects=True,
            timeout=self.timeout_s,
            headers={"User-Agent": "ZeusReader/1.0"},
        )
        try:
            resp = owned.get(url)
            resp.raise_for_status()
            return resp.text
        finally:
            if self._client is None:
                owned.close()

    def search(self, query: str, author: str = "", client: httpx.Client | None = None) -> list[EditionCandidate]:
        q = f"{query.strip()} {author.strip()}".strip()
        search_html = self._get(f"{self.base_url}/?s={quote(q, safe='')}", client)
        hits = self.parse_search_page(search_html, base_url=self.base_url)
        candidates: list[EditionCandidate] = []
        for idx, hit in enumerate(hits[:8]):
            direct: dict[str, str] = {}
            sizes: dict[str, int] = {}
            if idx < self.max_resolve:
                try:
                    page_html = self._get(hit["page_url"], client)
                    direct = self.parse_book_page(page_html, hit["page_url"])
                    sizes = self.parse_book_sizes(page_html)
                except Exception:
                    direct, sizes = {}, {}
            if direct:
                for fmt, url in direct.items():
                    candidates.append(
                        EditionCandidate(
                            source=self.name,
                            title=hit["title"],
                            authors=hit["authors"],
                            language=hit["language"],
                            year="",
                            format=fmt,
                            byte_size=sizes.get(fmt),
                            download_url=url,
                            needs_browser=False,
                        )
                    )
            else:
                # Download is gated behind the book page: hand the page to
                # the browser flow instead of pretending it is a file.
                for fmt in hit["formats"]:
                    candidates.append(
                        EditionCandidate(
                            source=self.name,
                            title=hit["title"],
                            authors=hit["authors"],
                            language=hit["language"],
                            year="",
                            format=fmt,
                            byte_size=sizes.get(fmt),
                            download_url=hit["page_url"],
                            needs_browser=True,
                        )
                    )
        return candidates
