# ZeusReader backend API contract

Both the FastAPI server (`server/`) and Cloudflare relay (`relay/`) implement this contract. Authentication uses `Authorization: Bearer <pairing-token>` or `X-Zeus-Token: <pairing-token>` on every endpoint except an unauthenticated relay health response. Backends fail closed when no token (or the historical public development token) is configured.

## Health

`GET /health`

```json
{
  "status": "ok",
  "api_version": "1.0",
  "min_supported_client_api": "1.0",
  "ai_enabled": false
}
```

The relay additionally reports `runtime` and `token_configured`.

## Search

`GET /v1/search?q=<title>&author=<author>` (`author` optional)

Sources: Memory of the World, Ocean of PDF (`oceanofpdf.com`, direct files via
`media.oceanofpdf.com`), and — on the relay — Project Gutenberg (Gutendex).
Each result contains `source`, `title`, `authors`, `language`, `year`, `format`,
`byte_size`, `download_url`, a stable non-empty `idempotency_key`, a fuzzy
`score` in [0,1], and `needs_browser` (true when the provider gates the file
behind its book page; the transfer then ends in `NeedsBrowser` with a
`browser_url` instead of saving an HTML page as a book).

Results are ranked by fuzzy title/author similarity, so mistyped queries still
surface the right book. When nothing matches well, the backend retries with a
corrected query — Cloudflare Workers AI on the relay, the local Ollama model
on the FastAPI server when `ZEUS_AI_ENABLED=1`, otherwise deterministic local
variants ("Title by Author" splits, punctuation cleanup). A used correction is
reported as `corrected_query` plus a `Showing results for '...'` warning.
Responses contain `query`, `author`, `corrected_query`, `results`, and
`warnings`.

## Transfers

`POST /v1/transfers` accepts a transfer and returns HTTP `202`. Downloads run asynchronously; poll `GET /v1/transfers/{job_id}` until `state` is one of `ReadyOnServer`, `Failed`, `NeedsBrowser`, or `Cancelled`. Fetch the verified file from `GET /v1/transfers/{job_id}/file`; the response includes `X-File-Sha256` on the FastAPI server.

Supported states include `Queued`, `Downloading`, `Verifying`, `ReadyOnServer`, `NeedsBrowser`, `Failed`, and `Cancelled`.

Security requirements:

- HTTPS download URLs only.
- The FastAPI server applies its configured provider-domain allowlist to the initial URL and every redirect.
- The relay rejects credentials in URLs, non-default ports, localhost, private/link-local IPs, and internal host suffixes.
- Bodies are streamed or read with byte caps; files are checked against their declared format before becoming downloadable.

## Sync

`POST /v1/sync`

Request:

```json
{
  "since_ms": 0,
  "limit": 500,
  "records": [
    {
      "record_type": "Passage",
      "record_id": "...",
      "edition_id": "...",
      "payload_json": "{...}",
      "base_version": 1,
      "updated_at_ms": 123,
      "deleted_at_ms": null
    }
  ]
}
```

Response records carry authoritative `version` values. Writes with a stale `base_version` are reported in `conflicts` and are not silently overwritten. Soft deletes travel as records with `deleted_at_ms`. Page through results with `next_since_ms` until it is `null`.

## Backups

`POST /v1/backups` accepts `mode` (`data_only` or `full`), a valid JSON `manifest_json`, and base64 `payload_b64`. Payloads are size-limited and invalid base64/manifests are rejected.

## AI

- `POST /v1/ai/explain-passage`
- `POST /v1/ai/suggest-tags`
- Relay only: `POST /v1/ai/translate`

When AI is disabled or the model backend is unavailable, endpoints return an error rather than fabricated content.
