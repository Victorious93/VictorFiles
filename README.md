<p align="center">
  <img src="docs/assets/logo.png" alt="VictorFiles logo" width="168">
</p>

<h1 align="center">VictorFiles</h1>

<p align="center">
  <b>A fast, standalone Android file manager with power tools.</b><br>
  Editors, archives, APK tools, network and cloud drives, a terminal, root and Shizuku,<br>
  in one app that works fully on its own.
</p>

<p align="center">
  <a href="https://github.com/Victorious93/VictorFiles/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/Victorious93/VictorFiles/actions/workflows/ci.yml/badge.svg"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white">
  <img alt="Kotlin 2.4" src="https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white">
  <a href="https://victorious-framework.pages.dev"><img alt="Victorious Framework" src="https://img.shields.io/badge/Victorious-Framework-FF2BD6?labelColor=0B0F1A"></a>
  <img alt="Jetpack Compose and Material 3" src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white">
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#install">Install</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="#documentation">Docs</a> ·
  <a href="#victorious-fleet">Fleet</a>
</p>

---

## Why VictorFiles

- **Works on its own.** No companion app is needed. DroidCommand AI is optional, and removing it disables nothing.
- **One pane by default.** Two panes and tabs are a setting away (Settings → Appearance → *Two file panes*).
- **No AI of its own.** There is no built-in assistant and nowhere to enter an AI endpoint or key. The only AI that can connect is [DroidCommand AI](https://github.com/Victorious93/droidcommand-AI), and only if you switch external control on. It is off by default.
- **Built from scratch** on open-source libraries with compatible licences. The docs say where each one is used.

## Features

| Area | What you get |
| --- | --- |
| **Browse and organise** | One pane or two, with tabs · copy, move, delete and rename through an operation queue with **undo** · batch rename (find/replace or regex, case, counters) · bookmarks · trash on the same volume, with restore · indexed search · sort, filter and hidden files · properties with MD5, SHA-1 and SHA-256 · one-pass storage analyzer (largest files, space by type) and a fast multi-threaded duplicate finder<br>[Manual](docs/MANUAL.md) · [Browsing](docs/BROWSING.md) · [Batch rename](docs/BATCH_RENAME.md) · [Storage and duplicates](docs/STORAGE_DUPES.md) |
| **View and edit** | Text and code editor with syntax highlighting, find/replace and undo · hex editor · line-by-line diff · image, PDF and font previews and a thumbnail gallery · **Media Pro** video and music player (AndroidX Media3, background audio) · photo tools (EXIF view, edit and strip; batch resize, convert and compress) · Obsidian-style notes vault<br>[Media](docs/MEDIA.md) · [Media Pro](docs/MEDIA_PRO.md) · [Photo tools](docs/PHOTO_TOOLS.md) · [Notes](docs/NOTES.md) |
| **Archives** | ZIP, JAR and APK (create and extract, including AES-256 passwords) · 7z (create and extract, including AES-256 passwords) · TAR, `.tar.gz`, `.tar.bz2`, `.tar.xz` · single `.gz`, `.bz2` and `.xz` files · RAR (extract only). Paths that try to escape the extract folder are blocked.<br>[Archives](docs/ARCHIVES.md) |
| **APK and developer tools** | APK info, install, sign (v1/v2/v3), rebuild and extract · DEX and smali browser · readable **Java view** · binary manifest and ARSC editing · compare two APKs · static patch presets behind an explicit authorization gate · App Manager Pro · **Developer Studio** can search every ARSC resource, compare two locales, filter blank targets, and review a plain XML draft before **Apply reviewed draft** writes a separate ARSC file (it will not overwrite an earlier export) · DEX ↔ JAR and JAR → multidex ZIP accept a compatible Java 9–17 JAR after conservative checks; Java 8 and earlier stay the baseline, and newer Java APIs are not backported<br>[APK tools](docs/APK_TOOLS.md) · [Developer Studio](docs/DEVELOPER_STUDIO.md) · [Java view](docs/JAVA_VIEW.md) · [Deep edit](docs/APK_DEEP_EDIT.md) · [DEX and ARSC](docs/MT_NP_FINISH.md) · [Patch presets](docs/PATCH_PRESETS.md) · [App Manager](docs/APP_MANAGER.md) |
| **Power tools** | Root (libsu) and Shizuku backends, both **off by default** · built-in PTY terminal · declarative plugins and a script runner (no dex or class loading) · Quick Settings tiles, a bookmarks widget and a share target<br>[Power tools](docs/POWER_TOOLS.md) · [Plugins](docs/PLUGINS.md) |
| **Network and cloud** | FTP, FTPS, SFTP, SMB and WebDAV connections that open as tabs · Google Drive, Dropbox, OneDrive and S3-compatible stores (AWS S3, Cloudflare R2, Backblaze B2, MinIO) · Wi-Fi transfer with an optional PIN, rate-limited against guessing · built-in FTP, SFTP and web servers, off by default · one-way and two-way **folder sync** with a dry-run preview · **My PC**: your Linux PC, VictorLinux machine or VictorCloud server over pinned, key-only SFTP, with resumable checked transfers and **Send to PC** from the selection bar. If a saved PC answers with a different SSH host key, My PC stays blocked and shows **This PC's identity changed**. The pin is replaced only if you compare the new key and tap **It matches, pin the new key**; nothing re-pins on its own. A cloud provider shows *(Not configured)* when the build has no client ID for it.<br>[Network](docs/NETWORK.md) · [My PC](docs/MYPC.md) · [Cloud](docs/CLOUD.md) · [Server mode](docs/SERVER_MODE.md) · [Folder sync](docs/FOLDER_SYNC.md) |
| **Privacy and security** | Secure folder (AES-256-GCM, unlocked with biometrics or your device PIN) · saved archive passwords kept in the Android Keystore · external control from other apps is off by default and limited to an allowlist<br>[Secure folder](docs/SECURE_FOLDER.md) · [Fleet bridge](docs/FLEET_BRIDGE.md) |
| **Look and feel** | System, Light, Dark and AMOLED modes · seven colour themes (Classic, Cyber, Terminal, Ocean, Ember, Rose, Graphite) · Material You dynamic colour and accents · navigation rail and side-by-side panes on tablets and foldables · a launch screen that is never white |

## Install

**Requirements:** Android 8.0 or newer (API 26).

| Where | What you get |
| --- | --- |
| **CI artifact** | Open the latest run under *Actions → CI* and download `app-debug`. It is kept for one day, and the upload is best-effort: it is skipped if the account's Actions storage quota is full. |
| **Pre-release** | Debug-signed and sideload-only, published by hand with the *CI* workflow. Not device-tested and not production-signed. See [Releasing](docs/RELEASING.md). |
| **Build it yourself** | See [Build from source](#build-from-source). |

**First run.** Grant **all-files access** (Android 11 and newer) for fast browsing of shared storage. Without it the app still runs against its own folders. Every other permission is optional and explained in the [manual](docs/MANUAL.md#4-permissions-and-why-each-is-needed).

| Detail | Value |
| --- | --- |
| Package | `ai.victorious.filemanager` (debug builds: `ai.victorious.filemanager.debug`) |
| Version | `0.1.1`, from `versionName` in `app/build.gradle.kts` |
| SDK | `minSdk` 26 · `targetSdk` 35 · `compileSdk` 37 |

## Build from source

You need **JDK 17** and the **Android SDK with platform 35**.

```bash
./gradlew :core:test :app:testDebugUnitTest   # unit tests, no device needed
./gradlew :app:lintDebug                      # Android lint
./gradlew :app:assembleDebug                  # debug APK
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. For the UI smoke tests, start an emulator or connect a device and run `./gradlew :app:connectedDebugAndroidTest`. Debug signing is described in [Signing](docs/SIGNING.md).

## Architecture

| Module | Role |
| --- | --- |
| `:core` | Pure JVM logic: paths, `FileIo`, the operation queue and undo, trash, bookmarks, search, archives, networking and the fleet JSON envelope. Unit-tested without an emulator. |
| `:app` | The Android app: Jetpack Compose and Material 3 UI, services, and the optional Messenger bridge. |
| `:ffmpeg-decoder` | The Media3 FFmpeg decoder library. Its native part is built only when the FFmpeg libraries are present. See [FFmpeg media](docs/FFMPEG_MEDIA.md). |

Built with Kotlin 2.4, Jetpack Compose (Material 3), AndroidX Media3, and Gradle with a version catalog (`gradle/libs.versions.toml`).

## Testing and CI

Every pull request runs three required checks, and releases are published by hand:

| Job | What it does |
| --- | --- |
| **Unit tests + debug APK** | `:core:test`, `:app:testDebugUnitTest`, a debug build, and a signing fingerprint check |
| **Android lint** | `:app:lintDebug`, which fails on errors |
| **Emulator smoke tests (API 34)** | Compose UI tests on an emulator, plus a random-input monkey run and a logcat scan |
| *Publish pre-release* | Manual only, from *Run workflow* with a `release_tag` |

Details: [Testing](docs/TESTING.md).

## Documentation

Start with the **[User Manual](docs/MANUAL.md)**, which describes only features that exist. It includes a [tool reference](docs/MANUAL.md#8-tool-reference) for every entry in the Tools tab and a [glossary](docs/MANUAL.md#9-glossary). The same text is built into the app (*Settings → Help & manual*).

| Topic | Docs |
| --- | --- |
| Using the app | [Manual](docs/MANUAL.md) · [Browsing](docs/BROWSING.md) · [Batch rename](docs/BATCH_RENAME.md) · [Archives](docs/ARCHIVES.md) · [Storage and duplicates](docs/STORAGE_DUPES.md) |
| APK and code | [APK tools](docs/APK_TOOLS.md) · [Java view](docs/JAVA_VIEW.md) · [Deep edit](docs/APK_DEEP_EDIT.md) · [DEX and ARSC](docs/MT_NP_FINISH.md) · [Patch presets](docs/PATCH_PRESETS.md) · [App Manager](docs/APP_MANAGER.md) |
| Media and notes | [Media](docs/MEDIA.md) · [Media Pro](docs/MEDIA_PRO.md) · [FFmpeg media](docs/FFMPEG_MEDIA.md) · [Photo tools](docs/PHOTO_TOOLS.md) · [Notes](docs/NOTES.md) · [Notes and profiles](docs/POLISH_NOTES_PROFILES.md) |
| Network | [Network](docs/NETWORK.md) · [My PC](docs/MYPC.md) · [Cloud](docs/CLOUD.md) · [Server mode](docs/SERVER_MODE.md) · [Folder sync](docs/FOLDER_SYNC.md) |
| Power and security | [Power tools](docs/POWER_TOOLS.md) · [Plugins](docs/PLUGINS.md) · [Secure folder](docs/SECURE_FOLDER.md) |
| Fleet | [Fleet bridge](docs/FLEET_BRIDGE.md) · [VictorSuite panel](docs/VICTORSUITE_PANEL.md) |
| Project | [Testing](docs/TESTING.md) · [Signing](docs/SIGNING.md) · [Releasing](docs/RELEASING.md) |
| Plans (not in the app yet) | [VictorLinux integration (design only)](docs/design/VICTORLINUX_INTEGRATION.md) · [Connect a VictorLinux PC (draft)](docs/VICTORLINUX.md) |

## Development plans

[Document intelligence roadmap](ROADMAP.md) covers scoped indexing, citations and revocation tests.

## Victorious fleet

VictorFiles is part of the Victorious app fleet, and it can optionally act as an **EXTERNAL_NODE** for DroidCommand AI over a local Messenger bridge. It is not a bound companion: there is no shared signing key, no special bind permission, and no dependency guard. **Allow external control** (*Settings → Fleet*) is off by default, and only DroidCommand AI's packages are accepted as callers. See [Fleet bridge](docs/FLEET_BRIDGE.md) and section 5 of the [manual](docs/MANUAL.md).

**Package id:** `ai.victorious.filemanager` (the app is named VictorFiles; the package id is unchanged). `app/build.gradle.kts` uses this id, which is what DroidCommand AI and VictorSuite look for.

Part of the [Victorious Framework](https://victorious-framework.pages.dev). **Every fleet app works standalone; integrations are optional.** Related: [droidcommand-AI](https://github.com/Victorious93/droidcommand-AI) (optional controller), [VictorSuite](https://github.com/Victorious93/VictorSuite) (terminal), the [victorious-fleet](https://github.com/Victorious93/victorious-fleet) roster and live [fleet-manifest](https://github.com/Victorious93/fleet-manifest) status.

<details>
<summary><b>Development phases</b></summary>

<br>

- **Phases 1–2:** dual panes with tabs, copy, move, delete, rename, operation queue with undo, search, bookmarks, trash; text and hex editors, archives, image and media viewers
- **Phases 3–4:** APK install, sign and rebuild; DEX and smali browsing; resources
- **Phases 5–6:** syntax highlighting, find/replace, diff, duplicates, storage analyzer, encrypted ZIP; smali assemble, ARSC strings, APKS/XAPK, signature v4 and verify, extract installed apps
- **Phase 7:** root (libsu), Shizuku, terminal, app manager backup and restore
- **Phase 8:** FTP, FTPS, SFTP, SMB and WebDAV connections; Wi-Fi transfer
- **Phase 9:** declarative plugins and a script runner; biometric-locked secure folder
- **Phase 10:** indexed search, trash on the same volume, themes, tablet and foldable layouts, compare two APKs, smali tools, RAR extraction ([details](docs/PHASE10.md))
- **Phase 11:** binary manifest editor, ARSC edits in a sealed APK, one-tap APK mod, PTY terminal
- **Phase 12:** media viewers, widgets, Quick Settings tiles, share target ([details](docs/PHASE12.md))
- **Phase 13:** readable Java view
- **Phase 14:** cloud and remote providers
- **Phase 15:** APK patch presets with an authorization gate

Since then: App Manager Pro, Media Pro, notes vault, photo tools, folder sync, server mode, DEX and ARSC tools, single-pane layout and colour themes.

The built-in AI assistant that shipped in Phase 9 has been removed. DroidCommand AI is the only AI that connects.

</details>

<details>
<summary><b>Third-party components</b></summary>

<br>

- Apache Commons Compress (Apache-2.0) and XZ for Java (public domain) for 7z, TAR and compressed files
- junrar for RAR extraction, under the UnRAR licence. See [Archives](docs/ARCHIVES.md) for the compliance notes.
- apksig (Apache-2.0) for APK signing
- Termux and jackpal terminal modules (Apache-2.0) for the PTY terminal
- Per-feature library and licence tables are in [Network](docs/NETWORK.md), [Server mode](docs/SERVER_MODE.md), [Media Pro](docs/MEDIA_PRO.md) and [DEX and ARSC](docs/MT_NP_FINISH.md).

</details>

## Contributing

Issues and pull requests are welcome. Keep changes focused, match the existing Kotlin/Compose style, never commit secrets or release keys, and keep any fleet integration optional so the app still works on its own. Open a PR against `main` and wait for CI to pass.

## License

This repository does not include a top-level LICENSE file yet, so no license is granted beyond what the author states elsewhere. Third-party components keep their own licences (see *Third-party components* above and the per-feature docs). Please open an issue before reusing the code.

## VictorExtensions preview

Open a local .vext, .vtheme or .vflow file to review it. Choose **Select dependency files** to supply all required packages together. The viewer reads only the selected files, with a limit of 128 files including the original, each up to 64 KiB. It displays validated manifests in dependency order. Compare the digest to an independent trusted source. Publisher verification is optional. No grants, installation or execution are performed.

External callers can use ACTION_VIEW with a read-granted content URI and one of the custom MIME types application/vnd.victorious.vext, application/vnd.victorious.vtheme or application/vnd.victorious.vflow. Generic JSON stays with existing handlers.

The Kotlin reader and test packages are pinned source copies from [VictorExtensions](https://github.com/Victorious93/victorious-fleet/tree/200929f1ce9b6a08691ab892005e4f73fe5b3115/victor-extensions). Update them together when the shared package contract changes.

## Optional publisher check

After reviewing a VictorExtensions batch, choose a P-256 DER public key for each package ID. Confirm the displayed SHA-256 fingerprint using a trusted independent source. Select every original file together with its detached signature, named by appending .sig to the entire filename. For example, select health.vext and health.vext.sig. Use distinct filenames.

Verification checks all dependencies and compares the signed bytes with the digests in the open preview. Revoke any key to invalidate the batch. Keys are retained only for this review. Leaving the screen, replacing the selection or recreating the activity discards trust. This does not execute packages, verify real-world identities or grant permissions. [Publisher tooling and signature format](https://github.com/Victorious93/victorious-fleet/blob/677f93ff6d8f3fd0f23cb4ba73614c43268ef954/victor-extensions/PUBLISHERS.md).

## Security checks

`.github/workflows/security-scan.yml` scans for committed secrets (gitleaks, full git history) and known-vulnerable dependencies (osv-scanner, plus direct Gradle dependencies) on every pull request, on pushes to `main` and weekly. It is report-only: findings show as warnings and in the run summary, with secret values redacted, and never block a merge.

The first scan flagged a high-severity BouncyCastle advisory (fixed in 1.85), so BouncyCastle (`bcprov-jdk18on`) was raised from 1.79 to 1.87.

### Fleet Guide — Share music with VictorLaunch

Select local songs in VictorFiles, tap **Share / export**, then choose **VictorLaunch Music** if installed.
Review the selection in the player before playing. Audio-only selections use Android’s audio share type and temporary read grants.
Mixed selections still use generic sharing. Media Pro remains available independently.
