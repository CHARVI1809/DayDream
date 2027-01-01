"""
Phase 1 — Story Bible Generation

Calls the Gemini API to generate a complete Story Bible (title, characters,
setting, world rules, ending, art style, central question, antagonist,
recurring clues) plus a chapter outline for a DayDream story, and saves it
as JSON for Phase 2 to consume.

Each chapter has a short visual "beat" (used for the image), a ~60-80 word
"text" (shown in the app's reader), and a one-line "quote" (shown under the
wallpaper).

Usage:
    python generate_story_bible.py --genre Fantasy --mood Adventure --chapters 15
    python generate_story_bible.py --genre Mystery --mood Survival --chapters 15 --review

--review makes one extra API call in which the model acts as a strict editor
and lists weak chapters. It only prints advice; it never changes the file.

Requires:
    pip install google-genai python-dotenv
    A .env file with GEMINI_API_KEY=your_key_here

Note: this uses the new `google-genai` SDK (the old `google-generativeai`
package is deprecated). If you installed the old package earlier, uninstall
it first: pip uninstall google-generativeai
"""

import argparse
import json
import os
import re
import sys
from pathlib import Path

from dotenv import load_dotenv
from google import genai
from google.genai import types

# ---------------------------------------------------------------------------
# Config
# ---------------------------------------------------------------------------

OUTPUT_DIR = Path(__file__).parent / "output"
OUTPUT_FILE = OUTPUT_DIR / "story_bible.json"

# Google's Gemini lineup deprecates models frequently — if this model name
# stops working, the error message from the API will name the current
# replacement. Just swap the string below; nothing else needs to change.
MODEL_NAME = "gemini-3.6-flash"

