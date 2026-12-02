"""Ocean of PDF connector + fuzzy/corrected search tests."""
from __future__ import annotations

from pathlib import Path

import httpx
from fastapi.testclient import TestClient

from app.config import ServerSettings
from app.main import create_app
from spike.provider import OceanOfPdfConnector, query_variants, score_candidate, EditionCandidate

HEADERS = {"Authorization": "Bearer secret-token"}

SEARCH_HTML = """
<html><body>
<article class="post entry">
  <h2 class="entry-title"><a href="https://oceanofpdf.com/authors/frank-herbert/pdf-epub-dune-download-123/#more-1">[PDF] [EPUB] Dune Download</a></h2>
  <div class="entry-content">
    <p>Author: Frank Herbert</p>
    <p>Language: English</p>
    <p>Download Dune by Frank Herbert in PDF EPUB format complete free.</p>
  </div>
</article>
<article class="post entry">
  <h2 class="entry-title"><a href="https://oceanofpdf.com/authors/brian-herbert/pdf-epub-dune-the-battle-download-9/">[PDF] [EPUB] Dune: The Battle of Corrin Download</a></h2>
  <div class="entry-content"><p>Author: Brian Herbert</p><p>Language: English</p></div>
</article>
</body></html>
"""

BOOK_HTML = """
<html><body>
<h1>[PDF] [EPUB] Dune Download</h1>
<p><strong>PDF File Size</strong>: <strong>2.1 MB</strong></p>
<p><strong>EPUB File Size</strong>: <strong>952 KB</strong></p>
<a href="https://media.oceanofpdf.com/files/Dune_1_-_Frank_Herbert.epub">EPUB</a>
<a href="https://media.oceanofpdf.com/files/Dune_1_-_Frank_Herbert.pdf">PDF</a>
</body></html>
"""

GATED_BOOK_HTML = """
<html><body><h1>[PDF] [EPUB] Dune Download</h1>
<button id="dl">Download</button></body></html>
"""


def _client(handler) -> httpx.Client:
    return httpx.Client(transport=httpx.MockTransport(handler), follow_redirects=True)


def test_parse_search_page_extracts_title_author_formats() -> None:
    hits = OceanOfPdfConnector.parse_search_page(SEARCH_HTML)
    assert len(hits) == 2
    assert hits[0]["title"] == "Dune"
    assert hits[0]["authors"] == ["Frank Herbert"]
    assert hits[0]["language"] == "English"
    assert set(hits[0]["formats"]) == {"pdf", "epub"}
    assert hits[0]["page_url"].startswith("https://oceanofpdf.com/authors/frank-herbert/")


def test_parse_book_page_direct_links_and_sizes() -> None:
    links = OceanOfPdfConnector.parse_book_page(BOOK_HTML, "https://oceanofpdf.com/x")
    assert links["epub"].endswith(".epub")
    assert links["pdf"].endswith(".pdf")
    sizes = OceanOfPdfConnector.parse_book_sizes(BOOK_HTML)
    assert sizes["pdf"] == int(2.1 * 1024 * 1024)
    assert sizes["epub"] == int(952 * 1024)


def test_search_resolves_direct_downloads() -> None:
    def handler(req: httpx.Request) -> httpx.Response:
        if "oceanofpdf.com" in str(req.url) and "?s=" in str(req.url) or str(req.url).startswith("https://oceanofpdf.com/?"):
            return httpx.Response(200, text=SEARCH_HTML)
        return httpx.Response(200, text=BOOK_HTML)

    conn = OceanOfPdfConnector(max_resolve=1)
    results = conn.search("Dune", "Frank Herbert", client=_client(handler))
    direct = [r for r in results if not r.needs_browser]
    assert direct and all(r.download_url.startswith("https://media.oceanofpdf.com/") for r in direct)
    assert {r.format for r in direct} == {"epub", "pdf"}


