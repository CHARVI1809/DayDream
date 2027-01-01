# 🌙 DayDream

*Let your screen tell you a story.*

DayDream is an Android app that turns your lock screen into a 15-day visual
story. Every day a new chapter unlocks, and that day's AI-generated artwork
becomes your lock screen wallpaper. After the last day, the whole story can be
browsed in a gallery.

It combines generative AI (text and images) with a
native Android app, built entirely on free tiers.

## 💡 Why this project

Lock screens are something people look at dozens of times a day, but the
wallpaper never changes meaning. DayDream makes it a slow, daily story:
one picture and a few lines per day, so the story plays out over 15 days
in the moments you already pick up your phone.

## ✨ Features

- **15-day story**, one chapter per real calendar day, with a locked future
- **Lock screen wallpaper** set automatically from the day's artwork
- **Chapter reader** with the chapter text and a one-line quote
- **Gallery** of all unlocked days, with locked placeholders for future ones
- **Completion summary** with the central question, the characters and the ending
- **Several genres** in one app, with separate progress for each story
- **Works offline**, because the app makes no network or AI calls
- **Debug controls** (Prev, Next, Complete, Day 1) for testing and demos, shown only in debug builds

## 📚 Bundled stories

| Genre | Title | Premise |
|---|---|---|
| Mystery | Station Zero: Frozen Echoes | Two survivors uncover what happened in a buried arctic research station |
| Nature | The Canopy of Hope | A botanist and a moss spirit try to heal a dying sky-forest |
| Fantasy | The Memory Thief | A thief steals glowing memory orbs to find his own erased past |

## ⚙️ How it works

All AI work is done in advance by a Python story engine. The app only reads
the finished story from its own assets and reveals one chapter per day.

```
Story engine (Python, run once per story)          Android app (Kotlin)
------------------------------------------         --------------------
1. Story bible      (Gemini)                       6. Story picker
2. Image prompts    (Gemini + code)                7. Reveals one chapter per day
3. Images           (Cloudflare flux-1-schnell)    8. Sets the lock screen wallpaper
4. Package the story ------------------------>     9. Gallery, reader, summary
5. Copy it into the app's assets
```

## 🗺️ Project structure

```
DayDream/
├── story engine/        Python scripts
│   ├── generate_story_bible.py     Step 1: story and chapters
│   ├── generate_image_prompts.py   Step 2: one image prompt per chapter
│   ├── generate_images.py          Step 3: images via Cloudflare
│   ├── package_story.py            Step 4: bundle text and images
│   ├── archive_story.py            Step 5: copy into the app, clear output/
│   └── requirements.txt
├── android-app/         Kotlin + Jetpack Compose app
│   └── app/src/main/assets/stories/<story>/
│        ├── story_package.json
│        └── images/day_01.png ... day_15.png
└── docs/                Notes on each phase and what changed
```

## 🧰 Tech stack

| Area | Technology |
|---|---|
| Story text | Gemini API (`google-genai`), free tier |
| Images | Cloudflare Workers AI, `@cf/black-forest-labs/flux-1-schnell`, free tier |
| Story engine | Python 3, `requests`, `python-dotenv`, `pillow` |
| App | Kotlin, Jetpack Compose, `WallpaperManager`, `SharedPreferences` |

## 🧠 Design decisions

- **Generate offline, ship finished stories.** The app never calls an AI model.
  It is free to run, works without internet, and every user sees a story that
  was checked by hand first.
- **Free tiers only.** Both the text and the image services run within free
  daily limits, so the scripts save progress and resume if a limit is hit.
- **One image model per story.** Mixing models makes a story look inconsistent,
  so every picture in a story comes from the same model.
- **Human review in the loop.** The story bible and the prompts are read and
  patched by hand before spending image quota.

## 🚀 Setup

### 🐍 Story engine

1. Install Python 3 and the packages:
   ```
   cd "story engine"
   pip install -r requirements.txt
   ```
2. Create a `.env` file in the same folder. Never commit this file.
   ```
   GEMINI_API_KEY=your_key
   CLOUDFLARE_ACCOUNT_ID=your_account_id
   CLOUDFLARE_API_TOKEN=your_token
   ```
3. Make a story. Archive the previous one first, because the scripts resume from `output/`.
   ```
   python generate_story_bible.py --genre "Mystery" --mood "Suspense" --chapters 15 --review
   python generate_image_prompts.py
   python generate_images.py
   python package_story.py
   python archive_story.py --name mystery --android-assets "F:\DayDream\android-app\app\src\main\assets"
   ```
   Check `output/story_bible.json` and `output/image_prompts.json` before
   generating images, since images use up the daily free quota.

### 📱 Android app

1. Open the `android-app` folder in Android Studio.
2. Run it on an emulator or a phone with USB debugging.
3. Pick a story. The start date is saved and Day 1 is shown.

The app needs the `SET_WALLPAPER` permission, which is already in the manifest.

## 🎬 Demo

1. Pick a story. In the debug row, tap **Day 1**, read the chapter, then lock
   the phone to show the wallpaper.
2. Tap **Next** a few times to see the chapter and lock screen change.
3. Open the **Gallery**. Unlocked days show thumbnails, and future days are locked.
4. Tap **Complete** and open the Gallery again to see the summary.
5. Go back, choose **Change story** and open another genre.

## ⚠️ Limitations

- Stories are pre-generated, not created live in the app.
- The image model cannot keep a character's face identical between pictures.
- Some actions, such as grabbing or lifting, cannot be drawn reliably.
- The wallpaper is set when the app is opened, not in the background.
- Android only.

## 🔮 Future work

- Choose a genre and mood inside the app and generate a story on demand
- Set the wallpaper automatically each day in the background
- A reference-image model for more consistent characters
- More genres and longer stories
