# Contributing to ZeusReader

## One-time setup

```bash
git config core.hooksPath .githooks
```

The pre-commit hook runs the relevant Android UI, Python, or relay checks for staged files.

## Local checks

Cross-platform entry point:

```bash
./scripts/check.sh          # macOS/Linux/Git Bash
make check                  # same, via Make
```

PowerShell:

```powershell
./scripts/check.ps1
```

| Area | Command |
| --- | --- |
| Android | `cd android && ./gradlew :app:uiCheck :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestKotlin` |
| Instrumented tests | `cd android && ./gradlew :app:connectedDebugAndroidTest` (device/emulator required) |
| Server | `cd server && python -m pytest -q` |
| Relay | `cd relay && npm ci && npm run typecheck && npm test` |

Roborazzi screenshot baselines under `android/app/src/test/snapshots/` are committed for the settings matrix. The sunset matrix is recorded deliberately; do not delete baselines to make a failing screenshot test pass—review the PNG diff and record intentionally when the UI change is expected.

## Branches and releases

- Do not commit directly to `main` unless instructed.
- Version bumps live in `android/app/build.gradle.kts`.
- To publish an APK, run the `release-apk` GitHub Actions workflow with a tag such as `v0.11.2-private`, or push a matching `v*` tag.
- Release assets must include the APK and its `.sha256` file.

## Secrets

Never commit production signing keys, pairing tokens, Cloudflare credentials, GitHub tokens, or API keys. The relay token is installed with `wrangler secret put ZEUS_TOKEN`; the FastAPI token is supplied through `ZEUS_PAIRING_TOKEN`.