def test_search_gated_book_falls_back_to_needs_browser() -> None:
    def handler(req: httpx.Request) -> httpx.Response:
        if str(req.url).startswith("https://oceanofpdf.com/?"):
            return httpx.Response(200, text=SEARCH_HTML)
        return httpx.Response(200, text=GATED_BOOK_HTML)

    conn = OceanOfPdfConnector(max_resolve=1)
    results = conn.search("Dune", "Frank Herbert", client=_client(handler))
    gated = [r for r in results if r.title == "Dune"]
    assert gated and all(r.needs_browser for r in gated)
    assert all(r.download_url.startswith("https://oceanofpdf.com/authors/") for r in gated)


def test_score_prefers_correct_author_and_tolerates_typos() -> None:
    good = EditionCandidate("Ocean of PDF", "Dune", ["Frank Herbert"], "en", "", "epub", None, "https://x/d.epub")
    wrong = EditionCandidate("Ocean of PDF", "Dune: The Battle of Corrin", ["Brian Herbert"], "en", "", "epub", None, "https://x/b.epub")
    assert score_candidate("Dune", "Frank Herbert", good) > score_candidate("Dune", "Frank Herbert", wrong)
    assert score_candidate("Dunne", "Frank Herbrt", good) > 0.45


def test_query_variants_split_by_author() -> None:
    variants = query_variants("Dune by Frank Herbert")
    assert ("Dune", "Frank Herbert") in variants


def test_search_endpoint_returns_ocean_results_ranked(tmp_path: Path) -> None:
    payload = {"_items": []}

    def handler(req: httpx.Request) -> httpx.Response:
        url = str(req.url)
        if "memoryoftheworld" in url:
            return httpx.Response(200, json=payload)
        if url.startswith("https://oceanofpdf.com/?"):
            return httpx.Response(200, text=SEARCH_HTML)
        return httpx.Response(200, text=BOOK_HTML)

    def mock_http() -> httpx.Client:
        return httpx.Client(transport=httpx.MockTransport(handler), follow_redirects=True)

    app = create_app(
        settings=ServerSettings(pairing_token="secret-token", data_dir=tmp_path),
        http_client_factory=mock_http,
    )
    client = TestClient(app)
    res = client.get("/v1/search", params={"q": "Dunne", "author": "Frank Herbrt"}, headers=HEADERS)
    assert res.status_code == 200
    body = res.json()
    ocean = [r for r in body["results"] if r["source"] == "Ocean of PDF"]
    assert ocean, body
    assert ocean[0]["title"] == "Dune"
    assert ocean[0]["download_url"].endswith((".epub", ".pdf"))


def test_ocean_transfer_is_allowlisted_and_completes(tmp_path: Path) -> None:
    """Regression: Ocean of PDF downloads used to die with 403 (domain not in
    the server allowlist) and the create call blocked for the whole download."""
    import io
    import time
    import zipfile

    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as zf:
        zf.writestr("mimetype", "application/epub+zip")
        zf.writestr("META-INF/container.xml", "<container/>")
    epub_bytes = buf.getvalue()

    def handler(req: httpx.Request) -> httpx.Response:
        return httpx.Response(200, content=epub_bytes, headers={"content-type": "application/epub+zip"})

    def mock_http() -> httpx.Client:
        return httpx.Client(transport=httpx.MockTransport(handler), follow_redirects=True)

    app = create_app(
        settings=ServerSettings(pairing_token="secret-token", data_dir=tmp_path),
        http_client_factory=mock_http,
    )
    client = TestClient(app)
    created = client.post(
        "/v1/transfers",
        headers=HEADERS,
        json={
            "idempotency_key": "ocean-dune-epub",
            "source": "Ocean of PDF",
            "title": "Dune",
            "authors": ["Frank Herbert"],
            "format": "EPUB",
            "download_url": "https://media.oceanofpdf.com/files/Dune.epub",
        },
    )
    assert created.status_code == 202, created.text
    job = created.json()
    for _ in range(100):
        if job["state"] in ("ReadyOnServer", "Failed", "NeedsBrowser", "Cancelled"):
            break
        time.sleep(0.02)
        job = client.get(f"/v1/transfers/{job['job_id']}", headers=HEADERS).json()
    assert job["state"] == "ReadyOnServer", job
    dl = client.get(f"/v1/transfers/{job['job_id']}/file", headers=HEADERS)
    assert dl.status_code == 200
    assert dl.content == epub_bytes
