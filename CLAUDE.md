# CLAUDE.md — VictorFiles

VictorFiles (formerly File-Manager) is a standalone Android file manager with power tools: editors, archives, APK tools, network and cloud drives, a terminal, root and Shizuku. Package `ai.victorious.filemanager` (debug: `ai.victorious.filemanager.debug`). The [README](README.md) and [docs/](docs/) are thorough; this file is the short version for agents.

## Non-negotiables

- **Standalone.** No companion app is required. DroidCommand AI is optional, and removing it disables nothing.
- **No AI of its own.** No built-in assistant and nowhere to enter an AI endpoint or key.
- **Off by default:** root, Shizuku, external control, the built-in FTP, SFTP and web servers. Keep it that way.
- **Fleet bridge** ([docs/FLEET_BRIDGE.md](docs/FLEET_BRIDGE.md)): an optional EXTERNAL_NODE over Messenger and the JSON envelope, not a bound companion. Private operations require a verified caller pin (PR #74). Media folder access is scoped to exact folders the owner picked ([docs/SCOPED_MEDIA_FOLDER_GRANTS.md](docs/SCOPED_MEDIA_FOLDER_GRANTS.md)); never widen it to blanket file access.
- **Signing** ([docs/SIGNING.md](docs/SIGNING.md)): VictorFiles has its own debug and release keystores, never the shared fleet key. Never commit a keystore or its passwords, and never print them.
- Plugins and scripts are declarative; no dex or class loading.

## Modules

- `:core`: pure JVM logic (paths, `FileIo`, operation queue and undo, trash, search, archives, networking, fleet envelope). Unit-tested without an emulator.
- `:app`: Jetpack Compose and Material 3 UI, services, the Messenger bridge.
- `:ffmpeg-decoder`: the Media3 FFmpeg decoder; its native part builds only when the FFmpeg libraries are present ([docs/FFMPEG_MEDIA.md](docs/FFMPEG_MEDIA.md)).

## Build and test

JDK 17 and Android SDK platform 35.

```sh
./gradlew :core:test :app:testDebugUnitTest   # unit tests, no device
./gradlew :app:lintDebug                      # lint, fails on errors
./gradlew :app:assembleDebug                  # debug APK
```

CI (`.github/workflows/ci.yml`) runs those plus an API 34 emulator smoke test ([docs/TESTING.md](docs/TESTING.md)). Pre-releases are published by hand ([docs/RELEASING.md](docs/RELEASING.md)).

## Where it stands

- Default look (Dec 2026): Dark + **Victorious blue** (`Palette.VICTORIOUS`, blue on navy-black from the launcher icon). A one-time `blue_default_v1` migration moves Classic and Fleet neon users to it. Classic's dark and light schemes now set every container role, so Material's baseline purple no longer leaks into folder badges and chips.
- My PC (Dec 2026): profiles have a kind (PC, VictorLinux, VictorCloud) and a send folder; **Send to PC** (cloud-upload icon in the selection bar header) queues the existing verified upload jobs to a saved PC. Guides: `docs/VICTORLINUX.md`, `docs/VICTORCLOUD.md`. VictorLinux live editions get a new SSH host key every boot; a changed key still hard-stops, and the identity-changed warning has an explicit "It matches, pin the new key" button (design §7). Next: quick links and `.gguf` send.
- The newest published pre-release is v0.1.2 (2026-10-31). It predates the Files chrome redesign (#68) and the scrollable App Manager tabs, so a phone on v0.1.2 still shows the old bottom gap and wrapped tab labels; the CI `app-debug` artifact on `main` has the fixes.

- Version `0.1.1`. Pre-releases are debug-signed and not device-tested.
- The last `main` run (2026-12-12, `bf5bc13`) failed only in **Android lint**, because Maven Central answered 429 (too many requests) while Gradle fetched lint's dependencies. The same commit passed on its PR branch. It is not a code failure; the next run should pass.

*Victorious Framework*

## Standing documentation rule

Whenever you add a feature, add new code, or merge a PR that changes behavior in this repo, you MUST:

1. Update this repo's README to mirror the change, so a reader knows what the project does now.
2. Record the change for the Fleet Guide handbook (the offline fleet to-do manual maintained by the Fleet Guide bot), so the handbook stays current.

Shared fleet standard: [victorious-fleet CLAUDE.md](https://github.com/Victorious93/victorious-fleet/blob/main/CLAUDE.md) and [fleet-manifest ROADMAP.md](https://github.com/Victorious93/fleet-manifest/blob/main/ROADMAP.md).
