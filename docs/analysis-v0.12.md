# ZeusReader — improvement analysis (v0.12)

Verdict: the app is feature-rich; the biggest wins now are polish, trust and
retention, not more screens.

## Highest value next
1. **Real 3D companion models** — commission/licence 11 low-poly `.glb` mascots
   and swap the Compose stage for SceneView/Filament on the same socket data.
2. **Dictionary depth** — the bundled dictionary DB is still a 10-word seed;
   ship a real English→English/Hindi/Gujarati dataset so Words feels magical.
3. **Backup/restore** — one-tap export of library DB + settings to a file, so a
   lost phone never loses the reading history (and pairs with the new account).
4. **Reading insights** — weekly chart, "you read fastest in the evening",
   per-book speed/ETA on Home; data already exists in ReadingTimeStore.
5. **Search quality** — cache Ocean/MOTW results on the relay for 24h and add
   "more like this author" shelves; searches feel instant the second time.
6. **Words tab** — add Word-of-the-Day push, streak flame per word family, and
   export cards; reviews should also grant a small Spark bonus (already wired
   through reading-day Sparks).
7. **Onboarding** — after mascot choice, offer "import your first book" (file,
   online search, sample book) so minute one ends with reading, not settings.
8. **Reliability** — token-guard/CI already strong; add an in-app "connection
   doctor" that pings relay → server → SLUM and explains failures in plain
   words for non-technical users.
9. **Performance** — cover cache size cap + LRU, and pre-warm the reader for
   the top Continue-Reading book.
10. **Accessibility** — TalkBack labels on the mascot stage/wardrobe and a
    high-contrast e-ink pass for the new screens.
