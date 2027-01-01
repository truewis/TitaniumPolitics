"""Build a deterministic devlog context document from git, notes, and media metadata.

Usage example:
  python tools/prepare_devlog.py --since "7 days ago"
"""
from __future__ import annotations

import argparse
import subprocess
from collections import Counter
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path


ROOT = Path(__file__).resolve().parent.parent
DEFAULT_NOTES_GLOB = "devlog/notes/*.md"
DEFAULT_OUTPUT_DIR = ROOT / "devlog" / "drafts"


@dataclass(frozen=True)
class GitWindow:
    since: str
    until: str | None
    max_commits: int
    max_files: int


def run_git(args: list[str]) -> str:
    completed = subprocess.run(
        ["git", "--no-pager", *args],
        cwd=ROOT,
        check=True,
        text=True,
        capture_output=True,
    )
    return completed.stdout.strip()


def collect_commit_lines(window: GitWindow) -> list[str]:
    cmd = [
        "log",
        f"--since={window.since}",
        f"--max-count={window.max_commits}",
        "--date=short",
        "--pretty=format:- %h %ad %s (%an)",
    ]
    if window.until:
        cmd.append(f"--until={window.until}")
    output = run_git(cmd)
    if not output:
        return []
    return output.splitlines()


def collect_changed_files(window: GitWindow) -> list[tuple[str, int]]:
    cmd = [
        "log",
        f"--since={window.since}",
        "--pretty=format:",
        "--name-only",
    ]
    if window.until:
        cmd.append(f"--until={window.until}")

    output = run_git(cmd)
    counter: Counter[str] = Counter()
    for line in output.splitlines():
        name = line.strip()
        if not name:
            continue
        counter[name] += 1
    return counter.most_common(window.max_files)


def collect_notes(notes_glob: str, max_notes: int) -> list[Path]:
    candidates = sorted(ROOT.glob(notes_glob))
    filtered = [p for p in candidates if p.is_file() and p.name.lower() not in {"template.md", ".gitkeep"}]
    return filtered[-max_notes:] if max_notes > 0 else filtered


def parse_media_list_file(path: Path) -> list[str]:
    items: list[str] = []
    for line in path.read_text(encoding="utf-8").splitlines():
        trimmed = line.strip()
        if not trimmed or trimmed.startswith("#"):
            continue
        items.append(trimmed)
    return items


def collect_media_items(media_items: list[str], media_list: str | None) -> list[str]:
    result = list(media_items)
    if media_list:
        list_path = (ROOT / media_list).resolve()
        if not list_path.exists():
            raise FileNotFoundError(f"Media list not found: {list_path}")
        result.extend(parse_media_list_file(list_path))
    return result


def render_changed_files(changed_files: list[tuple[str, int]]) -> str:
    if not changed_files:
        return "- No file changes found in the selected window."
    lines = []
    for file_path, count in changed_files:
        lines.append(f"- `{file_path}` ({count} commit touch{'es' if count != 1 else ''})")
    return "\n".join(lines)


def render_notes(notes: list[Path]) -> str:
    if not notes:
        return "_No note files found for this run._"

    sections = []
    for note in notes:
        relative = note.relative_to(ROOT)
        body = note.read_text(encoding="utf-8").strip()
        sections.append(f"### {relative}\n\n{body if body else '_Empty note file_'}")
    return "\n\n".join(sections)


def render_media(media: list[str]) -> str:
    if not media:
        return "- No media selected."

    lines = []
    for item in media:
        p = (ROOT / item).resolve()
        if p.exists():
            rel = p.relative_to(ROOT)
            size_mb = p.stat().st_size / (1024 * 1024)
            lines.append(f"- `{rel}` ({size_mb:.1f} MB)")
        else:
            lines.append(f"- `{item}` (missing: verify path)")
    return "\n".join(lines)


def build_output_path(requested: str | None) -> Path:
    if requested:
        out_path = (ROOT / requested).resolve()
        out_path.parent.mkdir(parents=True, exist_ok=True)
        return out_path

    DEFAULT_OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
    timestamp = datetime.now().strftime("%Y%m%d_%H%M%S")
    return DEFAULT_OUTPUT_DIR / f"devlog-context-{timestamp}.md"


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Prepare deterministic context for Copilot devlog drafting.")
    parser.add_argument("--since", default="7 days ago", help='Git window start (default: "7 days ago").')
    parser.add_argument("--until", default=None, help="Optional Git window end timestamp.")
    parser.add_argument("--max-commits", type=int, default=30, help="Max commits to include.")
    parser.add_argument("--max-files", type=int, default=20, help="Max changed files to include.")
    parser.add_argument("--notes-glob", default=DEFAULT_NOTES_GLOB, help="Glob for note files.")
    parser.add_argument("--max-notes", type=int, default=5, help="Max note files to include.")
    parser.add_argument(
        "--media",
        action="append",
        default=[],
        help="Media path relative to repo root. Repeat for multiple files.",
    )
    parser.add_argument(
        "--media-list",
        default=None,
        help="Relative path to a text/markdown file containing one media path per line.",
    )
    parser.add_argument(
        "--output",
        default=None,
        help="Output markdown path relative to repo root. Defaults to devlog/drafts/devlog-context-<timestamp>.md",
    )
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    window = GitWindow(
        since=args.since,
        until=args.until,
        max_commits=max(1, args.max_commits),
        max_files=max(1, args.max_files),
    )

    commit_lines = collect_commit_lines(window)
    changed_files = collect_changed_files(window)
    notes = collect_notes(args.notes_glob, max(0, args.max_notes))
    media = collect_media_items(args.media, args.media_list)
    output_path = build_output_path(args.output)

    generated_at = datetime.now().isoformat(timespec="seconds")
    window_text = f"since={window.since}" + (f", until={window.until}" if window.until else "")
    note_list = "\n".join(f"- `{note.relative_to(ROOT)}`" for note in notes) if notes else "- None"

    markdown = f"""# Devlog context

Generated: `{generated_at}`
Window: `{window_text}`

## Git commit summary
{chr(10).join(commit_lines) if commit_lines else "- No commits in selected window."}

## Most touched files
{render_changed_files(changed_files)}

## Included notes
{note_list}

## Notes content
{render_notes(notes)}

## Selected media
{render_media(media)}
"""
    output_path.write_text(markdown, encoding="utf-8")
    print(f"Wrote {output_path.relative_to(ROOT)}")
    print(f"Included {len(commit_lines)} commits, {len(changed_files)} files, {len(notes)} notes, {len(media)} media entries.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
