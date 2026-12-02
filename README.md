# ZeusReader

ZeusReader is a private Android ebook reader for EPUB, PDF, image books, and sandboxed HTML. It includes an offline dictionary and vocabulary workflow, Hindi/Gujarati reading support, passages and quote cards, optional synchronization/backup, and optional online acquisition through either a self-hosted FastAPI server or a Cloudflare Worker relay.

## Components

| Path | Component |
| --- | --- |
| `android/` | Jetpack Compose Android app (Kotlin, Room, Hilt, Readium, MuPDF) |
| `server/` | Optional self-hosted FastAPI service |
| `relay/` | Optional Cloudflare Worker relay (D1 + KV/R2 + Workers AI) |
| `docs/api-contract.md` | Shared HTTP contract implemented by both backends |
| `docs/adr/` | Architecture decisions |
| `design/` | Product/design references |

## Quick start

### Android

Requirements: JDK 17 and Android SDK 37.

```bash
cd android
./gradlew :app:uiCheck :app:lintDebug :app:assembleDebug
```

On Windows use `gradlew.bat`. See `CONTRIBUTING.md` for the complete check matrix.

### FastAPI server

```bash
cd server
python -m venv .venv
. .venv/bin/activate          # Windows: .venv\Scripts\Activate.ps1
pip install -e '.[dev]'
ZEUS_PAIRING_TOKEN="$(python -c 'import secrets; print(secrets.token_urlsafe(32))')" python run_server.py
```

The server refuses to start without a non-default `ZEUS_PAIRING_TOKEN`. For local development only, `ZEUS_ALLOW_INSECURE_DEV_TOKEN=1` generates a temporary token and binds to localhost.

### Cloudflare relay

```bash
cd relay
npm ci
npx wrangler secret put ZEUS_TOKEN
npx wrangler d1 execute zeusreader-db --file=schema.sql
npm run typecheck
npm test
npm run deploy
```

There is no default pairing token in the app or either backend. Pair the Android app with your own server/relay URL and token.

## Releases

GitHub Actions workflow **Build & Publish Private APK Release** builds and tests the debug APK, publishes a versioned APK plus a `.sha256` checksum, and creates a GitHub Release. The in-app updater verifies the published checksum (when present) and requires the downloaded APK to use the same package name and a matching signing certificate before opening the installer.

## Security notes

- Never reuse the historical public development token; both backends reject it.
- Downloads are HTTPS-only and constrained by server-side allowlists/SSRF checks, size limits, magic-byte validation, and SHA-256 verification.
- Translations stay on-device by default. The private-server translation engine is an explicit per-book opt-in.
- ML Kit language packs are not downloaded silently; enable **Settings → Privacy & offline → Auto-download language packs** or download a pack manually. Automatic downloads require Wi-Fi.
- The bundled dictionary is intentionally a small seed dictionary; unsupported words use the configured translation fallback when permitted.

See `docs/api-contract.md`, `docs/adr/`, and `docs/releases/` for details.