PROMPT_TEMPLATE = """You are a creative writer designing a {chapters}-day visual novel story for an app called DayDream, where each day the user sees one new AI-generated image continuing the story, plus a short passage of text.

Genre: {genre}
Mood/theme: {mood}

Generate a Story Bible in JSON format with this exact structure:

{{
  "title": "...",
  "central_question": "the one dramatic question the whole story asks, answered only at the end (e.g. 'Who is draining the sun-forge's fire, and why?')",
  "characters": [
    {{"name": "...", "description": "physical appearance, clothing, distinguishing features, and an explicit SCALE/SIZE anchor relative to a human (e.g. 'fox-sized, no taller than knee-height on an adult'). Be very specific and consistent.", "visual_tag": "8-18 words: ONLY the most recognisable visible features (main clothing colours, one distinctive item, species or build, AND hair colour and style for any human character, since image models change unstated features between pictures). NO numbers, heights or measurements. This short tag is what the image model actually sees, so make it vivid and unmistakable.", "image_name": "a plain generic phrase used INSTEAD of the name in image prompts, e.g. 'the young woman', 'the tall man', 'the giant robot', 'the fox spirit'. Image models print character names as garbled text on the picture, so names must never reach them. Make it unique per character.""}}
  ],
  "protagonist_arc": "what the hero WANTS, the flaw or fear that holds them back, and how overcoming it decides the ending",
  "antagonist": "who or what opposes the hero. It must be either one of the characters listed above (so it can appear in images) or a drawable environmental force",
  "recurring_clues": [
    {{"name": "a concrete, drawable object", "first_day": 2, "payoff_day": 11, "meaning": "what it turns out to mean"}}
  ],
  "setting": "a detailed description of the world/location, consistent visual elements, time period",
  "world_rules": "any magic systems, technology rules, or constraints that must stay consistent",
  "ending": "how the story concludes, and how it answers the central question",
  "art_style": "a consistent visual style description for a VERTICAL 9:16 mobile wallpaper composition (do not describe it as 16:9 or landscape)",
  "setting_tag": "6-12 words: the place in a nutshell, for use inside every image prompt",
  "style_tag": "8-14 words: the look (lighting, colour palette, mood), for use inside every image prompt",
  "chapter_outline": [
    {{"day": 1, "act": "setup", "title": "a short, evocative chapter title (3-6 words)", "beat": "one sentence describing the single visible action or moment in this chapter's image", "text": "60-80 words of vivid prose for this chapter", "quote": "one memorable line, max 12 words"}}
  ]
}}

Story structure requirements:
- chapter_outline must contain exactly {chapters} entries, day 1 through day {chapters}.
- Give each chapter an "act" value from: "setup", "rising", "midpoint", "crisis", "climax", "resolution". Use roughly: first 20% of days = setup; next 30% = rising; one midpoint chapter near the halfway mark containing a TWIST that changes how the hero understands the central question; next 25% = crisis, ending at the hero's lowest point; the final days = climax then resolution.
- Day {chapters} must be a true ending that answers the central_question and pays off the protagonist_arc. Do not simply compress a longer story; plan for this exact length.
- Include 3 or 4 recurring_clues. Each clue must be a concrete object that can be DRAWN. It must appear in the beat of its first_day chapter and again in the beat of its payoff_day chapter, and ideally once in between. The payoff must change what the clue means.
- There must be real opposition: the antagonist acts against the hero in several chapters, not just at the end.
- Every chapter except the last must END its "text" on a hook: a new question, a threat, or a surprise that makes the reader want the next day. The last chapter's text ends with emotional closure.

Chapter requirements:
- "beat" is for the IMAGE. It must describe a SPECIFIC, VISUALLY DISTINCT physical action or event — something happening, not a static state. AVOID beats like "the trio stands before X" or "they look out at Y together" — these render as generic group-portrait poses that make consecutive chapters visually indistinguishable. Prefer clear physical action: reaching, climbing, striking, falling, discovering, fleeing, building, breaking — a decisive moment with visible motion, even in a quiet scene.
- Beats must contain NO readable text, labels, stamps, numbers, ID codes, screens with words, or writing of any kind (image models draw these as garbled gibberish). Show at most TWO characters in a beat. When a clue object appears in a beat, make it large and in the foreground.
- Image models cannot reliably draw two subjects physically holding each other (grabbing, lifting, carrying, hugging). Prefer beats built on reaching, looming, chasing, standoffs or one character's solo action. If such contact is essential to the story, write it so a tight close-up of the hand and the object it grips can show it.
- The characters shown in a beat are the ones physically present in that moment. If a main character takes part in the moment, put them in the beat (at most two). The chapter's "text" must stay consistent with the beat: do not describe a character standing right there if the beat leaves them out; they may speak off-screen or be mentioned instead.
- The LAST chapter's beat must show the story's PAYOFF, the image a reader would remember as the ending (for example the place burning, the lost object returned, the gate opening), not a quiet portrait. A wide, dramatic composition is best and characters are optional.
- "text" is for READING. 60-80 words, vivid and concrete, third person, past tense. It must describe the same moment as the beat (so it matches the wallpaper) and may add what the characters feel, hear or say. Include one short line of dialogue from a named character in most chapters. Only use characters from the characters list.
- "quote" is a single line (max 12 words): either a line of dialogue from this chapter or a caption in the chapter's mood. It is shown under the wallpaper.
- Each chapter's title must be short (3-6 words) and evocative, like a real chapter title (e.g. "The Chasm Leap", "Sora Awakens"), not a restatement of the beat.
- Vary the TYPE of moment across chapters — mix close-up character moments, wide establishing shots, mid-action beats, and quiet character-interaction beats.
- Character descriptions must include an explicit scale anchor, not just a numeric measurement alone.
- art_style must specify a vertical 9:16 composition, never landscape/16:9.
- Only output the JSON object. No markdown code fences, no commentary, no preamble.
"""

REVIEW_PROMPT_TEMPLATE = """You are a strict story editor. Below is a {chapters}-chapter story bible for a daily visual novel (one chapter per day). Judge it honestly.

Check: (1) does every chapter move the plot forward, (2) is there a real midpoint twist, (3) does the ending answer the central_question, (4) are the recurring clues planted and paid off in the listed chapters, (5) does the antagonist act before the climax, (6) do consecutive chapters feel different, (7) does each chapter except the last end on a hook.

Output ONLY a JSON object, no fences, in this exact structure:
{{"verdict": "one honest sentence", "ending_answers_question": true, "weak_chapters": [{{"day": 3, "problem": "one sentence", "fix": "one sentence"}}]}}
List at most 5 weak chapters, worst first. If everything is solid, use an empty list.

Story bible:
{bible_json}
"""


def build_prompt(genre: str, mood: str, chapters: int) -> str:
    return PROMPT_TEMPLATE.format(genre=genre, mood=mood, chapters=chapters)


