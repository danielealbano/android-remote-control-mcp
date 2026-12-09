"""Draws the highlights of the screenshots of the docs flows.

Usage: python3 scripts/docs-screenshots/annotate.py [<flow> ...]

Every folder in scripts/docs-screenshots/flows/ is a flow, the steps of one way to do something, shown in the docs
as a carousel. It holds raw/, the screenshots cropped and masked but without annotations, and steps.json, which
names, for every step, its raw image and the areas to highlight in pixels of that image. The annotated images are
written to docs/assets/connect/<flow>/ with the same names, so the look of the annotations can change by editing
this script and running it again, with no new screenshots, and images of steps no longer listed are removed from
there. With no flow named, every flow is annotated.

steps.json:
    {
      "steps": [
        {"image": "01.png", "action": "click", "highlights": [{"x": 10, "y": 20, "width": 200, "height": 40}]},
        {"image": "02.png", "action": "type", "text": "https://<name>.d.arc-tunnel.io/mcp", "highlights": [...]}
      ]
    }

"action" is "click", "type" or "look" and "text" is what a "type" step types; both describe the step for whoever
edits it, while the annotation itself is the same for every action.

It needs Pillow, and its tests pytest, at the versions of scripts/docs-screenshots/requirements.txt:
    pip install -r scripts/docs-screenshots/requirements.txt
Run the tests with: python3 -m pytest scripts/docs-screenshots/test_annotate.py
"""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

from PIL import Image, ImageDraw, UnidentifiedImageError

FLOWS_DIR = Path(__file__).resolve().parent / "flows"
OUTPUT_DIR = Path(__file__).resolve().parents[2] / "docs" / "assets" / "connect"
OUTLINE = (255, 61, 0, 255)
FILL = (255, 61, 0, 40)
PADDING = 6
ACTIONS = {"click", "type", "look"}
STEP_IMAGE = re.compile(r"\d{2}\.png")
FLOW_NAME = re.compile(r"[a-z0-9]+(-[a-z0-9]+)*")


class StepsError(ValueError):
    """steps.json does not describe the raw images of its flow."""


def load_steps(flow: Path) -> list[dict]:
    steps_file = flow / "steps.json"
    try:
        data = json.loads(steps_file.read_text(encoding="utf-8"))
    except FileNotFoundError as error:
        raise StepsError(f"{steps_file} not found") from error
    except json.JSONDecodeError as error:
        raise StepsError(f"{steps_file} is not valid JSON: {error}") from error
    steps = data.get("steps") if isinstance(data, dict) else None
    if not isinstance(steps, list) or not steps:
        raise StepsError(f"{steps_file} needs a non-empty \"steps\" list")
    seen = set()
    for index, step in enumerate(steps, 1):
        where = f"{steps_file}, step {index}"
        image = step.get("image") if isinstance(step, dict) else None
        if not isinstance(image, str) or not STEP_IMAGE.fullmatch(image):
            raise StepsError(f"{where}: \"image\" must be the name of a raw image such as 01.png")
        if image in seen:
            raise StepsError(f"{where}: {image} is used by more than one step")
        seen.add(image)
        if step.get("action") not in ACTIONS:
            raise StepsError(f"{where}: \"action\" must be one of {sorted(ACTIONS)}")
        if step["action"] == "type" and not isinstance(step.get("text"), str):
            raise StepsError(f"{where}: a \"type\" step needs the \"text\" it types")
        highlights = step.get("highlights")
        if not isinstance(highlights, list):
            raise StepsError(f"{where}: \"highlights\" must be a list, empty when nothing is highlighted")
        for box in highlights:
            if not isinstance(box, dict) or any(
                isinstance(box.get(key), bool) or not isinstance(box.get(key), int) for key in ("x", "y", "width", "height")
            ):
                raise StepsError(f"{where}: every highlight needs integer x, y, width and height")
            if box["x"] < 0 or box["y"] < 0 or box["width"] <= 0 or box["height"] <= 0:
                raise StepsError(f"{where}: a highlight has a negative position or an empty size")
    return steps


def annotate_image(raw: Image.Image, highlights: list[dict]) -> Image.Image:
    image = raw.convert("RGBA")
    overlay = Image.new("RGBA", image.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(overlay)
    stroke = max(3, round(min(image.size) / 250))
    for box in highlights:
        if box["x"] + box["width"] > image.width or box["y"] + box["height"] > image.height:
            raise StepsError(f"a highlight at {box} goes past the {image.width}x{image.height} image")
        left = max(0, box["x"] - PADDING)
        top = max(0, box["y"] - PADDING)
        right = min(image.width - 1, box["x"] + box["width"] + PADDING)
        bottom = min(image.height - 1, box["y"] + box["height"] + PADDING)
        draw.rounded_rectangle((left, top, right, bottom), radius=10, fill=FILL, outline=OUTLINE, width=stroke)
    return Image.alpha_composite(image, overlay).convert("RGB")


def annotate_flow(flow: Path, output: Path) -> list[Path]:
    steps = load_steps(flow)
    annotated = []
    for step in steps:
        raw_path = flow / "raw" / step["image"]
        if not raw_path.is_file():
            raise StepsError(f"{raw_path} not found")
        try:
            with Image.open(raw_path) as raw:
                annotated.append((step["image"], annotate_image(raw, step["highlights"])))
        except (UnidentifiedImageError, OSError) as error:
            raise StepsError(f"{raw_path} is not an image Pillow can read") from error
        except StepsError as error:
            raise StepsError(f"{raw_path}: {error}") from error
    output.mkdir(parents=True, exist_ok=True)
    written = []
    for name, image in annotated:
        image.save(output / name, optimize=True)
        written.append(output / name)
    listed = {name for name, _ in annotated}
    for stale in sorted(output.iterdir()):
        if STEP_IMAGE.fullmatch(stale.name) and stale.name not in listed:
            stale.unlink()
    return written


def main(argv: list[str], flows_dir: Path = FLOWS_DIR, output_dir: Path = OUTPUT_DIR) -> int:
    if argv:
        names = argv
    elif flows_dir.is_dir():
        names = sorted(entry.name for entry in flows_dir.iterdir() if entry.is_dir())
    else:
        names = []
    if not names:
        print(f"annotate: no flows in {flows_dir}", file=sys.stderr)
        return 1
    try:
        for name in names:
            # A flow is named by its folder alone, so neither the flow nor its output can be outside their folders.
            if not FLOW_NAME.fullmatch(name):
                raise StepsError(f"{name!r} is not a flow name: use the name of a folder in {flows_dir}")
            flow = flows_dir / name
            if not flow.is_dir():
                raise StepsError(f"{flow} is not a flow folder")
            for path in annotate_flow(flow, output_dir / name):
                print(path)
    except StepsError as error:
        print(f"annotate: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
