# DayDream: Change Log and Lessons (Story Quality and Image Prompts)

This file records what changed in the story engine after Phases 0-10, and why.
Keep it in `docs/`. It replaces the earlier version of this file.

## 1. Where things stand

| Part | Status |
|---|---|
| Python story engine (Phases 0-4) | Done |
| Android app (Phases 5-9) | Done, tested on emulator |
| Genre picker with several stories (Phase 10) | Written, not yet confirmed running |
| Story 1, Mystery: "Station Zero" | Images done, ready to package |
| Story 2, Nature: "The Canopy of Hope" | Images checked (all 15 days), ready to package |
| Story 3, Fantasy: "The Memory Thief" (replaces the old Fantasy) | Images in progress |

Free tiers only. No billing is enabled anywhere.

## 2. Story generation changes (`generate_story_bible.py`)

**Goal:** stronger stories, and stories that are easy to draw.

New fields in the story bible:
- `central_question`, `protagonist_arc`, `antagonist`
- `recurring_clues` (name, first day, payoff day, meaning)
- per character: `visual_tag` (looks, 8-18 words, no numbers, includes hair colour and style for humans) and `image_name` (a plain phrase like "the woman")
- `setting_tag` and `style_tag`
- per chapter: `act`, `beat` (short visual action for the image), `text` (60-80 words for the reader), `quote` (one-line caption)

Rules in the prompt:
- Act structure: setup, rising, midpoint twist, crisis, climax, resolution.
- Every chapter except the last ends on a hook.
- Beats contain no readable text, labels, stamps, numbers or ID codes.
- At most 2 characters per beat. Clue objects are large in the foreground.
- No physical contact (grab, lift, carry, hug). Use reaching, looming, chasing or standoffs.
- The last beat shows the story's payoff.

Checks (warnings only): missing fields, numbers in tags, bad clue days, clue missing from its beat, text-risk words, text length outside 40-110 words, missing quotes, missing midpoint.

Changes made later:
- **Hair colour** is now required in `visual_tag` for human characters, because the image model changes unstated features between pictures.
- **Fixed a missing closing quote** in the JSON example inside the prompt.
- **JSON mode:** Gemini is forced to return valid JSON (`response_mime_type="application/json"`).
- **Retries:** if the JSON is still broken, the script retries up to 3 times and saves the raw output to `last_bad_output.txt`.
- `--review` makes one extra editor-style call that prints advice only.

## 3. Image prompt changes (`generate_image_prompts.py`)

**Problem found:** the old prompts described the whole chapter, so the action was buried. About 90% of each prompt was boilerplate.

**Fix:**
- The LLM writes only a camera `shot` and ONE `scene` sentence (the key moment, at most 35 words).
- Code builds the final prompt, action first:
  `<Shot>: <scene with (visual_tag) after each character>. <setting_tag>. <style_tag>. Vertical 9:16 mobile wallpaper.`
- Prompts are about 350-740 characters.
- The scene writer describes the finished picture like a caption: where things are (foreground, left, right, above), body positions, and relative size. Example: "a huge steel hand hangs open above the man, who stares up with one arm raised".
- Character names are replaced with `image_name`, because the model prints names as garbled text.
- `--rebuild` rebuilds prompts from saved shot/scene pairs with no API calls, so hand edits to scenes are kept.
- `--no-llm` builds prompts from beats only.

**Bug found and fixed (name swapping):** a character named "High Constable Mara" had the ordinary word "high" swapped for her description, for example "holding a locket *the armored knight* in his hand". Fixes:
- Title words (High, King, Constable, Sir, Master and others) are no longer treated as names.
- First and last names match only with their exact capital letter. Only the full name matches in any case.

Validation prints: prompt lengths, text-risk words, leftover character names, chapters where a character in the text is missing from the image, and the final scene next to the story ending.

## 4. Image generation changes (`generate_images.py`)

- Model: Cloudflare `flux-1-schnell`. Output is square, cropped to 896x1592. Cropping is the default.
- `--steps` (1-8, default 8). More steps usually follow the prompt a bit better but cost about twice as much as 4 steps. If quota is tight, use `--steps 4`.
- `--days 1 2 15` generates only those days. `--force` regenerates existing images.
- **`--force` overwrites with no backup.** Copy a good image elsewhere first.
- Tried and removed: `--variants` and an automatic backup (not needed, you can just rerun a day).

## 5. Cloudflare free quota

