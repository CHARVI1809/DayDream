## Phase 9 — Demo Polish: Debug Day Override

**Goal:** Make the date-gated app easy to test and demo without waiting
real days or clearing app data (which would also reset the story).

### Method
- The current day is now Compose state derived from the saved start date,
  so the screen updates immediately when the start date changes.
- Added a Debug row on the main screen with Prev, Next, Complete and
  Day 1 buttons. Each one rewrites the saved start date to
  `today - (day - 1) days`. "Complete" uses day total+1, which the
  existing logic treats as a finished story.
- The row only shows in debuggable builds, detected with
  `ApplicationInfo.FLAG_DEBUGGABLE`, so it needs no Gradle changes and
  does not appear in a release build.
- The lock screen wallpaper is set automatically whenever the day changes
  (once per day, tracked in `SharedPreferences`).

### Results
- Any day from 1 to Complete can be reached in one tap, which makes it
  possible to show locked gallery tiles, the lock screen changing, and
  the completion summary in a short demo.

### Conclusion
The app is now demonstrable end to end in a few minutes, even though the
real experience unfolds over 15 days.

### Learnings
- Date-driven features need a built-in way to fake time. Building it into
  the app was simpler and safer than changing the device clock.
