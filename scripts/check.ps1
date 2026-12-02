$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot

Write-Host "== Android =="
Push-Location "$Root\android"
.\gradlew.bat :app:uiCheck :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestKotlin --console=plain
Pop-Location

Write-Host "== Server =="
Push-Location "$Root\server"
python -m pytest -q
Pop-Location

Write-Host "== Relay =="
Push-Location "$Root\relay"
npm ci
npm run typecheck
npm test
Pop-Location

Write-Host "All checks passed."
