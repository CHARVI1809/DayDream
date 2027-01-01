## Phase 2 v2: Short, Action-First Image Prompts

**Problem:** The Station Zero prompts were 1000-1300 characters. About 90% was
style text, setting text and full character descriptions, and the actual
action came at the very end. FLUX schnell reads only about the first 256
tokens, so the action and the last character were often cut off. One image
(Day 8) also printed garbled text ("SILASS 09 UNIT 99") because the prompt
said "stamped with Silas's ID code".

**Change:**
- The LLM now writes only a camera `shot` and ONE sentence `scene` per chapter:
  the single most important visual moment. The chapter text carries the rest.
- The script builds the final prompt, action first:
  `<shot>: <scene, with a short visual tag after each character name>. <setting tag>. <style tag>. Vertical 9:16 mobile wallpaper.`
- Story bible has new fields: `visual_tag` per character, `setting_tag`,
  `style_tag`. Older bibles still work (tags are derived as a fallback).
- Scenes: max two characters, no readable text, numbers or labels.
- New flags: `--no-llm` (no API calls, beat used as the scene) and
  `--rebuild` (re-assemble from saved scenes after editing tags).
- Phase 1 now asks for the tags and warns about beats that contain
  text-like words.

**Result (tests on sample data):** prompts are 420-580 characters, the action is
in the first ~200 characters, and each named character gets an inline tag.

**Still true:** the model may ignore size differences and some small details.
Check a few images before using all your daily quota.
