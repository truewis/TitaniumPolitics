# TitaniumPolitics

Titanium Politics is a narrative-heavy strategy drama set on a fragile station where every conversation can shift the balance of power: through tense exchanges with officers, workers, and political figures, you uncover fear, loyalty, ambition, and survival instincts in a society that cannot afford collapse. Your choices of whom to trust, support, or oppose shape how its factions respond and whether order, reform, or conflict defines the station’s future.

## Platforms

- `core`: Main module with the application logic shared by all platforms.
- `lwjgl3`: Primary desktop platform using LWJGL3; was called 'desktop' in older docs.
- `headless`: Desktop platform without a graphical interface.
- `teavm`: Web backend that supports most JVM languages.

## Gradle

This project uses [Gradle](https://gradle.org/) to manage dependencies.
The Gradle wrapper was included, so you can run Gradle tasks using `gradlew.bat` or `./gradlew` commands.
Useful Gradle tasks and flags:

- `--continue`: when using this flag, errors will not stop the tasks from running.
- `--daemon`: thanks to this flag, Gradle daemon will be used to run chosen tasks.
- `--offline`: when using this flag, cached dependency archives will be used.
- `--refresh-dependencies`: this flag forces validation of all dependencies. Useful for snapshot versions.
- `build`: builds sources and archives of every project.
- `cleanEclipse`: removes Eclipse project data.
- `cleanIdea`: removes IntelliJ project data.
- `clean`: removes `build` folders, which store compiled classes and built archives.
- `eclipse`: generates Eclipse project data.
- `headless:run`: starts the headless application. Note: if headless sources were not modified - and the application still creates `ApplicationListener` from `core` project - this task might fail due to no graphics support.
- `idea`: generates IntelliJ project data.
- `lwjgl3:jar`: builds application's runnable jar, which can be found at `lwjgl3/build/libs`.
- `lwjgl3:run`: starts the application.
- `teavm:build`: builds the JavaScript application into the build/dist/webapp folder.
- `teavm:run`: serves the JavaScript application at http://localhost:8080 via a local Jetty server.
- `test`: runs unit tests (if any).

Note that most tasks that are not specific to a single project can be run with `name:` prefix, where the `name` should be replaced with the ID of a specific project.
For example, `core:clean` removes `build` folder only from the `core` project.

## Faster GUI testing

Set `GUI_FAST_FONTS=true` when launching the desktop application to replace the generated fonts with LibGDX's default bitmap fonts. For example, in PowerShell:

```powershell
$env:GUI_FAST_FONTS = "true"
.\gradlew.bat lwjgl3:run
```

This mode is for functional GUI testing, not visual or localization testing: font sizes and layout differ, and Korean and other unsupported characters will not render. Unset the variable to restore normal fonts. Skin, game, and asset loading are unchanged, so the improvement depends on which startup phase is slow.

To compare startup phases, set `GUI_STARTUP_PROFILE=true` for both launches and compare the `STARTUP_PROFILE` log entries. Timings cover fonts, skin, game initialization, game-stage asset loading, interface construction, and the first rendered game frame; they exclude Gradle and launcher startup.

Character portraits and emotion images load the first time they are displayed and remain cached for the current game stage. Large images may briefly delay their first appearance.

## Devlog workflow (manual publishing phase)

This repository includes a lightweight "development -> context -> draft -> manual publish" workflow under `devlog/` and `tools/`.

1. Capture short notes in `devlog/notes/` using `devlog/notes/TEMPLATE.md`.
2. Build context from commits + notes + selected media paths:

   ```powershell
   python tools/prepare_devlog.py --since "7 days ago"
   ```

3. Optionally prepare clips/thumbnails with FFmpeg (dry-run by default):

   ```powershell
   python tools/prepare_media.py --input path\to\clip.mp4 --start 00:00:08 --duration 00:00:12
   ```

4. Open `devlog/prompts/social-update.md` in Copilot Chat together with the generated context file.
5. Review with `devlog/prompts/pre-publish-checklist.md`, then publish manually.

Notes:
- `prepare_devlog.py` is deterministic and does not call AI services.
- `prepare_media.py` prints FFmpeg commands unless you pass `--execute`.
- Manual publishing is intentional in this phase to avoid accidental posts and API churn.

### IntelliJ Threads publish tool (step 9)

For private self-posting tests, use `tools/publish_threads.py` with **dry-run by default** and explicit `--publish`.

Run configs included:
- `Publish Threads dry run`
- `Publish Threads (real)`

Required environment variables for real publish:

```text
THREADS_ACCESS_TOKEN
THREADS_USER_ID
```

Recommended (for broader token lifecycle tooling, not required for text publish):

```text
THREADS_APP_ID
THREADS_APP_SECRET
```

Examples:

```powershell
# Dry-run (no API calls)
python tools/publish_threads.py --text "게임 개발 기록을 공유하기 위한 게시 도구를 연결하고 있습니다. 첫 연결 테스트입니다."

# Real publish
python tools/publish_threads.py --text-file devlog/drafts/post.txt --publish
```

Behavior:
- Secrets are read from environment variables only.
- Script never logs token/secret values.
- Duplicate payloads are blocked using a fingerprint + local state file (`devlog/drafts/threads-publish-state.json`).
- Retries are bounded (`--max-retries`) and never infinite.
- Media posting is intentionally disabled for now; start with text posts first.
