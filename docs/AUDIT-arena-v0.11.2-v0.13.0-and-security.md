# Audit: arena branch v0.11.2 → v0.13.0, plus security pass (Dec 2026)

Branch audited: `arena/afc458cc-zeusreader` (19 commits after 44b1f06, head 9efa14c).
CI at 9efa14c: Android unit/lint/screenshots, Python server tests, relay typecheck and tests, and release are all green.
Releases v0.11.2, v0.11.3, v0.12.0 and v0.13.0 exist with an APK and a `.sha256` each. v0.11.2 was released from 739ef87, not d327865.

Verdicts: **VERIFIED** (claim true) · **BUG** · **RISK** · **OVERCLAIMED** (release notes say more than the code does) · **FAKE** (none found).

## v0.11.2
| Claim | Verdict | Where |
|---|---|---|
| DataStore multi-process serializer bridge | VERIFIED | `reader/prefs/MultiProcessPreferences.kt` |
| Robolectric fallback store | VERIFIED | same file (`Build.FINGERPRINT` check) |
| TIFF IFD loop guard | VERIFIED | `TiffGuard` (visited set) |
| Server packaging fix | VERIFIED | `server/pyproject.toml:30` |
| room-testing deps | VERIFIED | `android/app/build.gradle.kts:166,184` |

## v0.11.3
| Claim | Verdict | Where |
|---|---|---|
| Fuzzy title/author ranking | VERIFIED | `server/spike/provider.py:300-357`, used in `main.py` search |
| Async transfers (202 + thread) | VERIFIED; RISK: threads were unbounded (fixed now) | `server/app/main.py` `_run_transfer_async` |
| Download allowlist per redirect hop, size cap | VERIFIED | `_validate_provider_url`, `MAX_REDIRECTS`, `MAX_DOWNLOAD_BYTES` |
| Typo correction loop | RISK: many slow sequential retries (now capped at 3) | `main.py` search |
| Indic-safe search | **BUG**: `[^a-z0-9\s]` strips all Hindi/Gujarati, so Indic titles score 0 | `normalize_search_text` (server), `normalizeSearchText` (relay) |
| Same scoring on server and relay | OVERCLAIMED: SequenceMatcher vs bigram Dice; JS `split(",",2)` truncates | `provider.py` vs `relay/src/validate.ts` |
| Settings backup survives "Clear data" | OVERCLAIMED: the backup lives in the same app storage; per-keystroke writes back up half-typed URLs; a blanked token gets restored | `OnlineAcquisitionViewModel.kt:66-107` |
| OceanofPDF connector | Not reviewed (policy — see below) | |

## v0.12.0
| Claim | Verdict | Where |
|---|---|---|
| Metadata enrichment never overwrites user edits | VERIFIED | `LibraryDao.updateWorkEnrichment` CASE/COALESCE (113-128) |
| Weekly enrichment throttle | VERIFIED | `LibraryViewModel` 154-160 |
| Open Library best match | **BUG**: asks for 3 results, always takes `docs[0]` | `BookCoverAndMetadataExtractor.kt:190` |
| Secure accounts | **BUG (fixed now)**: one SHA-256 round, username as salt, no lockout | `account/UserAccount.kt` |
| Reset needs username + mobile | RISK: both are on the device, so anyone holding the phone can reset | `UserAccount.kt resetPassword` |
| Start-up gate Register→Login→Onboarding→Mascot→Home | VERIFIED; RISK: existing users are forced to register; forgetting username and mobile = only "clear data" (loses library) | `Navigation.kt:145-151` |
| 11 mascots with signature items | **BUG**: griffin uses `sig_pegasus`; 10 signature items for 11 species; test misses it | `mascot/Mascot.kt:34` |
| Shop prices and counts (31 items) | VERIFIED | `Mascot.kt` |
| Sparks from reading minutes | VERIFIED | `Mascot.kt:92-99` |
| "Server URL/token carry over" | OVERCLAIMED: the legacy token is discarded — this is why the SLUM link broke | release notes vs `OnlineAcquisitionViewModel` |
| "Idle farming cannot mint Sparks" | OVERCLAIMED: any open-reader time from 5 s to 6 h counts | `ReadingTimeStore` |
| "Ready for .glb models" | OVERCLAIMED: no 3D loader exists | |
| Not disclosed | Room entities and the +50 finished-book bonus are absent | |

