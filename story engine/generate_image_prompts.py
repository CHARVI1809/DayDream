"""
Phase 2 -- Image Prompt Generation (v2: short, action-first prompts)

Why v2: long prompts that re-described every character and the whole setting
were ~90% boilerplate, with the actual action at the very END. FLUX schnell
reads only about the first 256 tokens, so the action (and the last character)
got cut off. v2 fixes this:

  1. The LLM writes only a camera "shot" and ONE sentence ("scene") showing the
     single most important visual moment of each chapter.
  2. This script (not the LLM) builds the final prompt, ACTION FIRST:

        <shot>: <scene, with a short visual tag after each character's name>.
        <setting tag>. <style tag>. Vertical 9:16 mobile wallpaper.

     Typical length is 350-600 characters, so nothing important is cut.

Character tags come from "visual_tag" in the story bible (short, no numbers).
If a bible has no tags, a tag is derived from the description as a fallback.
Likewise "setting_tag" and "style_tag" (fallback: shortened setting/art_style).

Chapters are processed in BATCHES (several chapters per API call) because
free-tier daily request quotas are tight. Progress is saved after every batch,
so a rerun skips days that already succeeded. If the daily quota is exhausted
the script stops immediately and tells you so.

Usage:
    python generate_image_prompts.py
    python generate_image_prompts.py --force            # redo everything
    python generate_image_prompts.py --no-llm           # no API calls: scene = beat
    python generate_image_prompts.py --rebuild          # re-assemble from saved scenes
                                                        # (after editing tags), no API calls
    python generate_image_prompts.py --input output/story_bible.json --output output/image_prompts.json

Requires:
    pip install google-genai python-dotenv
    A .env file with GEMINI_API_KEY=your_key_here (not needed for --no-llm/--rebuild)
"""

import argparse
import json
import os
import re
import sys
import time
from pathlib import Path

from dotenv import load_dotenv
from google import genai
from google.genai import errors as genai_errors

# ---------------------------------------------------------------------------
# Config
# ---------------------------------------------------------------------------

DEFAULT_INPUT = Path(__file__).parent / "output" / "story_bible.json"
DEFAULT_OUTPUT = Path(__file__).parent / "output" / "image_prompts.json"

# Gemini model names get deprecated often. Swap this one string if needed.
MODEL_NAME = "gemini-3.5-flash-lite"

DEFAULT_BATCH_SIZE = 5          # chapters per API call
REQUEST_DELAY_SECONDS = 3       # stay inside per-minute limits

MAX_PROMPT_CHARS = 750          # warn above this (about 180 tokens)

# Used by --no-llm, and as a rotation so consecutive images differ.
SHOT_CYCLE = [
    "Wide establishing shot",
    "Low angle shot",
    "Close-up",
    "Over-the-shoulder shot",
    "Dynamic action shot, mid-motion",
    "High angle shot",
    "Medium shot",
    "Side-profile close-up",
]

SCENE_PROMPT_TEMPLATE = """You are choosing the single best image for each chapter of a daily visual novel. Each image is one vertical phone wallpaper. The reader sees the chapter text separately, so the image does NOT need to tell the whole chapter. It only needs to show ONE clear, striking moment.

Characters (use these EXACT names; their appearance is added automatically, so do NOT describe how they look):
{characters_block}

For each chapter below, write:
- "shot": a camera framing, 2-5 words (e.g. "Low angle shot", "Extreme close-up", "Wide establishing shot", "Over-the-shoulder shot", "High angle shot", "Dynamic action shot"). Vary it across consecutive chapters.
- "scene": ONE sentence, at most 35 words, written like a photo caption describing the FINISHED picture (not the story). Say where things are: foreground, left, right, background, above, below.

Rules for "scene":
- Name every character who appears using their exact name from the list above (at least once each).
- Do NOT write any ID codes, serial numbers or labels on objects or characters.
- At most TWO characters per scene. One decisive physical action, visible at a glance.
- If a character takes part in the chapter's key moment (acts, reacts or is physically right there), include them, up to the limit of two. Keep the image consistent with the chapter text, so a reader who sees the picture does not feel a main character is missing.
- Describe body and object geometry explicitly, in present tense. Good: "a huge steel hand hangs open above the man, who stares up with one arm raised". Bad: "the robot attacks the man". Say what each subject is doing with their body, which way they face, and how big they are compared with each other (the robot towers over the man).
- Concrete nouns and verbs only. No backstory, thoughts, feelings or dialogue.
- Image models cannot reliably draw two subjects physically holding each other (grabbing, lifting, carrying, hugging, dragging). Avoid scenes that depend on such contact. Show them close together with a reaching hand, a looming pose, a chase or a standoff instead. If contact is essential, use a tight close-up so the hand and the thing it grips fill the frame.
- NO readable text, labels, stamps, numbers, ID codes, screens with words, or writing of any kind.
- Do not make a tiny object the main subject unless the chapter is about it; if it matters, place it large in the foreground.
- Mention the place only briefly, and only if it is essential to the moment.
- Do not invent new characters or props that are not in the chapter.

The story's ending (for the FINAL chapter only): {ending}

Chapters:
{chapters_block}

Output ONLY a JSON array, no markdown fences, no commentary, in this exact structure:
[
  {{"day": <int>, "shot": "...", "scene": "..."}},
  ...
]
One entry per chapter listed above, in the same order.
"""

