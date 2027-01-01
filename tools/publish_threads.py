"""Publish a Threads devlog post with dry-run default and duplicate protection.

Usage examples:
  python tools/publish_threads.py --text "Connecting devlog automation test."
  python tools/publish_threads.py --text-file devlog/drafts/post.txt --publish
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path


ROOT = Path(__file__).resolve().parent.parent
DEFAULT_STATE_FILE = ROOT / "devlog" / "drafts" / "threads-publish-state.json"
TRANSIENT_STATUS_CODES = {429, 500, 502, 503, 504}


class PublishError(RuntimeError):
    """Raised when a publish request fails in a non-retriable way."""


@dataclass(frozen=True)
class PublishPayload:
    text: str
    media_paths: tuple[str, ...]

    def fingerprint(self) -> str:
        normalized = {
            "text": self.text,
            "media_paths": list(self.media_paths),
        }
        digest = hashlib.sha256(json.dumps(normalized, ensure_ascii=False, sort_keys=True).encode("utf-8")).hexdigest()
        return digest


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Publish Threads post for the devlog workflow.")
    text_input = parser.add_mutually_exclusive_group(required=True)
    text_input.add_argument("--text", help="Post text.")
    text_input.add_argument("--text-file", help="Path to a UTF-8 text file containing post text.")

    parser.add_argument(
        "--media",
        action="append",
        default=[],
        help="Reserved for future image/video support. For now, only text posts are supported.",
    )
    parser.add_argument(
        "--state-file",
        default=str(DEFAULT_STATE_FILE.relative_to(ROOT)),
        help="Path to publish state JSON relative to repo root (default: devlog/drafts/threads-publish-state.json).",
    )
    parser.add_argument("--publish", action="store_true", help="Perform real publish. Without this flag, script runs in dry-run.")
    parser.add_argument("--allow-duplicate", action="store_true", help="Allow publishing even if the same payload was posted before.")
    parser.add_argument("--max-retries", type=int, default=2, help="Max retries on transient API errors (default: 2).")
    parser.add_argument("--retry-delay-seconds", type=float, default=2.0, help="Base delay in seconds between retries.")
    parser.add_argument("--timeout-seconds", type=float, default=20.0, help="HTTP timeout seconds per request.")
    return parser.parse_args()


def read_post_text(args: argparse.Namespace) -> str:
    if args.text is not None:
        text = args.text
    else:
        file_path = resolve_path(args.text_file)
        if not file_path.exists():
            raise FileNotFoundError(f"Text file not found: {file_path}")
        text = file_path.read_text(encoding="utf-8")
    text = text.strip()
    if not text:
        raise ValueError("Post text is empty.")
    return text


def resolve_path(path: str) -> Path:
    candidate = Path(path)
    if candidate.is_absolute():
        return candidate
    return (ROOT / candidate).resolve()


def display_path(path: Path) -> str:
    try:
        return str(path.relative_to(ROOT))
    except ValueError:
        return str(path)


def load_state(state_path: Path) -> dict:
    if not state_path.exists():
        return {"published": {}}
    try:
        data = json.loads(state_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise PublishError(f"Invalid state file JSON: {state_path}") from exc
    if not isinstance(data, dict):
        raise PublishError("State file must contain a JSON object.")
    published = data.get("published")
    if not isinstance(published, dict):
        data["published"] = {}
    return data


def save_state_atomic(state_path: Path, state: dict) -> None:
    state_path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile("w", delete=False, encoding="utf-8", dir=str(state_path.parent), suffix=".tmp") as tmp:
        json.dump(state, tmp, ensure_ascii=False, indent=2, sort_keys=True)
        tmp.write("\n")
        temp_name = tmp.name
    Path(temp_name).replace(state_path)


def require_env(name: str) -> str:
    value = os.getenv(name)
    if not value:
        raise PublishError(f"Missing environment variable: {name}")
    return value


def summarize_api_error(status: int, body: str) -> str:
    try:
        parsed = json.loads(body)
    except json.JSONDecodeError:
        return f"HTTP {status}: {body[:300]}"

    if isinstance(parsed, dict):
        error = parsed.get("error")
        if isinstance(error, dict):
            message = error.get("message", "Unknown API error")
            code = error.get("code")
            error_type = error.get("type")
            return f"HTTP {status}: {message} (type={error_type}, code={code})"
    return f"HTTP {status}: {body[:300]}"


def post_form(url: str, form_data: dict[str, str], timeout_seconds: float) -> dict:
    encoded = urllib.parse.urlencode(form_data).encode("utf-8")
    request = urllib.request.Request(url=url, data=encoded, method="POST")
    request.add_header("Content-Type", "application/x-www-form-urlencoded")
    try:
        with urllib.request.urlopen(request, timeout=timeout_seconds) as response:
            response_body = response.read().decode("utf-8")
            return json.loads(response_body)
    except urllib.error.HTTPError as exc:
        body = exc.read().decode("utf-8", errors="replace")
        message = summarize_api_error(exc.code, body)
        if exc.code in TRANSIENT_STATUS_CODES:
            raise TimeoutError(message) from exc
        raise PublishError(message) from exc
    except urllib.error.URLError as exc:
        raise TimeoutError(f"Network error: {exc.reason}") from exc


def with_retries(label: str, max_retries: int, retry_delay_seconds: float, fn):
    attempt = 0
    while True:
        try:
            return fn()
        except TimeoutError as exc:
            if attempt >= max_retries:
                raise PublishError(f"{label} failed after retries: {exc}") from exc
            delay = retry_delay_seconds * (2**attempt)
            print(f"{label} transient failure: {exc}. Retrying in {delay:.1f}s...")
            time.sleep(delay)
            attempt += 1


def create_text_container(user_id: str, access_token: str, text: str, max_retries: int, retry_delay_seconds: float, timeout_seconds: float) -> str:
    url = f"https://graph.threads.com/v1.0/{user_id}/threads"

    def do_request():
        return post_form(
            url=url,
            form_data={
                "media_type": "TEXT",
                "text": text,
                "access_token": access_token,
            },
            timeout_seconds=timeout_seconds,
        )

    result = with_retries("Create container", max_retries, retry_delay_seconds, do_request)
    container_id = result.get("id")
    if not container_id:
        raise PublishError("Container creation succeeded without id.")
    return container_id


def publish_container(user_id: str, access_token: str, creation_id: str, max_retries: int, retry_delay_seconds: float, timeout_seconds: float) -> str:
    url = f"https://graph.threads.com/v1.0/{user_id}/threads_publish"

    def do_request():
        return post_form(
            url=url,
            form_data={
                "creation_id": creation_id,
                "access_token": access_token,
            },
            timeout_seconds=timeout_seconds,
        )

    result = with_retries("Publish container", max_retries, retry_delay_seconds, do_request)
    post_id = result.get("id")
    if not post_id:
        raise PublishError("Publish succeeded without post id.")
    return post_id


def main() -> int:
    args = parse_args()
    text = read_post_text(args)
    state_path = resolve_path(args.state_file)
    state = load_state(state_path)
    payload = PublishPayload(text=text, media_paths=tuple(args.media))
    fingerprint = payload.fingerprint()
    published = state.setdefault("published", {})

    if args.media:
        raise PublishError("Media posting is not enabled yet. Start with text-only publish, then add media support.")

    if fingerprint in published and not args.allow_duplicate:
        existing = published[fingerprint]
        print("Duplicate post blocked.")
        print(f"- fingerprint: {fingerprint}")
        print(f"- existing_post_id: {existing.get('post_id', 'unknown')}")
        print("Use --allow-duplicate to override.")
        return 0

    print("Threads publish request")
    print(f"- mode: {'PUBLISH' if args.publish else 'DRY RUN'}")
    print(f"- text_length: {len(text)}")
    print(f"- fingerprint: {fingerprint}")
    print(f"- state_file: {display_path(state_path)}")

    app_id = os.getenv("THREADS_APP_ID")
    app_secret = os.getenv("THREADS_APP_SECRET")
    if not app_id or not app_secret:
        print("Warning: THREADS_APP_ID/THREADS_APP_SECRET are not set. This is okay for dry-run and text publish,")
        print("but keep them configured for token lifecycle operations.")

    if not args.publish:
        print("Dry run complete. Add --publish to perform real API calls.")
        return 0

    access_token = require_env("THREADS_ACCESS_TOKEN")
    user_id = require_env("THREADS_USER_ID")

    created_id = create_text_container(
        user_id=user_id,
        access_token=access_token,
        text=text,
        max_retries=max(0, args.max_retries),
        retry_delay_seconds=max(0.1, args.retry_delay_seconds),
        timeout_seconds=max(1.0, args.timeout_seconds),
    )
    post_id = publish_container(
        user_id=user_id,
        access_token=access_token,
        creation_id=created_id,
        max_retries=max(0, args.max_retries),
        retry_delay_seconds=max(0.1, args.retry_delay_seconds),
        timeout_seconds=max(1.0, args.timeout_seconds),
    )

    published[fingerprint] = {
        "post_id": post_id,
        "created_container_id": created_id,
        "published_at_utc": datetime.now(timezone.utc).isoformat(),
        "text_preview": text[:120],
    }
    save_state_atomic(state_path, state)

    print("Publish succeeded.")
    print(f"- post_id: {post_id}")
    print(f"- state_saved: {display_path(state_path)}")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except PublishError as exc:
        print(f"Publish failed: {exc}")
        raise SystemExit(1)
