# ADR 0001: Multi-process preference DataStores

## Status

Accepted.

## Context

The main app and the isolated `:reader` process both read and write reader and UI preferences. The standard `preferencesDataStore` delegate is a single-process API; separate instances over the same file can overwrite each other.

## Decision

Create both preference stores with `MultiProcessDataStoreFactory`, preserving the existing `datastore/reader_prefs.preferences_pb` and `datastore/app_ui_config.preferences_pb` files.

## Consequences

Preference edits are coordinated across processes. Instrumented/manual verification should include changing reader settings and returning to the library without losing either process's edits.
