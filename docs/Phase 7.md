## Phase 7 — Lock Screen Integration

**Goal:** Make the app set the current day's chapter image as the phone's
real lock screen wallpaper, not just show it inside the app.

### Method
- Used `WallpaperManager.setBitmap(bitmap, null, true, FLAG_LOCK)` so only
  the lock screen changes and the home screen wallpaper is untouched.
- Declared the `SET_WALLPAPER` permission in `AndroidManifest.xml`. It is a
  normal permission, so there is no runtime prompt.
- The wallpaper is set automatically when the app opens, once per unlocked
  day. The last day set is stored in `SharedPreferences`
  (`last_wallpaper_day`) so reopening the app does not repeat the work.
- The call is wrapped in try/catch. On failure the error is logged under
  the tag `DayDream` and the app keeps working.
- Added a "Set as lock screen" button and a persistent status line under
  the chapter title, so the result can be checked and re-triggered.

### Results
- Status line showed "Lock screen set for Day 15" and the emulator's lock
  screen displayed the chapter image after locking and waking it.
- The emulator showed Day 15 of 15 because its saved start date was more
  than 14 days old. This is the date logic clamping to the final day.

### Conclusion
The core product idea works: the lock screen now shows the current
chapter of the story.

### Learnings for later phases
- A Toast is too brief to verify anything. A persistent on-screen status
  line is much easier to debug with.
- Layout content near the bottom can hide under the system bars. Keep key
  controls near the top and add system bar padding.
- A corrupted Gradle cache can cause a build failure
  (`no implementation for ...CompilationService`). Clearing the Gradle
  caches and cleaning the project fixed it.
- Testing other days needs a debug start-date override (planned for
  Phase 9), since clearing app data also resets the story to Day 1.
