## Story Quality Upgrade (Phase 1 v2)

**Goal:** Make the generated stories more interesting and easier to follow
from the wallpapers alone.

### What changed
- **Phase 1 prompt** now requires a central question answered at the end,
  a protagonist arc (want and flaw), an antagonist that acts before the
  climax, and a fixed act structure (setup, rising, midpoint twist,
  crisis, climax, resolution).
- **Recurring clues:** 3-4 drawable objects, each planted in one chapter
  and paid off in a later one. Because the clue appears in the chapter
  beat, it also appears in the image prompt and the wallpaper.
- **New per-chapter fields:** `text` (60-80 words of prose, ending on a
  hook) and `quote` (one line shown under the wallpaper). `beat` stays a
  short visual action used only for the image.
- **Soft validation:** warns on missing fields, wrong word counts, bad clue
  day ranges, a missing midpoint, or a last chapter that is not a
  resolution.
- **`--review` flag:** one extra API call where the model acts as a strict
  editor and lists weak chapters. It prints advice only.
- **Packaging and app:** `story_package.json` carries `text`, `quote`,
  `act` and `central_question`. The app shows the quote under the chapter
  title and the longer text in place of the beat. Older stories without
  these fields still work (the app falls back to the beat).

### Phase 2 and image generation
Unchanged. Image prompts are built from `beat`, so no extra image quota is
used.

### Cost
Same number of Phase 1 calls (plus 1 if `--review` is used). Output is
longer, so check the bible before spending image quota.