## v0.13.0
| Claim | Verdict | Where |
|---|---|---|
| New tokens `ZeusType.mascot`, `navCenter` | VERIFIED | `ZeusType.kt:45`, `ZeusSpacing.kt:70` |
| Mascot tab and bottom nav | VERIFIED | `Navigation.kt:168,258,360,405`; `HomeScreen.kt:120,163,250` |
| Vocabulary mastery by interval | VERIFIED | `LibraryEntities.kt:313`, `VocabularyScreen.kt:217` |
| Home Sparks counter | RISK: `remember { MascotStore(context) }` shows stale Sparks | `HomeScreen.kt:248` |
| Legacy bottom bar | dead code | `Navigation.kt:547` |

Other checks: the offline dictionary DB has only 10 lemmas and 24 bilingual rows, which is why lookups come back empty. androidTest exists but has never run on a device.

## Security pass — what was found and fixed

| # | Vulnerability | Severity | Fix |
|---|---|---|---|
| S1 | **Live relay accepts the public token `zeus-dev-pairing-token`** (`/v1/slum/status` returns 200). The repo code is fail-closed, so the deployed Worker is stale or has no `ZEUS_TOKEN` secret. | Critical | **Owner action** (not done — production): `npx wrangler secret put ZEUS_TOKEN` with a long random value, then `npx wrangler deploy`, then paste the same token in the app's server settings. |
| S2 | Account passwords: single SHA-256 with the username as salt; no lockout | High | `account/PasswordHasher.kt`: PBKDF2-HMAC-SHA256, 120k iterations, random 16-byte salt, constant-time compare; old hashes are verified once and upgraded on login. Lockout after 5 misses, 30 s doubling to 15 min. Test: `PasswordSecurityTest`. |
| S3 | Avatar picker copied any file of any size | Medium | 8 MB cap, must decode as an image, temp file then rename (`saveAvatarImage`). |
| S4 | Server exposes `/docs`, `/redoc` and `/openapi.json` (full API map) | Medium | Off unless `ZEUS_EXPOSE_DOCS=1`. |
| S5 | No rate limiting (server or relay) | Medium | Per-IP one-minute window: server `ZEUS_RATE_LIMIT_PER_MIN` (120), relay `RATE_LIMIT_PER_MIN` (120) → 429 + `Retry-After`. The relay limit is per isolate; add a Cloudflare WAF rate-limit rule for a hard global limit. |
| S6 | Relay CORS `Access-Control-Allow-Origin: *` | Medium | No CORS by default (the app isn't a browser); opt-in exact https origins via `ALLOWED_ORIGINS`. |
| S7 | No security headers | Low | nosniff, `X-Frame-Options: DENY`, `no-referrer`, `no-store`, CSP `default-src 'none'`, CORP, HSTS (relay). |
| S8 | Unbounded transfer threads; search retries unbounded | Medium (DoS) | `ZEUS_MAX_CONCURRENT_TRANSFERS` (3) semaphore; max 3 corrected retries; `q` max 300 chars. |
| S9 | Relay errors could leak internals | Low | Top-level catch returns `{"detail":"Internal error"}`. |
| S10 | Relay dev dependencies: 13 advisories (2 critical: vitest/tinypool) | Medium (dev only) | wrangler 4.170, vitest 5.1.2, workers-types 5. 3 high remain in `ws` inside wrangler's local dev server; nothing in the deployed Worker. Server deps: pip-audit clean. |
| S11 | Release APKs are debug builds (debuggable) | Medium | Not changed: switching to the minified `benchmark`/release type needs an on-device smoke test (R8 vs Readium/MuPDF/Hilt). Recommended next. |
| S12 | Pairing token stored as plaintext in SharedPreferences, plus a backup copy | Low | Not changed (`ui/online` settings belong to Antigravity's SLUM area); recommend EncryptedSharedPreferences/Keystore. |

Checked and OK: no real secrets in git history (the RSA hit is a Dart docs example; the debug keystore is intentionally shared); the Android WebView has JavaScript off; no token or password logging; `allowBackup=false`; no cleartext traffic; server SQL is parameterised; server token auth is fail-closed and constant-time; there is no server debug mode (no `reload=True` or debug flags).

## Not done for policy/ethics reasons
- **OceanofPDF connector**: it distributes copyrighted books without permission. Not verified, improved or deployed.
- **Restoring the SLUM shadow-library link**: diagnosed only (S1 plus the token mismatch). Not redeployed.
- **No live production changes** (Cloudflare secret or deploy) without the owner running them.
