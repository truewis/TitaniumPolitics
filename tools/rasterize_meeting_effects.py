"""Rasterizes the meeting agenda SVG effects to runtime PNGs."""
from pathlib import Path

from rasterize_brushes import render

REPO_ROOT = Path(__file__).resolve().parent.parent
ROOT = REPO_ROOT / "artwork" / "meeting" / "effects"
OUTPUT = REPO_ROOT / "assets" / "meeting" / "effects"


if __name__ == "__main__":
    for source in sorted(ROOT.glob("*.svg")):
        render(source, OUTPUT / source.with_suffix(".png").name)