# Words that make an image model try to draw writing. Warn if a scene has them.
TEXT_RISK_WORDS = re.compile(
    r"\b(stamp\w*|label\w*|inscri\w*|engrav\w*|written|writing|reads|sign|code|id|number\w*|text|letters?|screen displays?)\b",
    re.IGNORECASE,
)

GENERIC_FIRST_WORDS = {"unit", "the", "a", "an", "dr", "mr", "mrs", "ms", "captain", "chief", "lord", "lady",
                       "high", "low", "king", "queen", "prince", "princess", "sir", "dame", "master",
                       "general", "commander", "constable", "professor", "doctor", "old", "young", "great"}


# ---------------------------------------------------------------------------
# Tags (visual_tag / setting_tag / style_tag), with fallbacks for older bibles
# ---------------------------------------------------------------------------

def shorten_words(text: str, max_words: int) -> str:
    words = text.split()
    return " ".join(words[:max_words]).rstrip(",;:")


def derive_character_tag(description: str) -> str:
    """Fallback when a character has no visual_tag: drop measurements, keep ~16 words."""
    cleaned = re.sub(
        r"\b(?:standing|measuring|about|roughly)?\s*\d+(?:\.\d+)?\s*(?:feet|foot|ft|inches|inch|cm|centimeters?|meters?|m)\b[^,]*,?",
        "",
        description,
        flags=re.IGNORECASE,
    )
    cleaned = re.sub(r"\b(?:towering|standing)?\s*(?:nearly|well|easily)?\s*(?:a head|a foot)?\s*(?:above|over|taller than)\s+[A-Z]\w+,?", "", cleaned)
    cleaned = re.sub(r"\s+", " ", cleaned).strip()
    return shorten_words(cleaned, 16)


def get_character_tag(character: dict) -> str:
    return (character.get("visual_tag") or "").strip() or derive_character_tag(character.get("description", ""))


def get_setting_tag(story_bible: dict) -> str:
    tag = (story_bible.get("setting_tag") or "").strip()
    if tag:
        return tag
    first_sentence = re.split(r"(?<=[.!?])\s", story_bible.get("setting", "").strip())[0]
    return shorten_words(first_sentence, 14)


def get_style_tag(story_bible: dict) -> str:
    tag = (story_bible.get("style_tag") or "").strip()
    if tag:
        return tag
    return shorten_words(story_bible.get("art_style", ""), 18)


# ---------------------------------------------------------------------------
# Prompt assembly (this is the part that guarantees short, action-first prompts)
# ---------------------------------------------------------------------------

def display_name(character: dict) -> str:
    """
    What the IMAGE MODEL sees as the character's name. Names with digits or codes
    (e.g. 'Unit 09') make image models print garbled text on the picture, so a
    character can set "image_name" (e.g. 'the giant robot') to use instead.
    """
    return (character.get("image_name") or "").strip() or character["name"].strip()