def call_gemini(prompt: str) -> str:
    api_key = os.getenv("GEMINI_API_KEY")
    if not api_key:
        sys.exit("ERROR: GEMINI_API_KEY not found. Add it to a .env file in this folder.")

    client = genai.Client(api_key=api_key)
    response = client.models.generate_content(
        model=MODEL_NAME,
        contents=prompt,
        # JSON mode: the model is forced to return valid JSON (fixes unescaped quotes).
        config=types.GenerateContentConfig(response_mime_type="application/json"),
    )
    return response.text


def clean_json_text(raw_text: str) -> str:
    """Strip markdown code fences if the model added them despite instructions."""
    text = raw_text.strip()
    if text.startswith("```"):
        text = text.split("```", 2)[1]
        if text.startswith("json"):
            text = text[len("json"):]
    return text.strip().rstrip("`").strip()


def review_story_bible(story_bible: dict) -> None:
    """Optional: one extra call where the model acts as a strict editor. Advice only."""
    outline = story_bible.get("chapter_outline", [])
    prompt = REVIEW_PROMPT_TEMPLATE.format(
        chapters=len(outline),
        bible_json=json.dumps(story_bible, ensure_ascii=False),
    )
    print("\nRunning editor review (1 extra API call)...")
    try:
        raw = call_gemini(prompt)
        review = json.loads(clean_json_text(raw))
    except SystemExit:
        raise
    except Exception as e:
        print(f"  Review skipped: {e}")
        return

    print(f"  Verdict: {review.get('verdict')}")
    print(f"  Ending answers the central question: {review.get('ending_answers_question')}")
    weak = review.get("weak_chapters", [])
    if not weak:
        print("  No weak chapters flagged.")
    for w in weak:
        print(f"  - Day {w.get('day')}: {w.get('problem')}  ->  Fix: {w.get('fix')}")
    print("  (Advice only. Re-run Phase 1 if you want a different story.)")


def count_words(text: str) -> int:
    return len(text.split())


def validate_story_quality(data: dict) -> None:
    """Soft checks for the story-quality fields. Warnings only."""
    total = len(data["chapter_outline"])

    if not data.get("central_question"):
        print("WARNING: missing central_question.")
    if not data.get("antagonist"):
        print("WARNING: missing antagonist.")
    if not data.get("protagonist_arc"):
        print("WARNING: missing protagonist_arc.")

    for character in data.get("characters", []):
        tag = (character.get("visual_tag") or "").strip()
        if not tag:
            print(f"WARNING: character {character.get('name')!r} has no visual_tag.")
        if not (character.get("image_name") or "").strip():
            print(f"WARNING: character {character.get('name')!r} has no image_name; image models may print the name "
                  "as garbled text on the picture. Add one such as 'the woman' or 'the giant robot'.")
        if tag and re.search(r"\d", tag):
            print(f"WARNING: visual_tag for {character.get('name')!r} contains numbers; image models ignore them.")
    for key in ("setting_tag", "style_tag"):
        if not (data.get(key) or "").strip():
            print(f"WARNING: missing {key}.")

    text_risk = re.compile(r"\b(stamp\w*|label\w*|inscri\w*|engrav\w*|written|writing|reads|sign|code|id|number\w*|text|letters?)\b", re.IGNORECASE)
    for entry in data["chapter_outline"]:
        found = sorted({m.group(0).lower() for m in text_risk.finditer(entry.get("beat", ""))})
        if found:
            print(f"WARNING: day {entry.get('day')} beat has words that make image models draw text ({', '.join(found)}). Edit the beat by hand.")

    clues = data.get("recurring_clues") or []
    if not (3 <= len(clues) <= 4):
        print(f"WARNING: expected 3-4 recurring_clues, got {len(clues)}.")
    for clue in clues:
        first, payoff = clue.get("first_day"), clue.get("payoff_day")
        if not isinstance(first, int) or not isinstance(payoff, int):
            print(f"WARNING: clue {clue.get('name')!r} has non-integer first_day/payoff_day.")
        elif not (1 <= first < payoff <= total):
            print(f"WARNING: clue {clue.get('name')!r} has a bad day range ({first} -> {payoff}).")

    for entry in data["chapter_outline"]:
        day = entry.get("day")
        text = entry.get("text", "")
        words = count_words(text)
        if not text:
            print(f"WARNING: day {day} has no 'text'.")
        elif not (40 <= words <= 110):
            print(f"WARNING: day {day} text is {words} words (aim for 60-80).")
        if not entry.get("quote"):
            print(f"WARNING: day {day} has no 'quote'.")

    # Clues must be visible in the IMAGE, and images are built from the beat only.
    # So the clue's name must show up in the beat of its first_day and payoff_day.
    beats = {entry.get("day"): (entry.get("beat") or "").lower() for entry in data["chapter_outline"]}
    for clue in clues:
        words = [w for w in re.findall(r"[a-z]+", (clue.get("name") or "").lower()) if len(w) >= 4]
        for key in ("first_day", "payoff_day"):
            day = clue.get(key)
            beat = beats.get(day)
            if beat is not None and words and not any(w in beat for w in words):
                print(f"WARNING: clue {clue.get('name')!r} is not in the BEAT of day {day} ({key}), "
                      f"so it won't appear in that day's image. Edit the beat by hand.")

    acts = [entry.get("act") for entry in data["chapter_outline"]]
    if "midpoint" not in acts:
        print("WARNING: no chapter is marked as the 'midpoint'.")
    if acts and acts[-1] != "resolution":
        print(f"WARNING: last chapter act is {acts[-1]!r}, expected 'resolution'.")


