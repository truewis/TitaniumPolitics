"""Rasterizes artwork/map/brushes SVG sources to assets/map/brushes PNGs.

Supports a small SVG subset: rect, line, circle, polygon, polyline and path (absolute M L H V Z),
with fill, stroke, stroke-width, opacity, fill-opacity and stroke-opacity. Colours are #rgb / #rrggbb or none.
Usage: python tools/rasterize_brushes.py
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

from PIL import Image, ImageDraw

SS = 4
REPO_ROOT = Path(__file__).resolve().parent.parent
ROOT = REPO_ROOT / "artwork" / "map" / "brushes"
OUTPUT = REPO_ROOT / "assets" / "map" / "brushes"


def colour(value, opacity):
    if value is None or value == "none":
        return None
    value = value.lstrip("#")
    if len(value) == 3:
        value = "".join(c * 2 for c in value)
    r, g, b = (int(value[i:i + 2], 16) for i in (0, 2, 4))
    return r, g, b, int(255 * opacity)


def num(el, name, default=0.0):
    return float(el.get(name, default))


def path_points(d):
    tokens = re.findall(r"[MLHVZmlhvz]|-?\d*\.?\d+", d)
    pts, cmd, i, x, y = [], None, 0, 0.0, 0.0
    while i < len(tokens):
        if re.fullmatch(r"[A-Za-z]", tokens[i]):
            cmd = tokens[i]
            i += 1
            if cmd in "Zz":
                continue
        if cmd == "M" or cmd == "L":
            x, y = float(tokens[i]), float(tokens[i + 1])
            i += 2
        elif cmd == "H":
            x = float(tokens[i])
            i += 1
        elif cmd == "V":
            y = float(tokens[i])
            i += 1
        else:
            raise ValueError("unsupported path command " + str(cmd))
        pts.append((x, y))
    return pts


def render(svg_path, output_path=None):
    root = ET.parse(svg_path).getroot()
    w, h = int(float(root.get("width"))), int(float(root.get("height")))
    # Each shape is drawn on its own layer and alpha composited, so semi-transparent shapes overlap correctly.
    img = Image.new("RGBA", (w * SS, h * SS), (0, 0, 0, 0))
    for el in root.iter():
        tag = el.tag.split("}")[-1]
        if tag not in ("rect", "line", "circle", "polygon", "polyline", "path"):
            continue
        op = float(el.get("opacity", 1))
        fill = colour(el.get("fill", "none"), float(el.get("fill-opacity", 1)) * op)
        stroke = colour(el.get("stroke"), float(el.get("stroke-opacity", 1)) * op)
        sw = max(1, round(float(el.get("stroke-width", 1)) * SS))
        layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
        d = ImageDraw.Draw(layer)
        if tag == "rect":
            x, y, rw, rh = (num(el, k) * SS for k in ("x", "y", "width", "height"))
            d.rectangle([x, y, x + rw - 1, y + rh - 1], fill=fill, outline=stroke, width=sw if stroke else 0)
        elif tag == "circle":
            cx, cy, r = (num(el, k) * SS for k in ("cx", "cy", "r"))
            d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=fill, outline=stroke, width=sw if stroke else 0)
        elif tag == "line":
            pts = [(num(el, "x1") * SS, num(el, "y1") * SS), (num(el, "x2") * SS, num(el, "y2") * SS)]
            if stroke:
                d.line(pts, fill=stroke, width=sw)
        else:
            if tag == "path":
                pts = path_points(el.get("d"))
                closed = el.get("d").strip().lower().endswith("z")
            else:
                nums = [float(v) for v in re.findall(r"-?\d*\.?\d+", el.get("points"))]
                pts = list(zip(nums[0::2], nums[1::2]))
                closed = tag == "polygon"
            pts = [(px * SS, py * SS) for px, py in pts]
            if fill and len(pts) > 2:
                d.polygon(pts, fill=fill)
            if stroke:
                d.line(pts + ([pts[0]] if closed else []), fill=stroke, width=sw, joint="curve")
        img = Image.alpha_composite(img, layer)
    out = img.resize((w, h), Image.LANCZOS)
    output_path = output_path or svg_path.with_suffix(".png")
    output_path.parent.mkdir(parents=True, exist_ok=True)
    out.save(output_path)
    print("wrote", output_path.name, out.size)


if __name__ == "__main__":
    files = sorted(ROOT.glob("*.svg"))
    if not files:
        sys.exit("no brushes found in " + str(ROOT))
    for f in files:
        render(f, OUTPUT / f.with_suffix(".png").name)
