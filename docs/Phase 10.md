## Phase 10 — Genre Picker and Multiple Stories

**Goal:** Let the user choose a genre at the start and play a different
story for each choice, without live AI generation in the app.

### Method
- Story engine: added `archive_story.py`. After one full story is made
  (Phases 1-4), it archives the working files under `stories/<name>/`,
  copies the app package into the Android assets as
  `assets/stories/<name>/` (tagging its genre), and clears `output/` so
  the next genre starts clean.
- App: stories are discovered by listing `assets/stories/`. A picker
  screen shows each story's cover (Day 1 image), genre, title and
  chapter count.
- Progress is saved per story (start date per story id), so switching
  stories and coming back resumes where you were.
- The selected story is remembered. "Change story" returns to the picker.
- The lock screen marker is now `<storyId>:<day>`, so switching stories
  on the same day number still updates the wallpaper.

### Results
- (Fill in after testing: which genres were generated and what the
  picker looks like.)

### Conclusion
The user chooses a genre first and then gets that story, which matches
the original product flow. The stories are still pre-generated offline.

### Learnings
- Resumable scripts read from `output/`, so each new story needs a clean
  `output/` or the old story's prompts are reused. Archiving solves this.
- Each genre costs about one day of free-tier quota.
