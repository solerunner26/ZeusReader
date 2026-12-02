# ADR 0003: Versioned two-way sync

## Status

Accepted.

## Context

Passages, folders, and tags must move between devices without silent last-write-wins data loss. The original client always sent `base_version = 0`, ignored returned records/conflicts, and omitted tombstones.

## Decision

Clients persist authoritative per-record server versions and an incremental `since_ms` cursor for each backend. Sync uploads local changes with their base versions, applies server records (including tombstones), pages with `next_since_ms`, and surfaces stale writes as conflicts on the server rather than overwriting them.

## Consequences

A fresh client can converge with the server, deletes propagate, and concurrent edits are retained for resolution instead of disappearing.
