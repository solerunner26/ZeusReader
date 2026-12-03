
## UI rule
- All UI work must load the zeus-sunset-design skill first (.agents/skills/zeus-sunset-design) and follow design/sunset/DESIGN.md + design/sunset/zeusreader-sunset-mockup.html (owner-approved, Nov 2026). It overrides generic design skills.
- Stormlight v4 (.agents/skills/stormlight-design, design/screens) is SUPERSEDED — do not use it for new work.

## Design checks
- `.claude/skills/ui-ux-pro-max` (MIT, Next Level Builder) is installed: use `python3 -I .claude/skills/ui-ux-pro-max/scripts/search.py "<query>" --stack jetpack-compose` for Compose rules (stable keys in lazy lists, state hoisting, no emoji-as-icons). Sunset DESIGN.md still wins on look and feel.
- `.claude/skills/modern-web-guidance` (GoogleChrome) is installed. The app is native Compose, so apply its platform-independent rules (accessibility, text scale, contrast, motion, dismiss). Last audit: `docs/DESIGN-AUDIT-modern-web-guidance-v0.11.1.md`.

## Token-efficient working (adapted from drona23/claude-token-efficient)
- Read a file before editing it; don't re-read files you already have unless they changed.
- Thorough reasoning, concise output: no preambles, no recap of what you just did, no closing fluff.
- Skip files over 100 KB (snapshots, fonts, dictionaries, APKs) unless the task needs them.
- Don't guess APIs, versions or flags — check the code or the jar (`javap`) first.
- Prefer `rg`/`grep -n` + targeted `sed -n` ranges over reading whole large files.
- Compile with `:app:compileDebugKotlin -q` while iterating; run the full gate only before committing.

## Project map (saves exploration)
- Build (Linux): `cd android && ANDROID_HOME=/opt/android-sdk bash ./gradlew :app:uiCheck :app:lintDebug :app:assembleDebug --console=plain --max-workers=4`
- Snapshots: `./gradlew :app:recordRoborazziDebug --tests '*ZeusSnapshotMatrixTest*'` → `android/app/src/test/snapshots/sunset/` (git-ignored).
- Release: GitHub Actions `release-apk.yml` → run with `workflow_dispatch` input `tag` (e.g. `v0.11.0-private`); signing key `android/app/zeus-debug.keystore` (shared on purpose so in-app updates install).
- Theme tokens: `ui/theme/` (no raw `Color(0x`/`.dp`/`.sp` elsewhere — `ZeusTokenGuardTest`).
- Readers (`:reader` process): `ui/reader/` — `ZeusPdfViewer` (PDF pages), `ZeusTextViewer` (EPUB + PDF Book mode), `ReaderFrame` (shared chrome), `WordBubble`, `PageTurn`, `RelayTranslationDelegate`.
- Text cleanup for Hindi/Gujarati PDFs: `text/IndicText.kt`. Book titles: `ui/library/BookMetadata.kt` (`BookDetailsStore`).
- Quotes: `ui/passages/` — `QuoteRing`, `ArtCards` (share designs), `QuoteCards` (sharing).
- Boundaries: SLUM connector / `relay/` / `sync/` / `data/` belong to Antigravity — change only with the owner's OK.

## Security
- Server: API docs off unless `ZEUS_EXPOSE_DOCS=1`; per-IP limit `ZEUS_RATE_LIMIT_PER_MIN` (default 120); `ZEUS_MAX_CONCURRENT_TRANSFERS` (3). Relay: no CORS unless `ALLOWED_ORIGINS`; `RATE_LIMIT_PER_MIN`; headers in `relay/src/security.ts`.
- Account passwords: PBKDF2 via `account/PasswordHasher.kt` — never store or log plaintext.
