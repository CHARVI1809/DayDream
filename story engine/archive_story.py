"""
archive_story.py -- Phase 10 helper.

After you have generated one complete story (Phases 1-4), run this to:
  1. save the whole story under  stories/<name>/  (a safe archive), and
  2. optionally copy the app-ready package into the Android project's
     assets, as  assets/stories/<name>/ , tagged with its genre.

It then clears the working files in output/ so the NEXT genre starts
completely fresh (otherwise Phase 2 would resume the old story's prompts).

Usage:
    python archive_story.py --name cyberpunk --android-assets "F:\\DayDream\\android-app\\app\\src\\main\\assets"
"""

import argparse
import json
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).parent
OUTPUT = ROOT / "output"
ARCHIVE = ROOT / "stories"

# Working files/folders produced by Phases 1-4 that belong to one story.
ITEMS = ["story_bible.json", "image_prompts.json", "images", "story_package"]


def main():
    parser = argparse.ArgumentParser(description="Archive the finished story and reset output/ for the next genre.")
    parser.add_argument("--name", required=True, help="Short id for this story, e.g. fantasy, cyberpunk, mystery")
    parser.add_argument("--android-assets", default=None,
                        help="Path to android-app/app/src/main/assets (copies the package into stories/<name>/)")
    parser.add_argument("--keep", action="store_true", help="Copy instead of move (leave output/ untouched)")
    args = parser.parse_args()

    name = args.name.strip().lower().replace(" ", "_")
    package_dir = OUTPUT / "story_package"
    if not (package_dir / "story_package.json").exists():
        print("ERROR: output/story_package/story_package.json not found. Run package_story.py first.")
        sys.exit(1)

    # 1. Copy into the Android assets first, tagging the genre.
    if args.android_assets:
        dest = Path(args.android_assets) / "stories" / name
        if dest.exists():
            shutil.rmtree(dest)
        shutil.copytree(package_dir, dest)
        pkg_file = dest / "story_package.json"
        data = json.loads(pkg_file.read_text(encoding="utf-8"))
        data["genre"] = name.replace("_", " ").title()
        pkg_file.write_text(json.dumps(data, indent=2, ensure_ascii=False), encoding="utf-8")
        print(f"Copied app package to: {dest}")

    # 2. Archive the full working set.
    archive_dir = ARCHIVE / name
    if archive_dir.exists():
        print(f"ERROR: {archive_dir} already exists. Choose another --name or delete it first.")
        sys.exit(1)
    archive_dir.mkdir(parents=True)
    for item in ITEMS:
        src = OUTPUT / item
        if not src.exists():
            continue
        dst = archive_dir / item
        if args.keep:
            shutil.copytree(src, dst) if src.is_dir() else shutil.copy2(src, dst)
        else:
            shutil.move(str(src), str(dst))
    print(f"Archived story to: {archive_dir}")
    if not args.keep:
        print("output/ is now clear. You can generate the next genre.")


if __name__ == "__main__":
    main()