def name_variants(character: dict) -> list:
    """Full name, plus first and last name when they are safe to match on their own."""
    real = character["name"].strip()
    variants = [real]
    parts = real.split()
    if len(parts) >= 2:
        for part in (parts[0], parts[-1]):
            if len(part) >= 3 and part.lower() not in GENERIC_FIRST_WORDS and not part.isdigit():
                variants.append(part)
    # longest first, so "Maeve Vance" wins over "Maeve"
    return sorted(set(variants), key=len, reverse=True)


ARTICLE_LEAD = r"(?:\b(?:the|a|an)\s+(?:(?:huge|giant|massive|towering|large|big|tall|small|young|old)\s+)?)?"


def apply_image_names(scene: str, characters: list) -> str:
    """
    Replace EVERY mention of a character's real name (full, first or last) with its
    image_name, if it has one. Image models draw names as garbled text on the picture
    ("MAEVE" on a panel, "UNITES" on a robot), so names should not reach the prompt.
    """
    for character in characters:
        alias = (character.get("image_name") or "").strip()
        if not alias:
            continue

        def swap(match, alias=alias):
            before = match.string[:match.start()].rstrip()
            at_sentence_start = before == "" or before.endswith((".", "!", "?", ":"))
            return alias[:1].upper() + alias[1:] if at_sentence_start else alias

        variants = name_variants(character)
        full = re.escape(character["name"].strip())
        singles = [re.escape(v) for v in variants if v != character["name"].strip()]
        # Full name matches in any case; first/last name only with their exact capital
        # letter, so a name part like "High" never replaces the ordinary word "high".
        names = full + (r"|(?-i:" + "|".join(singles) + r")" if singles else "")
        lead = ARTICLE_LEAD if alias.lower().startswith("the ") else ""
        scene = re.sub(lead + r"\b(?:" + names + r")\b", swap, scene, flags=re.IGNORECASE)
    return scene


def find_character_mentions(scene: str, characters: list) -> list:
    """
    Returns [(insert_position, character), ...] for the FIRST mention of each
    character in the scene. Matches the full name, else the first name (unless
    it is a generic word like 'Unit'). The tag goes right after the name, so a
    possessive reads "Silas (tag)'s hand".
    """
    mentions = []
    for character in characters:
        name = display_name(character)
        candidates = [name]
        parts = name.split()
        if (len(parts) >= 2 and parts[0].lower() not in GENERIC_FIRST_WORDS
                and not parts[0].isdigit() and not (character.get("image_name") or "").strip()):
            candidates.append(parts[0])

        for candidate in candidates:
            match = re.search(r"\b" + re.escape(candidate) + r"\b", scene, flags=re.IGNORECASE)
            if match:
                mentions.append((match.end(), character))
                break
    return mentions


def insert_character_tags(scene: str, characters: list) -> str:
    mentions = find_character_mentions(scene, characters)
    # Insert from the end so earlier positions stay valid.
    for position, character in sorted(mentions, key=lambda m: m[0], reverse=True):
        tag = get_character_tag(character)
        scene = scene[:position] + f" ({tag})" + scene[position:]
    return scene


def ensure_period(text: str) -> str:
    text = text.strip()
    return text if text.endswith((".", "!", "?")) else text + "."


def capitalize_first(text: str) -> str:
    text = text.strip()
    return text[:1].upper() + text[1:]


def assemble_prompt(story_bible: dict, shot: str, scene: str) -> str:
    shot = shot.strip().rstrip(":").strip()
    shot = shot[:1].upper() + shot[1:]

    scene = apply_image_names(scene.strip(), story_bible["characters"])
    tagged_scene = ensure_period(insert_character_tags(scene, story_bible["characters"]))

    tail_parts = [get_setting_tag(story_bible), get_style_tag(story_bible)]
    tail = " ".join(ensure_period(capitalize_first(p)) for p in tail_parts if p)

    return f"{shot}: {tagged_scene} {tail} Vertical 9:16 mobile wallpaper."


# ---------------------------------------------------------------------------
# Gemini call (scene + shot only)
# ---------------------------------------------------------------------------

def build_characters_block(characters: list) -> str:
    return "\n".join(f"- {c['name']}" for c in characters)