- Free allocation: 10,000 neurons per day. It resets at 00:00 UTC, which is 5:30 AM IST.
- Cloudflare's pricing: 4.80 neurons per 512x512 tile plus 9.60 neurons per step.
- My early estimate (about 96 neurons per image at 8 steps) did not match real use, and the quota ran out after many retries. Check the Workers AI usage page in the dashboard for the real cost.
- Retry policy: rerun a day at most once, and only for a clear error.

## 6. What we learned about flux-1-schnell

| Finding | What to do |
|---|---|
| Names, codes and labels are drawn as garbled text ("SILASS 09 UNIT 99") | Never put names in prompts. Use `image_name`. |
| It cannot draw one subject holding, lifting or carrying another (Day 9 of Station Zero failed even at 8 steps) | Draw a reach, a loom or a standoff instead. |
| It ignores numeric sizes | Use words: huge, tiny, towering. |
| Small objects render vaguely | Put a key object large in the foreground. |
| Unstated features change between images (hair colour, faces, masks) | Put hair and key clothing in the `visual_tag`. Faces will still vary; don't spend quota on that. |
| Mentioning another object near a glowing orb can draw it inside the orb ("light illuminating his mask" drew a skull mask inside the orb) | Keep prompts about orbs simple: "a large smooth cyan glowing orb". |
| A "cracked orb" can come out as a planet-like globe, and explosions can come out static | Accept it, or rerun once. |
| Setting tags with place words ("cobblestone alleyways") appear in every prompt, even indoor scenes | Keep `setting_tag` generic (architecture, mist, lanterns). |
| Long prompts bury the action | Action first, keep prompts short. |
| Maps, ledgers and labels tempt the model to draw writing | Describe them as glowing lines or objects, never writing. |

## 7. Hand edits by story

**Station Zero (Mystery)**
- Fixed typos, added the pocket watch to Day 4, and removed an ID code from the Day 8 beat.
- Day 1 and Day 2: Silas added to the images.
- Day 9: the grab scene became a reach/loom scene.
- Day 15: wide shot of the escape pod over the burning station, no characters.

**The Canopy of Hope (Nature)**
- Fixed plot holes: the golden seed now comes from the amber pod (Day 11) and is used in Day 14 and the ending; the supplies lost on Day 9 are explained; continuity fixes on Days 6 and 8.
- Added hooks on Days 3, 11 and 14.
- Day 10: cradling the spirit changed to kneeling beside it (no contact).
- Tags got commas, and Kael became "tiny".
- Scene edits: Day 5 (Kael added), Day 9, Day 15 (wide sunrise shot).
- Day 11 and Day 14 images were regenerated for the seed and the healing moment.

**The Memory Thief (Fantasy)**
- Day 11: the locket now works as an optical prism (matching Day 7). The ending says the clockwork is halted, not destroyed.
- Day 4: the silver raven dagger is now at Mara's belt. The dagger's payoff moved to Day 10.
- Day 14: added an active threat (the collapsing vault) and Mara's defeat.
- Tags got "woman" for Lyra and Mara so the model draws them correctly.
- Day 1: removed the word "mask" from the scene so the orb stays clean.
- Day 15: wide view of orbs rising over the city, no characters.

## 8. Workflow for each new story

1. Archive the previous story first. The scripts resume from `output/`, so skipping this mixes two stories.
2. `python generate_story_bible.py --genre "<genre and premise>" --mood "<mood>" --chapters 15 --review`
3. Paste the bible and the review to be checked and patched by hand.
4. Save as `output/story_bible.json`, then `python generate_image_prompts.py`. Check the prompts and the REVIEW list before spending image quota.
5. `python generate_images.py` (add `--steps 4` if quota is tight). Look at each image once; rerun a day at most once.
6. `python package_story.py`
7. `python archive_story.py --name <name> --android-assets "F:\DayDream\android-app\app\src\main\assets"`
8. Rebuild the app and check the picker.

## 9. Next steps

1. Finish the Memory Thief images (Days 2-8 and 15 still to check). Use the chosen versions: Day 9 first-batch version, Day 11 `day_118`, Day 13 `day_138`.
2. Package and archive Station Zero (`mystery`), The Canopy of Hope (`nature`) and The Memory Thief (`fantasy2`).
3. Rebuild the app and check the genre picker. Keep the old `fantasy` folder until the new one is confirmed better, then remove it.
4. Fill the Results placeholder in `docs/phase-10.md`.
5. Take screenshots or a short demo video for the README and resume.
6. Optional: a fourth genre (Cyberpunk or the lamplighter idea).
