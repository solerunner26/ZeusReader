# Notes for Antigravity — v0.9.0 (branch `claude/jolly-cori-h91uzt`)

The owner approved three small changes outside `ui/` for this release. Everything else is in `ui/` and `Navigation.kt`.
No change to the SLUM connector, relay, sync, Room schema, importer, dictionary/ or the EPUB engine.

## 1. `ml/MlKitTranslationService.kt` — translation was effectively broken
- **Before:** every sentence created a new ML Kit translator and checked/downloaded the model, so a chapter took minutes.
- **Now:** one warm `Translator` per language, model check/download once (mutex, 3-minute timeout).
- Two new interface methods with default bodies, so existing fakes still compile:
  - `isLanguageReady(target)`
  - `translateManyFromEnglish(texts, target)`

## 2. `translation/TranslatedReadingEngine.kt` — failures were cached forever
- **Before:** a failed sentence (offline, model missing) was stored in the cache as its English text, forever.
- **Now:**
  - Translation runs as one batch (server first if preferred, then on-device).
  - Failed sentences are shown in English and counted in `TranslatedPassageResult.failedCount` (default 0).
  - A passage is cached only when every sentence succeeded.
- The `ON_DEVICE_MLKIT` engine id was bumped `mlkit_v1` → `mlkit_v2`, so old poisoned cache rows are ignored.
- Test added: `failedSentencesAreShownInEnglishButNeverCached`.

## 3. `reader/pdf/MuPdfDocumentSession.kt` — new read-only `wordAt()`
- `PdfSession.wordAt(pageIndex, nx, ny)` (default `null`) returns the word under a page point, with its sentence and normalized bounds.
- Used by the tap-a-word bubble. Existing functions are unchanged.
- `sentenceAround()` was added to the companion object and is unit-tested.

## Online books (UI only)
- `OnlineAcquisitionScreen` now groups results per book, asks for the format and auto-downloads when ready.
- It keeps its own history and cleared-records list in SharedPreferences `zeus_online_history` (see `ui/online/OnlineFormats.kt`).
- The ViewModel is unchanged. If the connector later supports format filtering on the server, `pickEdition()` is the place to hook in.

---

# v0.10.0 — Zeus PDF viewer (owner-approved)

The PDF reader now has its own viewer (`ui/reader/ZeusPdfViewer.kt`); MuPDF only renders pixels and reports letters.
- **Layouts:** Scroll (continuous, default) or Pages, switched in Appearance → PDF layout. The setting is stored in `zeus_reader_feel`.
- **Zoom:**
  - Pinch is a smooth visual zoom while the fingers are down, then re-lays out on release (one frame, `requestScrollToItem`).
  - Double-tap zooms to 2.5×.
  - When zoomed, a sharp tile covers the visible region.
  - Low-res placeholders show while pages load.
  - The viewer keeps its own bitmap LRU (≤ 96 MB / heap÷6).
- **Text on the page:**
  - Tap a word to open the meaning bubble.
  - Long-press selects (drag to extend; teardrop handles adjust).
  - Selection toolbar: copy, 4 highlight inks, quote, translate, listen.
  - Search marks show on every page.
- **Highlights on exact letters** are stored in `HighlightEntity.locatorJson` as `{"kind":"zeus_pdf_mark_v1",...}`, so there is no Room change. Older highlights still list in the Highlights sheet.

## New read-only functions in `reader/pdf/MuPdfDocumentSession.kt`
- `pageSize(i)`
- `renderRegion(i, outW, outH, l, t, r, b)` (white background, not cached)
- `pageText(i)` → `PdfPageText`, with `charAt`, `wordRange`, `textBetween`, `lineBoxes` and `sentenceAt`; unit-tested in `PdfPageTextTest`.

Existing functions are unchanged.

## `PdfReaderViewModel`
- `loadPage()` no longer renders a bitmap when not in reflow mode, because the viewer draws pages itself.
- `goToPage()` emits on `pageJumps`.
- `viewerPageChanged()` records the page without re-rendering.

---

# v0.11.0 — notes for Antigravity

- **Relay (needs your deploy):** `relay/src/index.ts` gets a new `POST /v1/ai/translate` endpoint.
  - Request: `{sentences[], target: hi|gu, book_title, context_before}`.
  - It uses `runWorkersAi` (Gemini when `GEMINI_API_KEY` is set, otherwise Workers AI) and returns an aligned `translations[]`, cached in KV for 60 days.
  - The app's `RelayTranslationDelegate` calls it in batches of 8 sentences. Until it is deployed the app gets 404, pauses AI for 30 minutes and falls back to ML Kit.
  - Nothing else in the relay changed. It is **not deployed**.
- **Signing:** `android/app/zeus-debug.keystore` is now committed and used by every build, including CI.
  - Mismatched keys were why in-app updates failed with "App not installed".
  - Build release APKs with this key from now on.
- **No `data/` changes:** corrected book titles/authors are stored in the UI layer (`ui/library/BookMetadata.kt`, prefs `zeus_book_details`). They come from embedded EPUB OPF / PDF info metadata, a cleaned file name, or the reader's "Edit details".
- **New package `text/IndicText.kt`** cleans Hindi/Gujarati PDF text: it drops U+FFFD/PUA glyphs, reorders pre-base i-matra and drops orphan marks. It is applied in `PdfPageText.textBetween`, `sentenceAround` and the reflow/translation text.
- **EPUB:** opens in the Zeus text viewer by default. Readium is kept and is used for "Publisher's original layout" in Appearance.
- **Volume keys** default to off, with a one-time reset. The reader top bar has a mute button, and page sounds respect silent mode.
