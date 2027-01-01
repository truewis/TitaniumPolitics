"""Generate a non-procedural event flowchart from Kotlin event scripts.

The script scans Event_*.kt files, extracts:
- event names (class names),
- trigger guards from exec() as rough condition summaries,
- links to follow-up events via parent.eventSystem.add(Event_X(...)).

It then renders a PNG flowchart with one panel per weakly connected questline.

Usage:
  python tools/generate_event_flowchart.py
  python tools/generate_event_flowchart.py --include-procedural --output non_procedural_event_flowchart.png
"""

from __future__ import annotations

import argparse
import heapq
import re
import textwrap
from collections import defaultdict, deque
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFont


ROOT = Path(__file__).resolve().parent.parent
DEFAULT_EVENTS_DIR = ROOT / "core" / "src" / "main" / "java" / "com" / "truewisWorkshop" / "titaniumPolitics" / "events"
DEFAULT_EVENT_SYSTEM = ROOT / "core" / "src" / "main" / "java" / "com" / "truewisWorkshop" / "titaniumPolitics" / "core" / "EventSystem.kt"
DEFAULT_OUTPUT = ROOT / "non_procedural_event_flowchart.png"


EVENT_CLASS_RE = re.compile(r"class\s+(Event_[A-Za-z0-9_]+)\b")
NEXT_EVENT_RE = re.compile(r"eventSystem\.add\(\s*(Event_[A-Za-z0-9_]+)\s*\(")
NEW_GAME_RE = re.compile(r"add\(\s*(Event_[A-Za-z0-9_]+)\s*\(")
PROGRESSION_REWARD_RE = re.compile(r'unlockProgression\(\s*"([^"]+)"\s*\)')
REWARD_LIST_RE = re.compile(r"override\s+val\s+rewardProgressions\s*=\s*listOf\((.*?)\)", re.S)
STRING_LITERAL_RE = re.compile(r'"([^"]+)"')


PROCEDURAL_MARKERS = (
    "Event_Drama_",
    "Event_ImprovisedMeetingObjective",
    "Event_GenuineRequest",
    "Event_ThreatFrom",
    "Event_ComplaintFrom",
    "Event_Affection",
    "Event_PaySalary",
    "Event_ExpiredWorkplaceInformation",
    "Event_ImprovePartyIntegrity",
    "Event_HatefulDirectReport",
    "Event_ElectionApproaching",
    "Event_ProposeBudget",
    "Event_ResolveBudget",
)


@dataclass(frozen=True)
class EventInfo:
    name: str
    conditions: list[str]
    next_events: list[str]
    rewards: list[str]


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Generate event-condition flowchart from Kotlin event scripts.")
    parser.add_argument("--events-dir", type=Path, default=DEFAULT_EVENTS_DIR, help="Directory containing Event_*.kt")
    parser.add_argument("--event-system", type=Path, default=DEFAULT_EVENT_SYSTEM, help="Path to EventSystem.kt")
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT, help="Output PNG path")
    parser.add_argument("--include-procedural", action="store_true", help="Include procedural/system utility events")
    parser.add_argument("--max-conditions", type=int, default=3, help="Max displayed conditions per event node")
    return parser.parse_args()


