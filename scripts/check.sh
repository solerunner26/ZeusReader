#!/usr/bin/env sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)

echo "== Android =="
(cd "$ROOT/android" && ./gradlew :app:uiCheck :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestKotlin --console=plain)

echo "== Server =="
(cd "$ROOT/server" && python -m pytest -q)

echo "== Relay =="
(cd "$ROOT/relay" && npm ci && npm run typecheck && npm test)

echo "All checks passed."
