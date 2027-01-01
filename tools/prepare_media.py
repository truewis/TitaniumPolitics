"""Prepare gameplay media with safe ffmpeg defaults.

Usage example:
  python tools/prepare_media.py --input path\\to\\clip.mp4 --start 00:00:08 --duration 00:00:12

By default this prints commands only. Pass --execute to run them.
"""
from __future__ import annotations

import argparse
import shlex
import shutil
import subprocess
from pathlib import Path


ROOT = Path(__file__).resolve().parent.parent


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Prepare clip variants and thumbnails using ffmpeg.")
    parser.add_argument("--input", required=True, help="Input media path, absolute or relative to repository root.")
    parser.add_argument(
        "--output-dir",
        default="devlog/drafts/media",
        help="Output directory relative to repository root (default: devlog/drafts/media).",
    )
    parser.add_argument("--start", default=None, help="Trim start timestamp (e.g. 00:00:08 or 8.5).")
    parser.add_argument("--duration", default=None, help="Trim duration timestamp (e.g. 00:00:12 or 12).")
    parser.add_argument("--width", type=int, default=None, help="Optional output width. Height keeps aspect ratio.")
    parser.add_argument("--fps", type=int, default=None, help="Optional output FPS.")
    parser.add_argument("--crf", type=int, default=23, help="x264 CRF quality (lower is better).")
    parser.add_argument(
        "--preset",
        default="medium",
        choices=["ultrafast", "superfast", "veryfast", "faster", "fast", "medium", "slow", "slower", "veryslow"],
        help="x264 preset (default: medium).",
    )
    parser.add_argument(
        "--thumbnail-at",
        action="append",
        default=[],
        help="Timestamp for thumbnail extraction. Repeat this flag to generate multiple thumbnails.",
    )
    parser.add_argument("--overwrite", action="store_true", help="Overwrite output files if they exist.")
    parser.add_argument("--execute", action="store_true", help="Run ffmpeg commands. Without this flag, print only.")
    return parser.parse_args()


def as_repo_path(value: str) -> Path:
    candidate = Path(value)
    if candidate.is_absolute():
        return candidate
    return (ROOT / candidate).resolve()


def render_cmd(parts: list[str]) -> str:
    return " ".join(shlex.quote(p) for p in parts)


def build_video_cmd(
    ffmpeg_bin: str,
    input_path: Path,
    output_path: Path,
    start: str | None,
    duration: str | None,
    width: int | None,
    fps: int | None,
    crf: int,
    preset: str,
    overwrite: bool,
) -> list[str]:
    cmd = [ffmpeg_bin, "-y" if overwrite else "-n", "-i", str(input_path)]
    if start:
        cmd.extend(["-ss", start])
    if duration:
        cmd.extend(["-t", duration])

    filters = []
    if width:
        filters.append(f"scale={width}:-2")
    if fps:
        filters.append(f"fps={fps}")
    if filters:
        cmd.extend(["-vf", ",".join(filters)])

    cmd.extend(
        [
            "-c:v",
            "libx264",
            "-preset",
            preset,
            "-crf",
            str(crf),
            "-pix_fmt",
            "yuv420p",
            "-movflags",
            "+faststart",
            "-c:a",
            "aac",
            "-b:a",
            "128k",
            str(output_path),
        ]
    )
    return cmd


def build_thumbnail_cmd(
    ffmpeg_bin: str,
    input_path: Path,
    output_path: Path,
    timestamp: str,
    overwrite: bool,
) -> list[str]:
    return [
        ffmpeg_bin,
        "-y" if overwrite else "-n",
        "-ss",
        timestamp,
        "-i",
        str(input_path),
        "-vframes",
        "1",
        str(output_path),
    ]


def run_commands(commands: list[list[str]]) -> None:
    for cmd in commands:
        subprocess.run(cmd, check=True, cwd=ROOT)


def main() -> int:
    args = parse_args()
    input_path = as_repo_path(args.input)
    if not input_path.exists():
        raise FileNotFoundError(f"Input media not found: {input_path}")

    output_dir = as_repo_path(args.output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)

    stem = input_path.stem
    out_video = output_dir / f"{stem}_prep.mp4"
    ffmpeg_bin = shutil.which("ffmpeg") or "ffmpeg"

    commands: list[list[str]] = [
        build_video_cmd(
            ffmpeg_bin=ffmpeg_bin,
            input_path=input_path,
            output_path=out_video,
            start=args.start,
            duration=args.duration,
            width=args.width,
            fps=args.fps,
            crf=args.crf,
            preset=args.preset,
            overwrite=args.overwrite,
        )
    ]

    for index, timestamp in enumerate(args.thumbnail_at, start=1):
        thumbnail = output_dir / f"{stem}_thumb_{index:02}.png"
        commands.append(
            build_thumbnail_cmd(
                ffmpeg_bin=ffmpeg_bin,
                input_path=input_path,
                output_path=thumbnail,
                timestamp=timestamp,
                overwrite=args.overwrite,
            )
        )

    print("Planned ffmpeg commands:")
    for command in commands:
        print(f"- {render_cmd(command)}")

    if not args.execute:
        print("Dry run only. Re-run with --execute to run ffmpeg.")
        return 0

    if shutil.which("ffmpeg") is None:
        raise RuntimeError("ffmpeg is not available on PATH. Install ffmpeg or run without --execute.")

    run_commands(commands)
    print(f"Generated media in {output_dir.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