def read_text(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def is_procedural(name: str) -> bool:
    return any(marker in name for marker in PROCEDURAL_MARKERS)


def extract_exec_body(source: str) -> str:
    start = source.find("override fun exec(")
    if start < 0:
        return ""
    brace_open = source.find("{", start)
    if brace_open < 0:
        return ""
    depth = 1
    i = brace_open + 1
    while i < len(source) and depth > 0:
        ch = source[i]
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
        i += 1
    return source[brace_open + 1 : i - 1]


def normalize_condition(raw: str) -> str:
    cleaned = re.sub(r"\s+", " ", raw.strip())
    cleaned = cleaned.replace("parent.", "")
    cleaned = cleaned.replace("?.", ".")
    return cleaned


def humanize_condition(raw: str) -> str:
    c = normalize_condition(raw)
    if not c:
        return c

    c = c.replace("== true", "").replace("!= true", " is false")

    m = re.search(r'player\.place\.name\s*==\s*"([^"]+)"', c)
    if m:
        return f'player at "{m.group(1)}"'

    m = re.search(r'player\.place\.name\s*!=\s*"([^"]+)"', c)
    if m:
        return f'player not at "{m.group(1)}"'

    if "player.currentMeeting.currentCharacters" in c and "hashSetOf(" in c:
        chars = re.findall(r'"([^"]+)"', c)
        if chars:
            return "current meeting participants exactly {" + ", ".join(chars) + "}"

    m = re.search(r'player\.currentMeeting\.currentCharacters\.contains\("([^"]+)"\)', c)
    if m:
        return f'current meeting includes "{m.group(1)}"'

    if "player.currentMeeting" in c and "== null" in c:
        return "player not in meeting"

    if "player.currentMeeting" in c:
        c = c.replace("player.currentMeeting.currentCharacters", "current meeting participants")
        c = c.replace("player.currentMeeting", "current meeting")

    m = re.search(r'getMutNorm\(\s*"([^"]+)"\s*,\s*playerName\s*\)\s*>=\s*([0-9.\-]+)', c)
    if m:
        return f'mutuality {m.group(1)}→player >= {m.group(2)}'

    m = re.search(r'getMutNorm\(\s*"([^"]+)"\s*,\s*playerName\s*\)\s*<=\s*([0-9.\-]+)', c)
    if m:
        return f'mutuality {m.group(1)}→player <= {m.group(2)}'

    m = re.search(r'eventSystem\.successfulQuests\.any\s*\{\s*it\.name\s*==\s*"([^"]+)"\s*\}', c)
    if m:
        return f'quest "{m.group(1)}" completed'

    m = re.search(r'parties\["([^"]+)"\]', c)
    if m:
        c = c.replace(f'parties["{m.group(1)}"]', f'party "{m.group(1)}"')

    m = re.search(r'parties\[(.+?)\]', c)
    if m:
        c = c.replace(f'parties[{m.group(1)}]', f'party key [{m.group(1)}]')

    m = re.search(r'player\.division\.leader\s*==\s*"([^"]+)"', c)
    if m:
        return f'division leader is "{m.group(1)}"'
    if "player.division.leader == playerName" in c:
        return "player is division leader"
    if "player.division.leader != playerName" in c:
        return "player is not division leader"

    if "division.leader" in c:
        c = c.replace("division.leader", "division leader")

    if "informations.values.any" in c and "knownTo" in c:
        info_type = None
        mt = re.search(r"info\.type\s*==\s*InformationType\.([A-Z_]+)", c)
        if mt:
            info_type = mt.group(1)
        place = None
        mp = re.search(r'info\.tgtPlace\s*==\s*"([^"]+)"', c)
        if mp:
            place = mp.group(1)
        who = None
        mw = re.search(r'info\.tgtCharacter\s*==\s*"([^"]+)"', c)
        if mw:
            who = mw.group(1)
        parts = ["known info"]
        if info_type:
            parts.append(info_type)
        if place:
            parts.append(f'@ "{place}"')
        if who:
            parts.append(f'for "{who}"')
        return " ".join(parts)

    return c


def extract_conditions_from_exec(exec_body: str, max_conditions: int) -> list[str]:
    if not exec_body:
        return []
    lines = exec_body.splitlines()
    conditions: list[str] = []
    i = 0
    while i < len(lines):
        line = lines[i].strip()
        if line.startswith("if ("):
            combined = line
            paren = line.count("(") - line.count(")")
            j = i
            while paren > 0 and j + 1 < len(lines):
                j += 1
                nxt = lines[j].strip()
                combined += " " + nxt
                paren += nxt.count("(") - nxt.count(")")
            m = re.search(r"if\s*\((.*)\)", combined)
            if m:
                cond = humanize_condition(m.group(1))
                if cond and cond != "true":
                    conditions.append(cond)
            i = j
        i += 1
        if len(conditions) >= max_conditions:
            break
    return conditions


def parse_event_file(path: Path, max_conditions: int) -> EventInfo | None:
    text = read_text(path)
    class_match = EVENT_CLASS_RE.search(text)
    if not class_match:
        return None
    name = class_match.group(1)
    exec_body = extract_exec_body(text)
    conditions = extract_conditions_from_exec(exec_body, max_conditions=max_conditions)
    next_events = sorted(set(NEXT_EVENT_RE.findall(text)))
    rewards = set(PROGRESSION_REWARD_RE.findall(exec_body))
    for m in REWARD_LIST_RE.finditer(text):
        rewards.update(STRING_LITERAL_RE.findall(m.group(1)))
    rewards = sorted(rewards)
    return EventInfo(name=name, conditions=conditions, next_events=next_events, rewards=rewards)


def load_progression_labels() -> dict[str, str]:
    path = ROOT / "assets" / "texts" / "ui.properties"
    if not path.exists():
        return {}
    labels: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        if key.startswith("Progression-"):
            labels[key[len("Progression-"):]] = value.strip()
    return labels


def load_progression_learning_labels() -> dict[str, str]:
    path = ROOT / "assets" / "texts" / "ui.properties"
    if not path.exists():
        return {}
    labels: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        if key.startswith("ProgressionLearn-"):
            labels[key[len("ProgressionLearn-"):]] = value.strip()
    return labels


def parse_new_game_seeds(event_system_path: Path) -> set[str]:
    text = read_text(event_system_path)
    start = text.find("fun newGame()")
    if start < 0:
        return set()
    open_brace = text.find("{", start)
    if open_brace < 0:
        return set()
    depth = 1
    i = open_brace + 1
    while i < len(text) and depth > 0:
        if text[i] == "{":
            depth += 1
        elif text[i] == "}":
            depth -= 1
        i += 1
    body = text[open_brace + 1 : i - 1]
    return set(NEW_GAME_RE.findall(body))


def weakly_connected_components(nodes: set[str], edges: dict[str, set[str]]) -> list[list[str]]:
    undirected: dict[str, set[str]] = {n: set() for n in nodes}
    for src, targets in edges.items():
        if src not in undirected:
            continue
        for dst in targets:
            if dst not in undirected:
                continue
            undirected[src].add(dst)
            undirected[dst].add(src)
    seen: set[str] = set()
    comps: list[list[str]] = []
    for node in sorted(nodes):
        if node in seen:
            continue
        q = deque([node])
        seen.add(node)
        comp: list[str] = []
        while q:
            cur = q.popleft()
            comp.append(cur)
            for nxt in undirected[cur]:
                if nxt not in seen:
                    seen.add(nxt)
                    q.append(nxt)
        comps.append(sorted(comp))
    return sorted(comps, key=lambda c: (-len(c), c[0]))


def pick_font(name: str, size: int):
    try:
        return ImageFont.truetype(name, size)
    except Exception:
        return None


def load_fonts() -> tuple[ImageFont.FreeTypeFont | ImageFont.ImageFont, ...]:
    title = pick_font("arial.ttf", 42) or pick_font("DejaVuSans.ttf", 42) or ImageFont.load_default()
    panel = pick_font("arial.ttf", 27) or pick_font("DejaVuSans.ttf", 27) or ImageFont.load_default()
    node = pick_font("arial.ttf", 18) or pick_font("DejaVuSans.ttf", 18) or ImageFont.load_default()
    cond = pick_font("arial.ttf", 14) or pick_font("DejaVuSans.ttf", 14) or ImageFont.load_default()
    small = pick_font("arial.ttf", 17) or pick_font("DejaVuSans.ttf", 17) or ImageFont.load_default()
    return title, panel, node, cond, small


def wrap_lines(text: str, width: int) -> list[str]:
    result: list[str] = []
    for part in text.split("\n"):
        result.extend(textwrap.wrap(part, width=width) or [""])
    return result


def draw_arrow(draw: ImageDraw.ImageDraw, start: tuple[int, int], end: tuple[int, int], color: tuple[int, int, int], width: int = 1) -> None:
    if abs(end[0] - start[0]) + abs(end[1] - start[1]) < 18:
        return
    draw.line((start[0], start[1], end[0], end[1]), fill=color, width=width)
    dx, dy = end[0] - start[0], end[1] - start[1]
    length = (dx * dx + dy * dy) ** 0.5 or 1.0
    ux, uy = dx / length, dy / length
    px, py = -uy, ux
    al, aw = 6, 3
    x, y = end
    a = (x - ux * al + px * aw, y - uy * al + py * aw)
    b = (x - ux * al - px * aw, y - uy * al - py * aw)
    draw.polygon([end, a, b], fill=color)


def draw_polyline(
    draw: ImageDraw.ImageDraw,
    points: list[tuple[int, int]],
    color: tuple[int, int, int],
    width: int = 1,
    dashed: bool = False,
    dash: int = 6,
    gap: int = 4,
) -> None:
    for i in range(len(points) - 1):
        x1, y1 = points[i]
        x2, y2 = points[i + 1]
        if not dashed:
            draw.line((x1, y1, x2, y2), fill=color, width=width)
            continue
        seg = ((x2 - x1) ** 2 + (y2 - y1) ** 2) ** 0.5
        if seg == 0:
            continue
        t = 0.0
        while t < seg:
            t2 = min(seg, t + dash)
            sx = x1 + (x2 - x1) * (t / seg)
            sy = y1 + (y2 - y1) * (t / seg)
            ex = x1 + (x2 - x1) * (t2 / seg)
            ey = y1 + (y2 - y1) * (t2 / seg)
            draw.line((sx, sy, ex, ey), fill=color, width=width)
            t += dash + gap


def to_grid(x: int, y: int, cell_w: int, cell_h: int) -> tuple[int, int]:
    return x // cell_w, y // cell_h


def from_grid(cx: int, cy: int, cell_w: int, cell_h: int) -> tuple[int, int]:
    return cx * cell_w + cell_w // 2, cy * cell_h + cell_h // 2


def reserve_rect(
    blocked: set[tuple[int, int]],
    x0: int,
    y0: int,
    x1: int,
    y1: int,
    cell_w: int,
    cell_h: int,
    pad_cells_x: int = 0,
    pad_cells_y: int = 0,
) -> None:
    gx0 = max(0, x0 // cell_w - pad_cells_x)
    gy0 = max(0, y0 // cell_h - pad_cells_y)
    gx1 = max(0, x1 // cell_w + pad_cells_x)
    gy1 = max(0, y1 // cell_h + pad_cells_y)
    for gx in range(gx0, gx1 + 1):
        for gy in range(gy0, gy1 + 1):
            blocked.add((gx, gy))


def reserve_path(blocked: set[tuple[int, int]], path: list[tuple[int, int]], radius: int = 0) -> None:
    for px, py in path:
        for dx in range(-radius, radius + 1):
            for dy in range(-radius, radius + 1):
                blocked.add((px + dx, py + dy))


def astar_path(
    start: tuple[int, int],
    goal: tuple[int, int],
    blocked: set[tuple[int, int]],
    max_x: int,
    max_y: int,
) -> list[tuple[int, int]] | None:
    if start == goal:
        return [start]

    def h(a: tuple[int, int], b: tuple[int, int]) -> int:
        return abs(a[0] - b[0]) + abs(a[1] - b[1])

    open_heap: list[tuple[int, int, tuple[int, int]]] = []
    heapq.heappush(open_heap, (h(start, goal), 0, start))
    came_from: dict[tuple[int, int], tuple[int, int]] = {}
    g_score: dict[tuple[int, int], int] = {start: 0}
    visited: set[tuple[int, int]] = set()

    while open_heap:
        _, cur_g, cur = heapq.heappop(open_heap)
        if cur in visited:
            continue
        visited.add(cur)
        if cur == goal:
            out = [cur]
            while cur in came_from:
                cur = came_from[cur]
                out.append(cur)
            out.reverse()
            return out

        cx, cy = cur
        for nx, ny in ((cx + 1, cy), (cx - 1, cy), (cx, cy + 1), (cx, cy - 1)):
            if nx < 0 or ny < 0 or nx > max_x or ny > max_y:
                continue
            if (nx, ny) in blocked and (nx, ny) != goal:
                continue
            cand_g = cur_g + 1
            if cand_g < g_score.get((nx, ny), 10**9):
                g_score[(nx, ny)] = cand_g
                came_from[(nx, ny)] = cur
                # Light bend penalty for straighter routes
                bend_penalty = 0
                prev = came_from.get(cur)
                if prev is not None:
                    vx1, vy1 = cur[0] - prev[0], cur[1] - prev[1]
                    vx2, vy2 = nx - cur[0], ny - cur[1]
                    if (vx1, vy1) != (vx2, vy2):
                        bend_penalty = 1
                f = cand_g + h((nx, ny), goal) + bend_penalty
                heapq.heappush(open_heap, (f, cand_g, (nx, ny)))
    return None


def simplify_manhattan(path: list[tuple[int, int]]) -> list[tuple[int, int]]:
    if len(path) <= 2:
        return path
    out = [path[0]]
    for i in range(1, len(path) - 1):
        ax, ay = out[-1]
        bx, by = path[i]
        cx, cy = path[i + 1]
        if (ax == bx == cx) or (ay == by == cy):
            continue
        out.append((bx, by))
    out.append(path[-1])
    return out


def polyline_len(path: list[tuple[int, int]]) -> int:
    total = 0
    for i in range(len(path) - 1):
        total += abs(path[i + 1][0] - path[i][0]) + abs(path[i + 1][1] - path[i][1])
    return total


def build_orthogonal_poly(
    start_px: tuple[int, int],
    mid_points: list[tuple[int, int]],
    end_px: tuple[int, int],
    start_dir: tuple[int, int],
    end_dir: tuple[int, int],
) -> list[tuple[int, int]]:
    if not mid_points:
        return simplify_manhattan([start_px, end_px])

    mids = [tuple(p) for p in mid_points]

    # Snap first/last midpoints to approach in the correct direction without forcing a boxy detour.
    fx, fy = mids[0]
    if start_dir[0] != 0:
        fy = start_px[1]
    else:
        fx = start_px[0]
    mids[0] = (fx, fy)

    lx, ly = mids[-1]
    if end_dir[0] != 0:
        ly = end_px[1]
    else:
        lx = end_px[0]
    mids[-1] = (lx, ly)

    poly = [start_px] + mids + [end_px]
    return simplify_manhattan(poly)


def clear_straight_path(
    start: tuple[int, int],
    end: tuple[int, int],
    blocked: set[tuple[int, int]],
) -> bool:
    if start[0] == end[0]:
        x = start[0]
        y0, y1 = sorted((start[1], end[1]))
        for y in range(y0, y1 + 1):
            if (x, y) in blocked and (x, y) not in (start, end):
                return False
        return True
    if start[1] == end[1]:
        y = start[1]
        x0, x1 = sorted((start[0], end[0]))
        for x in range(x0, x1 + 1):
            if (x, y) in blocked and (x, y) not in (start, end):
                return False
        return True
    return False


def render_flowchart(
    event_infos: dict[str, EventInfo],
    edges: dict[str, set[str]],
    seeds: set[str],
    output: Path,
) -> None:
    title_font, panel_font, node_font, cond_font, small_font = load_fonts()
    progression_labels = load_progression_labels()
    progression_learning = load_progression_learning_labels()

    nodes = set(event_infos.keys())
    components = weakly_connected_components(nodes, edges)
    if not components:
        raise RuntimeError("No events found to draw.")

    cols = 3
    margin_x = 20
    margin_y = 52
    panel_gap_x = 0
    panel_gap_y = 0
    panel_w = 844
    node_w = 360
    node_gap_x = 34
    node_gap_y = 6
    panel_title_h = 34
    panel_bottom_pad = 8
    wrap_w = 30
    # ~200% more vertical room for arrow routing between rows of quest boxes.
    layer_gap_y = 60

    panel_specs = []
    for comp in components:
        comp_set = set(comp)
        children: dict[str, set[str]] = {n: set() for n in comp}
        parents: dict[str, set[str]] = {n: set() for n in comp}
        for src in comp:
            for dst in edges.get(src, set()):
                if dst in comp_set:
                    children[src].add(dst)
                    parents[dst].add(src)

        indeg = {n: len(parents[n]) for n in comp}
        roots = sorted([n for n in comp if indeg[n] == 0]) or [sorted(comp)[0]]
        depth: dict[str, int] = {r: 0 for r in roots}
        q = deque(roots)
        while q:
            cur = q.popleft()
            for nxt in sorted(children[cur]):
                nd = depth[cur] + 1
                if nd > depth.get(nxt, -1):
                    depth[nxt] = nd
                    q.append(nxt)
        for n in comp:
            depth.setdefault(n, 0)

        levels: dict[int, list[str]] = defaultdict(list)
        for n in comp:
            levels[depth[n]].append(n)

        node_body: dict[str, tuple[list[str], list[str], list[str]]] = {}
        node_h: dict[str, int] = {}
        title_line_h = 20
        cond_line_h = 16
        reward_line_h = 16
        for node in comp:
            info = event_infos[node]
            conditions = info.conditions if info.conditions else ["(no explicit if-guard parsed)"]
            title_lines = wrap_lines(node.replace("Event_", ""), width=wrap_w)
            cond_lines: list[str] = []
            for cond in conditions[:3]:
                cond_lines.extend(wrap_lines(f"- {cond}", width=wrap_w))
            reward_lines: list[str] = []
            if info.rewards:
                for reward_key in info.rewards:
                    reward_label = progression_learning.get(
                        reward_key, progression_labels.get(reward_key, reward_key)
                    )
                    reward_lines.extend(wrap_lines(f"* You learned how to {reward_label}", width=wrap_w))
            node_body[node] = (title_lines, cond_lines, reward_lines)
            node_h[node] = (
                5 * 2 +
                    title_line_h * len(title_lines) +
                    3 +
                    cond_line_h * len(cond_lines) +
                    (4 + reward_line_h * len(reward_lines) if reward_lines else 0) +
                    4
                )

        node_slot: dict[str, int] = {}
        for d in sorted(levels):
            level_nodes = levels[d]
            if d == 0:
                ordered = sorted(level_nodes)
            else:
                def desired_slot(n: str) -> float:
                    ps = [node_slot[p] for p in parents[n] if p in node_slot]
                    return sum(ps) / len(ps) if ps else 10_000.0
                ordered = sorted(level_nodes, key=lambda n: (desired_slot(n), n))

            last_slot = -1
            for n in ordered:
                if d == 0:
                    target = last_slot + 1
                else:
                    ps = [node_slot[p] for p in parents[n] if p in node_slot]
                    target = int(round(sum(ps) / len(ps))) if ps else last_slot + 1
                slot = max(last_slot + 1, target)
                node_slot[n] = slot
                last_slot = slot

        max_slot = max(node_slot.values()) if node_slot else 0
        content_w = (max_slot + 1) * node_w + max(0, max_slot) * node_gap_x
        req_panel_w = max(844, content_w + 40)

        level_heights: dict[int, int] = {}
        for d, ns in levels.items():
            level_heights[d] = max(node_h[n] for n in ns)

        sorted_depths = sorted(levels)
        level_top: dict[int, int] = {}
        cursor_y = panel_title_h
        for d in sorted_depths:
            level_top[d] = cursor_y
            cursor_y += level_heights[d] + (layer_gap_y if d != sorted_depths[-1] else 0)

        placements: dict[str, tuple[int, int, int, int, list[str], list[str], list[str]]] = {}
        x_pad = 20
        for d in sorted_depths:
            for n in levels[d]:
                slot = node_slot[n]
                x = x_pad + slot * (node_w + node_gap_x)
                h = node_h[n]
                y = level_top[d] + (level_heights[d] - h) // 2
                title_lines, cond_lines, reward_lines = node_body[n]
                placements[n] = (x, y, x + node_w, y + h, title_lines, cond_lines, reward_lines)

        total_h = cursor_y + panel_bottom_pad

        title = ", ".join(r.replace("Event_", "") for r in roots[:2])
        if not title:
            title = ", ".join(sorted(n.replace("Event_", "") for n in comp[:2]))
        if len(comp) > 2:
            title += f" (+{len(comp) - 2})"
        panel_specs.append(
            {
                "nodes": comp,
                "height": total_h,
                "width": req_panel_w,
                "title": title,
                "placements": placements,
            }
        )

    panel_w = max(panel_w, max(p["width"] for p in panel_specs))

    rows = (len(panel_specs) + cols - 1) // cols
    row_heights = []
    for r in range(rows):
        segment = panel_specs[r * cols : (r + 1) * cols]
        row_heights.append(max(p["height"] for p in segment))

    total_w = margin_x * 2 + cols * panel_w + (cols - 1) * panel_gap_x
    total_h = margin_y + sum(row_heights) + max(0, rows - 1) * panel_gap_y + 80
    img = Image.new("RGB", (max(3200, total_w), max(1800, total_h)), "white")
    draw = ImageDraw.Draw(img)

    draw.text((margin_x, 14), "Titanium Politics - Event Condition Flowchart (from Kotlin scripts)", fill="black", font=title_font)

    row_tops = []
    y = margin_y
    for rh in row_heights:
        row_tops.append(y)
        y += rh + panel_gap_y

    node_pos: dict[str, dict[str, tuple[int, int]]] = {}
    node_box: dict[str, tuple[int, int, int, int]] = {}
    node_panel: dict[str, int] = {}
    node_col: dict[str, int] = {}
    used_bottom = margin_y

    for idx, panel in enumerate(panel_specs):
        col = idx % cols
        row = idx // cols
        x0 = margin_x + col * (panel_w + panel_gap_x)
        y0 = row_tops[row]
        ph = panel["height"]
        draw.rounded_rectangle((x0, y0, x0 + panel_w, y0 + ph), radius=8, outline=(160, 160, 160), width=1, fill=(249, 251, 255))
        draw.text((x0 + 8, y0 + 6), panel["title"], fill=(24, 52, 110), font=panel_font)

        placement_min_x = min(v[0] for v in panel["placements"].values())
        placement_max_x = max(v[2] for v in panel["placements"].values())
        placement_w = placement_max_x - placement_min_x
        x_shift = (panel_w - placement_w) // 2 - placement_min_x

        for node, (rx0, ry0, rx1, ry1, title_lines, cond_lines, reward_lines) in panel["placements"].items():
            bx0 = x0 + rx0 + x_shift
            bx1 = x0 + rx1 + x_shift
            by0 = y0 + ry0
            by1 = y0 + ry1
            draw.rounded_rectangle((bx0, by0, bx1, by1), radius=6, outline=(70, 95, 140), width=1, fill="white")
            ty = by0 + 5
            for line in title_lines:
                draw.text((bx0 + 6, ty), line, fill="black", font=node_font)
                ty += 20
            ty += 3
            for line in cond_lines:
                draw.text((bx0 + 6, ty), line, fill="black", font=cond_font)
                ty += 16
            if reward_lines:
                ty += 4
                for line in reward_lines:
                    draw.text((bx0 + 6, ty), line, fill=(128, 0, 170), font=cond_font)
                    ty += 16
            node_pos[node] = {
                "top": ((bx0 + bx1) // 2, by0),
                "bottom": ((bx0 + bx1) // 2, by1),
                "left": (bx0, (by0 + by1) // 2),
                "right": (bx1, (by0 + by1) // 2),
            }
            node_box[node] = (bx0, by0, bx1, by1)
            node_panel[node] = idx
            node_col[node] = col

        used_bottom = max(used_bottom, y0 + ph)

    # Grid pathfinding setup: target around 5x2 cells per small rectangle.
    avg_node_h = int(sum((b[3] - b[1]) for b in node_box.values()) / max(1, len(node_box)))
    cell_w = max(8, node_w // 5)
    cell_h = max(8, avg_node_h // 2)
    grid_max_x = img.size[0] // cell_w
    grid_max_y = img.size[1] // cell_h

    blocked_cells: set[tuple[int, int]] = set()
    for bx0, by0, bx1, by1 in node_box.values():
        reserve_rect(blocked_cells, bx0, by0, bx1, by1, cell_w, cell_h, pad_cells_x=0, pad_cells_y=0)

    routed_edges: list[tuple[list[tuple[int, int]], bool, int]] = []
    edge_items: list[tuple[str, str, bool]] = []
    for src, dsts in edges.items():
        for dst in dsts:
            if src not in node_pos or dst not in node_pos:
                continue
            is_cross_panel = node_panel[src] != node_panel[dst]
            edge_items.append((src, dst, is_cross_panel))

    # Route one-by-one; shortest first.
    edge_items.sort(
        key=lambda t: abs(node_pos[t[0]]["bottom"][0] - node_pos[t[1]]["top"][0])
        + abs(node_pos[t[0]]["bottom"][1] - node_pos[t[1]]["top"][1])
    )
    for src, dst, is_cross_panel in edge_items:
        src_c = node_col[src]
        dst_c = node_col[dst]

        if not is_cross_panel:
            start_px = node_pos[src]["bottom"]
            end_px = node_pos[dst]["top"]
            start_dir = (0, 1)
            end_dir = (0, -1)
        else:
            if dst_c >= src_c:
                start_px = node_pos[src]["right"]
                end_px = node_pos[dst]["left"]
                start_dir = (1, 0)
                end_dir = (-1, 0)
            else:
                start_px = node_pos[src]["left"]
                end_px = node_pos[dst]["right"]
                start_dir = (-1, 0)
                end_dir = (1, 0)

        start_cell = to_grid(start_px[0], start_px[1], cell_w, cell_h)
        end_cell = to_grid(end_px[0], end_px[1], cell_w, cell_h)
        start_out = (start_cell[0] + start_dir[0], start_cell[1] + start_dir[1])
        end_out = (end_cell[0] + end_dir[0], end_cell[1] + end_dir[1])

        local_blocked = set(blocked_cells)
        local_blocked.discard(start_out)
        local_blocked.discard(end_out)

        route_cells: list[tuple[int, int]] | None = None
        if clear_straight_path(start_out, end_out, local_blocked):
            route_cells = [start_out, end_out]
        else:
            route_cells = astar_path(start_out, end_out, local_blocked, grid_max_x, grid_max_y)
        if route_cells is None:
            # Fallback minimal orthogonal route.
            route_cells = [start_out, (start_out[0], end_out[1]), end_out]
        route_cells = simplify_manhattan(route_cells)

        mid_points = [from_grid(cx, cy, cell_w, cell_h) for cx, cy in route_cells]
        poly = build_orthogonal_poly(start_px, mid_points, end_px, start_dir, end_dir)
        routed_edges.append((poly, is_cross_panel, polyline_len(poly)))

        reserve_path(blocked_cells, route_cells, radius=0)
        reserve_path(blocked_cells, route_cells, radius=1)

    routed_edges.sort(key=lambda item: item[2])
    for poly, is_cross_panel, _ in routed_edges:
        if is_cross_panel:
            c = (200, 40, 40)
            draw_polyline(draw, poly, color=c, width=1, dashed=True, dash=6, gap=4)
            if len(poly) >= 2:
                draw_arrow(draw, poly[-2], poly[-1], c, width=1)
        else:
            c = (45, 45, 45)
            draw_polyline(draw, poly, color=c, width=1, dashed=False)
            if len(poly) >= 2:
                draw_arrow(draw, poly[-2], poly[-1], c, width=1)

    seed_text = ", ".join(sorted(s.replace("Event_", "") for s in seeds if s in nodes))
    legend = "Solid: intra-questline progression. Red dashed: cross-panel dependency.\nSeeds from EventSystem.newGame(): " + (seed_text or "(none parsed)")
    legend_lines = wrap_lines(legend, width=130)
    legend_h = 6 * 2 + 13 * len(legend_lines) + 6
    leg_y = used_bottom + 8
    draw.rounded_rectangle((margin_x, leg_y, margin_x + cols * panel_w - 1, leg_y + legend_h), radius=6, outline=(150, 150, 150), width=1, fill=(253, 253, 253))
    draw.text((margin_x + 8, leg_y + 6), "\n".join(legend_lines), fill=(70, 70, 70), font=small_font)

    bg = Image.new("RGB", img.size, "white")
    bbox = ImageChops.difference(img, bg).getbbox()
    if bbox:
        pad = 12
        l = max(0, bbox[0] - pad)
        t = max(0, bbox[1] - pad)
        r = min(img.size[0], bbox[2] + pad)
        b = min(img.size[1], bbox[3] + pad)
        img = img.crop((l, t, r, b))

    output.parent.mkdir(parents=True, exist_ok=True)
    img.save(output)


def main() -> int:
    args = parse_args()
    events_dir = args.events_dir.resolve()
    event_system_path = args.event_system.resolve()
    output = args.output.resolve()

    if not events_dir.exists():
        raise FileNotFoundError(f"Events directory not found: {events_dir}")
    if not event_system_path.exists():
        raise FileNotFoundError(f"EventSystem.kt not found: {event_system_path}")

    infos: dict[str, EventInfo] = {}
    for path in sorted(events_dir.glob("Event_*.kt")):
        info = parse_event_file(path, max_conditions=max(1, args.max_conditions))
        if info is None:
            continue
        if not args.include_procedural and is_procedural(info.name):
            continue
        infos[info.name] = info

    edges: dict[str, set[str]] = defaultdict(set)
    for info in infos.values():
        for nxt in info.next_events:
            if nxt in infos:
                edges[info.name].add(nxt)
        edges.setdefault(info.name, set())

    seeds = parse_new_game_seeds(event_system_path)
    render_flowchart(infos, edges, seeds, output)
    print(f"Wrote {output}")
    print(f"Events: {len(infos)} | Edges: {sum(len(v) for v in edges.values())}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