def build_chapters_block(batch: list, final_day: int = None, ending: str = "") -> str:
    lines = []
    for entry in batch:
        line = f"- Day {entry['day']} ({entry.get('title', '')}): {entry['beat']}"
        if final_day is not None and entry["day"] == final_day:
            line += ("\n  FINAL CHAPTER: the scene must show the story's PAYOFF, the single image a reader "
                     f"would remember as the ending of this story ({shorten_words(ending, 40)}). "
                     "A wide, dramatic shot is best; characters are optional. Do not use a quiet portrait.")
        text = (entry.get("text") or "").strip()
        if text:
            line += f"\n  Chapter text for context: {shorten_words(text, 70)}"
        lines.append(line)
    return "\n".join(lines)


def build_batch_prompt(story_bible: dict, batch: list) -> str:
    outline = story_bible["chapter_outline"]
    final_day = max(entry["day"] for entry in outline)
    ending = story_bible.get("ending", "")
    return SCENE_PROMPT_TEMPLATE.format(
        characters_block=build_characters_block(story_bible["characters"]),
        ending=shorten_words(ending, 60) or "(not given)",
        chapters_block=build_chapters_block(batch, final_day, ending),
    )


def clean_json_text(raw_text: str) -> str:
    text = raw_text.strip()
    if text.startswith("```"):
        text = text.split("```", 2)[1]
        if text.startswith("json"):
            text = text[len("json"):]
    return text.strip().rstrip("`").strip()


class QuotaExhaustedError(Exception):
    """Raised when the daily request quota is used up -- retrying now won't help."""
    pass


def call_gemini_batch(client: "genai.Client", prompt: str) -> list:
    try:
        response = client.models.generate_content(model=MODEL_NAME, contents=prompt)
    except genai_errors.ClientError as e:
        message = str(e)
        if "RESOURCE_EXHAUSTED" in message or "429" in message:
            raise QuotaExhaustedError(message) from e
        raise

    return json.loads(clean_json_text(response.text))


# ---------------------------------------------------------------------------
# Saving / resuming
# ---------------------------------------------------------------------------

def load_existing_results(output_path: Path) -> dict:
    if not output_path.exists():
        return {}
    try:
        with open(output_path, "r", encoding="utf-8") as f:
            existing = json.load(f)
        return {r["day"]: r for r in existing if r.get("image_prompt") and r.get("scene")}
    except (json.JSONDecodeError, KeyError, TypeError):
        print(f"  NOTE: couldn't parse existing {output_path}, ignoring it and starting fresh.")
        return {}


def save_results(results: dict, output_path: Path) -> None:
    output_path.parent.mkdir(parents=True, exist_ok=True)
    ordered = sorted(results.values(), key=lambda r: r["day"])
    with open(output_path, "w", encoding="utf-8") as f:
        json.dump(ordered, f, indent=2, ensure_ascii=False)


def chunk(items: list, size: int) -> list:
    return [items[i:i + size] for i in range(0, len(items), size)]


def make_result(story_bible: dict, entry: dict, shot: str, scene: str) -> dict:
    return {
        "day": entry["day"],
        "title": entry.get("title"),
        "beat": entry["beat"],
        "shot": shot,
        "scene": scene,
        "image_prompt": assemble_prompt(story_bible, shot, scene),
    }


# ---------------------------------------------------------------------------
# Modes
# ---------------------------------------------------------------------------

def generate_without_llm(story_bible: dict) -> dict:
    """No API calls: the beat is already a one-sentence action, so use it as the scene."""
    results = {}
    for index, entry in enumerate(story_bible["chapter_outline"]):
        shot = SHOT_CYCLE[index % len(SHOT_CYCLE)]
        results[entry["day"]] = make_result(story_bible, entry, shot, entry["beat"])
    return results


def rebuild_from_saved(story_bible: dict, output_path: Path) -> dict:
    """Re-assemble prompts from saved shot/scene pairs (e.g. after editing visual tags)."""
    saved = load_existing_results(output_path)
    if not saved:
        sys.exit(f"ERROR: nothing to rebuild in {output_path}. Run without --rebuild first.")
    by_day = {entry["day"]: entry for entry in story_bible["chapter_outline"]}
    results = {}
    for day, item in saved.items():
        if day in by_day:
            results[day] = make_result(story_bible, by_day[day], item["shot"], item["scene"])
    return results


