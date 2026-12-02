# ADR 0002: Verified private APK updates

## Status

Accepted.

## Context

The app checks GitHub Releases and can download an APK for an in-place update. Downloading executable code requires integrity and signer checks in addition to HTTPS.

## Decision

Release workflows publish `<apk>.sha256` beside the APK. The updater:

1. Compares semantic versions.
2. Downloads to a temporary file while computing SHA-256 and byte count.
3. Verifies size and the GitHub asset digest or published checksum when available.
4. Verifies the archive's package name and requires a signing-certificate match with the installed app.
5. Only then opens the Android installer.

Automatic update checks are throttled to once per 24 hours; manual checks remain available.

## Signing-key note

The current private builds use the repository's deliberately shared debug key so CI and local private builds can update one another. That key must be rotated and moved to protected CI secrets before any public distribution.