def validate_story_bible(data: dict, expected_chapters: int) -> None:
    required_keys = {"title", "characters", "setting", "world_rules", "ending", "art_style", "chapter_outline"}
    missing = required_keys - data.keys()
    if missing:
        sys.exit(f"ERROR: Story Bible is missing required keys: {missing}")

    outline = data["chapter_outline"]
    if len(outline) != expected_chapters:
        print(f"WARNING: Expected {expected_chapters} chapters, got {len(outline)}. Continuing anyway.")

    missing_titles = [entry.get("day") for entry in outline if not entry.get("title")]
    if missing_titles:
        print(f"WARNING: These days are missing a chapter title: {missing_titles}")

    days = [entry.get("day") for entry in outline]
    expected_days = list(range(1, len(outline) + 1))
    if days != expected_days:
        print(f"WARNING: Chapter day numbers are not sequential 1..N: {days}")

    validate_story_quality(data)


def main():
    parser = argparse.ArgumentParser(description="Generate a DayDream Story Bible + chapter outline.")
    parser.add_argument("--genre", required=True, help="e.g. Fantasy, Cyberpunk, Sci-Fi, Nature, Mystery, Anime")
    parser.add_argument("--mood", required=True, help="e.g. Adventure, Hope, Romance, Survival, Exploration")
    parser.add_argument("--chapters", type=int, default=30, help="Number of chapters/days in the story (default: 30)")
    parser.add_argument("--review", action="store_true", help="Make one extra API call where the model critiques the story and flags weak chapters (advice only)")
    args = parser.parse_args()

    load_dotenv()

    print(f"Generating Story Bible — genre: {args.genre}, mood: {args.mood}, chapters: {args.chapters}")
    prompt = build_prompt(args.genre, args.mood, args.chapters)
    story_bible = None
    for attempt in range(1, 4):  # the model sometimes returns broken JSON; retry up to 3 times
        raw_response = call_gemini(prompt)
        try:
            story_bible = json.loads(clean_json_text(raw_response))
            break
        except json.JSONDecodeError as e:
            print(f"  Attempt {attempt}: output was not valid JSON ({e}).")
            Path("last_bad_output.txt").write_text(raw_response, encoding="utf-8")
    if story_bible is None:
        sys.exit("ERROR: 3 attempts gave invalid JSON. Raw output of the last one saved to last_bad_output.txt")

    validate_story_bible(story_bible, args.chapters)

    OUTPUT_DIR.mkdir(exist_ok=True)
    with open(OUTPUT_FILE, "w", encoding="utf-8") as f:
        json.dump(story_bible, f, indent=2, ensure_ascii=False)

    print(f"\nStory Bible saved to: {OUTPUT_FILE}")
    print(f"Title: {story_bible['title']}")
    print(f"Characters: {[c['name'] for c in story_bible['characters']]}")
    print(f"Chapters generated: {len(story_bible['chapter_outline'])}")
    print(f"Central question: {story_bible.get('central_question')}")

    if args.review:
        review_story_bible(story_bible)


if __name__ == "__main__":
    main()
