# DayDream

*Let your screen tell you a story.*

DayDream is an Android app that turns your lock screen into a 15-day
visual story. Each day a new chapter unlocks and the day's AI-generated
artwork becomes your lock screen wallpaper. After the last day you can
browse the whole story in a gallery.

Current story: **The Sun-Forge Arcana** (Lyra Sunstrider and Pip).

## How it works

The AI work is done in advance, offline. The app itself makes no AI or
network calls. It reveals one chapter per real calendar day.

```
Story engine (Python, run once)                Android app (Kotlin)
-------------------------------                --------------------
1. Story bible      (Gemini LLM)               6. Date-gated reveal
2. Image prompts    (Gemini LLM)               7. Sets lock screen wallpaper
3. Images           (Cloudflare flux-1-schnell) 8. Gallery, reader, summary
4. Package into story_package/  ------------->  9. Debug day override (demo)
                                 (copied into app assets)
```

## Repository layout

```
DayDream/
├── story-engine/     Python scripts, Phases 0-4
├── android-app/      Kotlin + Jetpack Compose app, Phases 5-9
└── docs/             One write-up per phase (phase-0.md ... phase-9.md)
```

## Tech stack

- Story text: Gemini API (`google-genai`), models `gemini-3.6-flash` and
  `gemini-3.5-flash-lite`, free tier
- Images: Cloudflare Workers AI, `flux-1-schnell`, free tier
- App: Kotlin, Jetpack Compose, `WallpaperManager`, `SharedPreferences`

## Running the story engine

```bash
cd story-engine
pip install -r requirements.txt
# .env needs GEMINI_API_KEY, CLOUDFLARE_ACCOUNT_ID, CLOUDFLARE_API_TOKEN
python generate_story_bible.py --genre Fantasy --mood Adventure --chapters 15
python generate_image_prompts.py
python generate_images.py
python package_story.py
```

Copy `output/story_package/` into
`android-app/app/src/main/assets/story_package/`.
Each script resumes where it left off if it stops on a free-tier limit.
Never commit `.env`.

## Running the app

1. Open `android-app` in Android Studio.
2. Run it on an emulator or a phone with USB debugging.
3. On first launch the start date is saved and Day 1 is shown.

## Demo script (about 3 minutes)

1. Tap **Day 1** in the Debug row. Show the chapter, then lock the phone
   to show the wallpaper.
2. Tap **Next** a few times. The chapter and lock screen change.
3. Open **Gallery**. Show unlocked thumbnails and locked future days.
   Tap a thumbnail to read that chapter.
4. Go back and tap **Complete**. Open Gallery again to show the summary
   with characters and ending.

## Limitations

- One pre-generated story; no in-app genre or mood choice yet
- Characters are not always perfectly consistent between images
  (flux-1-schnell has no reference-image support)
- Wallpaper is set when the app is opened, not in the background
- Android only

## Future work

- Choose genre and mood in the app, with live generation
- Daily background wallpaper updates (WorkManager)
- Reference-image consistency (IP-Adapter or similar)
- Branching story choices and hidden collectibles
- iOS version

## Phases

| Phase | What it does |
|---|---|
| 0 | Art style and character consistency test |
| 1 | Story bible generation |
| 2 | Image prompt generation |
| 3 | Image generation |
| 4 | Packaging for the app |
| 5 | Android UI shell |
| 6 | Date-gated reveal |
| 7 | Lock screen wallpaper |
| 8 | Gallery, reader and summary |
| 9 | Debug day override and demo polish |
