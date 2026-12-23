## Phase 8 — Gallery, Reader and Completion Summary

**Goal:** Let the user browse every unlocked chapter, read any chapter,
and see a summary when the story is finished.

### Method
- Added three screens in `MainActivity.kt`: Today, Gallery and Reader.
- Navigation uses simple Compose state plus `BackHandler`, with no extra
  Gradle dependency (reader -> gallery -> today).
- Gallery is a 3-column `LazyVerticalGrid`. Unlocked days show a thumbnail
  (decoded at 1/4 size with `inSampleSize` to save memory). Future days
  show a "Locked" placeholder.
- Reader shows the full image, chapter title and beat text for one day.
- Once the story is complete, the gallery shows a summary card with the
  characters and the ending, read from `story_package.json`.

### Results
- On Day 15 of 15 all thumbnails were unlocked, the summary card
  appeared, and tapping a thumbnail opened the reader with working Back.

### Conclusion
The app now covers the full loop: daily reveal, lock screen, and an
end-of-story gallery and summary.

### Learnings for later phases
- Locked-state behaviour can't be seen once the story is past Day 15.
  A debug day override (Phase 9) is needed to test it.