def generate_all_prompts(story_bible: dict, client: "genai.Client", output_path: Path,
                         force: bool, batch_size: int) -> dict:
    outline = story_bible["chapter_outline"]
    total = len(outline)

    results = {} if force else load_existing_results(output_path)
    if results:
        print(f"  Resuming: {len(results)}/{total} chapters already completed, skipping those.\n")

    pending = [entry for entry in outline if entry["day"] not in results]
    if not pending:
        print("  All chapters already completed.")
        return results

    batches = chunk(pending, batch_size)
    print(f"  {len(pending)} chapters remaining, grouped into {len(batches)} batch(es) of up to {batch_size}.\n")

    for i, batch in enumerate(batches, start=1):
        days_in_batch = [entry["day"] for entry in batch]
        print(f"  Batch {i}/{len(batches)}: days {days_in_batch}...")

        prompt = build_batch_prompt(story_bible, batch)

        try:
            batch_output = call_gemini_batch(client, prompt)
        except QuotaExhaustedError:
            print(f"\n  STOPPED: daily request quota exhausted after {i - 1} successful batch(es).")
            print("  Retrying immediately will not help -- this is a per-day limit.")
            print("  Progress so far is saved. Rerun the same command later to resume,")
            print("  or run with --no-llm to finish without any API calls.")
            break
        except (json.JSONDecodeError, KeyError) as e:
            print(f"    WARNING: batch {i} returned unparseable output, skipping this batch: {e}")
            continue
        except Exception as e:
            print(f"    WARNING: batch {i} failed: {e}")
            continue

        by_day = {entry["day"]: entry for entry in batch}
        for item in batch_output:
            day = item.get("day")
            if day not in by_day:
                print(f"    WARNING: response included unexpected day {day}, ignoring it.")
                continue
            shot, scene = item.get("shot"), item.get("scene")
            if not shot or not scene:
                print(f"    WARNING: day {day} is missing shot or scene, will retry on next run.")
                continue
            results[day] = make_result(story_bible, by_day[day], shot, scene)

        missing = set(by_day) - {r_day for r_day in results if r_day in by_day}
        for day in sorted(missing):
            print(f"    WARNING: batch response was missing day {day} (will retry on next run).")

        save_results(results, output_path)
        time.sleep(REQUEST_DELAY_SECONDS)

    return results


# ---------------------------------------------------------------------------
# Validation / reporting
# ---------------------------------------------------------------------------

def mentioned_characters(text: str, characters: list) -> list:
    found = []
    for character in characters:
        pattern = "|".join(re.escape(v) for v in name_variants(character))
        if re.search(r"\b(?:" + pattern + r")\b", text, flags=re.IGNORECASE):
            found.append(character)
    return found


def report_presence_differences(results: dict, story_bible: dict) -> None:
    """Review aid: chapters whose text has a character who is not in the image."""
    characters = story_bible["characters"]
    outline = {entry["day"]: entry for entry in story_bible["chapter_outline"]}
    rows = []
    for day in sorted(results):
        entry = outline.get(day)
        if not entry or not entry.get("text"):
            continue
        in_text = mentioned_characters(entry["text"], characters)
        scene = apply_image_names(results[day]["scene"], characters)
        in_image = {character["name"] for _, character in find_character_mentions(scene, characters)}
        missing = [c["name"] for c in in_text if c["name"] not in in_image]
        if missing:
            rows.append((day, missing))

    if rows:
        print(f"\nREVIEW: {len(rows)} chapter(s) have a character in the text who is not in the image "
              "(fine if intentional, since images show one moment and at most two characters):")
        for day, missing in rows:
            print(f"  Day {day}: image lacks {', '.join(missing)}")

    last = max(results) if results else None
    if last is not None:
        print(f"\nREVIEW: the final image (day {last}) should show the story's payoff. Check it against the ending.")
        print(f"  Final scene: {results[last]['scene']}")
        print(f"  Story ending: {shorten_words(story_bible.get('ending', ''), 40)}")


