# Design audit with Modern Web Guidance — v0.11.1

The skill `modern-web-guidance` (GoogleChrome, Apache-2.0) is installed in `.claude/skills/modern-web-guidance`.

It is written for websites (HTML/CSS/JS). ZeusReader is native Android (Jetpack Compose), so its
platform-independent rules were applied and translated to Compose:
- accessibility
- respect OS text scale
- colour/contrast
- typography and line length
- motion and reduced motion
- dialog dismiss
- status announcements

| # | Guidance rule | Finding | Fix | Where |
|---|---|---|---|---|
| F1 | Text contrast ≥ 4.5:1 (WCAG 1.4.3) | Reader secondary text at 50–70 % ink failed: Sepia 2.7–4.6:1, Day 3.3:1 | One token `ReaderInk.SECONDARY = 0.72` (≥ 4.9:1 on all 5 themes) | `ui/theme/ReaderInk.kt`, `ZeusTextViewer` page number, translate view, PDF hint |
| F2 | Close dialogs with the platform's back/dismiss gesture | Quote focus view and on-page text selections ignored Back | `BackHandler`: Back puts the card back / clears the selection first | `QuoteRing.kt`, `ZeusPdfViewer.kt`, `ZeusTextViewer.kt` |
| F3 | Announce status changes to assistive tech | Translate progress/failure, offline-pack results, online status, word meaning were silent for TalkBack | Polite live regions | `TranslatedReadingOverlay`, `VocabularyScreen`, `OnlineAcquisitionScreen`, `WordBubble` |
| F4 | Comfortable touch targets | Selection handles were 22 dp | 44 dp touch area (visual unchanged) | both viewers |
| F5 | Expose toggle state (aria-pressed) | Mute button and active reader tools didn't say on/off | `stateDescription` / `selected` | `ReaderChrome.kt` |
| F6 | Respect OS text scale; no fixed heights that clip text | Word bubble capped text at 1.6× and clipped at 2× | Cap removed; bubble height grows with font scale | `WordBubble.kt` |
| F7 | Keep lines readable (≈ ≤ 80 characters) | Reflowed EPUB/Book-mode lines spanned the full tablet width | Measure capped at 640 dp, centred | `ZeusTextViewer.kt`, `ZeusSizes.readingMeasure` |
| F8 | Give users control of auto-moving content | Onboarding slides kept auto-advancing after you touched them | Auto-advance stops at the first touch (already off with Reduce Motion) | `JourneyScreens.kt` |

**Already compliant (no change needed):**
- Headings are marked on screen and section titles.
- Decorative loops stop under Reduce Motion / the Motion switch.
- Bottom sheets and the word bubble close on outside tap and Back.
- Chips expose `selected`.
- Light/dark themes are supported.
- Snapshot tests check touch targets at 2× text.

**Tests added:** `DesignGuidanceTest`
- contrast on every reader theme;
- Back closes the quote view;
- Back clears a selection before leaving the screen;
- onboarding pauses after a touch.

`ReadingMeasureTest` checks lines ≤ 640 dp on a 1000 dp screen. Full suite: 862 tests, 0 failures; lint has 0 errors.

## Manual test checklist
1. **Sepia / Day theme:**
   - open a book in Translate: the "Tip…" line and the English under each sentence are clearly readable;
   - in Pages layout, the page number at the bottom is readable.
2. **Quotes ring:** tap the front card to open it, then press Back → it goes back to the ring (the app doesn't exit).
3. **Reader:** long-press a word to select it, then press Back → the selection clears. Press Back again → leaves the book.
4. **Selection handles:** drag the blue dots; they should be easy to grab.
5. **TalkBack** (Settings → Accessibility):
   - the mute button says "Page sounds on/off";
   - an active tool says "On";
   - translate progress and an Offline-packs download result are read out automatically.
6. **Settings → Display → Font size:** set it to the largest, then tap a word → the bubble grows and shows the whole meaning and translation.
7. **Tablet or landscape:** in an EPUB, lines stay a comfortable width, centred.
8. **First run / onboarding** (clear app data, or a fresh install): touch the screen → the slides stop moving by themselves.