def validate_prompts(results: dict, story_bible: dict) -> None:
    expected = len(story_bible["chapter_outline"])
    if len(results) != expected:
        missing_days = sorted({e["day"] for e in story_bible["chapter_outline"]} - set(results))
        print(f"\nWARNING: Expected {expected} prompts, have {len(results)}. Missing days: {missing_days}. "
              "Rerun to retry (or use --no-llm).")

    characters = story_bible["characters"]
    for day in sorted(results):
        r = results[day]
        prompt, scene = r["image_prompt"], r["scene"]

        if len(prompt) > MAX_PROMPT_CHARS:
            print(f"WARNING: day {day} prompt is {len(prompt)} chars (limit {MAX_PROMPT_CHARS}); the end may be cut off.")
        if "9:16" not in prompt:
            print(f"WARNING: day {day} prompt doesn't mention 9:16.")
        for character in characters:
            leftovers = [v for v in name_variants(character) if re.search(r"\b" + re.escape(v) + r"\b", prompt, flags=re.IGNORECASE)]
            if leftovers and (character.get("image_name") or "").strip():
                print(f"WARNING: day {day} prompt still contains {leftovers}; the name may be printed on the image as text.")
        if not find_character_mentions(apply_image_names(scene, characters), characters):
            print(f"NOTE: day {day} scene names no character, so no character tag was added: {scene!r}")
        risky = sorted({m.group(0).lower() for m in TEXT_RISK_WORDS.finditer(scene)})
        if risky:
            print(f"WARNING: day {day} scene has words that can make the model draw text ({', '.join(risky)}). "
                  "Consider editing the scene in image_prompts.json, then run --rebuild.")

    report_presence_differences(results, story_bible)

    if results:
        lengths = [len(r["image_prompt"]) for r in results.values()]
        print(f"\nPrompt length: min {min(lengths)}, avg {sum(lengths) // len(lengths)}, max {max(lengths)} chars.")


def main():
    parser = argparse.ArgumentParser(description="Generate short, action-first DayDream image prompts from a Story Bible.")
    parser.add_argument("--input", default=str(DEFAULT_INPUT), help="Path to story_bible.json from Phase 1")
    parser.add_argument("--output", default=str(DEFAULT_OUTPUT), help="Path to write image_prompts.json")
    parser.add_argument("--force", action="store_true", help="Ignore existing progress and regenerate every chapter")
    parser.add_argument("--batch-size", type=int, default=DEFAULT_BATCH_SIZE, help="Chapters per API call")
    parser.add_argument("--no-llm", action="store_true", help="No API calls: use each beat as the scene and rotate camera shots")
    parser.add_argument("--rebuild", action="store_true", help="Re-assemble prompts from saved shot/scene pairs (no API calls); use after editing tags")
    args = parser.parse_args()

    load_dotenv()

    input_path = Path(args.input)
    if not input_path.exists():
        sys.exit(f"ERROR: {input_path} not found. Run generate_story_bible.py (Phase 1) first.")

    with open(input_path, "r", encoding="utf-8") as f:
        story_bible = json.load(f)

    output_path = Path(args.output)

    print(f"Loaded story bible: {story_bible['title']}")
    no_alias = [c["name"] for c in story_bible["characters"] if not (c.get("image_name") or "").strip()]
    if no_alias:
        print(f"WARNING: no image_name for {no_alias}. Their names will be written into the prompts, and image models "
              "often print names as garbled text on the picture. Add an image_name like \"the woman\" or \"the giant robot\".")
    missing_tags = [c["name"] for c in story_bible["characters"] if not (c.get("visual_tag") or "").strip()]
    if missing_tags:
        print(f"NOTE: no visual_tag for {missing_tags}; deriving a short tag from their descriptions.")
    print(f"Building image prompts for {len(story_bible['chapter_outline'])} chapters...\n")

    if args.rebuild:
        results = rebuild_from_saved(story_bible, output_path)
    elif args.no_llm:
        results = generate_without_llm(story_bible)
    else:
        api_key = os.getenv("GEMINI_API_KEY")
        if not api_key:
            sys.exit("ERROR: GEMINI_API_KEY not found. Add it to a .env file in this folder (or use --no-llm).")
        client = genai.Client(api_key=api_key)
        results = generate_all_prompts(story_bible, client, output_path, args.force, args.batch_size)

    save_results(results, output_path)
    validate_prompts(results, story_bible)

    print(f"\nSaved {len(results)} image prompts to: {output_path}")


if __name__ == "__main__":
    main()
