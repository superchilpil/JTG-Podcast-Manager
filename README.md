# JTG Podcast Manager

Android replacement for the Windows Pixel Watch Podcast Manager. The Android phone is the primary manager; Wear OS watches are synchronized over Wireless ADB.

## Project goals

Recreate the Windows application's established behavior on Android:

- Manage multiple public YouTube playlists.
- Discover public videos without YouTube sign-in, browser cookies, or authentication.
- Download audio with yt-dlp and convert it to MP3 using FFmpeg (320 kbps by default).
- Maintain a local SQLite library with stable YouTube video IDs and playlist membership.
- Mirror tracked playlist membership, preserving episodes still present in another tracked playlist.
- Queue watch-side deletions when episodes are removed from every tracked playlist or manually deleted.
- Synchronize additions, metadata, artwork, and deletions to Wear OS over Wireless ADB.
- Automatically reconnect and reconcile the watch when it becomes reachable.
- Offer opt-in background playlist checks and automatic watch updates (one-hour minimum interval).
- Support the Pixel Watch 5 while keeping the ADB layer device-agnostic.

## Content and authentication policy

Only **public YouTube videos in public YouTube playlists** are supported. Private and unlisted content is out of scope. The application must not request YouTube credentials, use browser cookies, or prompt for authentication. If content cannot be accessed anonymously, report it as unavailable and do not attempt an authenticated fallback.

A successful playlist fetch is required before reconciling removals. A failed or partial fetch must never cause local episodes or watch files to be deleted.

## Architecture

The Android implementation is being built as separate layers:

- **UI:** Native Android UI for dashboard, playlists, library, watch sync, and settings.
- **Domain:** Playlist reconciliation, episode state, and deletion rules ported from the Windows core.
- **Persistence:** Room/SQLite-backed playlist, episode, membership, and pending-deletion state.
- **Downloader:** Embedded Python 3.13 through Chaquopy, pinned yt-dlp/yt-dlp-ejs, a bundled QuickJS-ng runtime for YouTube challenge solving, and FFmpegKit for MP3 conversion. No Termux dependency.
- **Watch transport:** [Kadb](https://github.com/flyfishxu/Kadb) provides Wireless ADB TLS pairing, shell operations, and file transfer without bundling the ADB executable.
- **Sync engine:** Idempotent reconciliation, retryable transfers, and acknowledged deletion processing.
- **Background work:** Android background scheduling and retryable download/synchronization workers.

Kadb is an Apache-2.0 Kotlin library which is already used by WearOS Toolbox. Android Network Service Discovery (NSD) is used directly for `_adb-tls-connect._tcp` and `_adb-tls-pairing._tcp` discovery. GeminiMan remains a workflow reference only; its ADB implementation is not being copied.

## Reference implementation

The existing Windows application is the behavioral reference:
https://github.com/superchilpil/Pixel-Watch-Podcast-Manager

Its portable business rules and data model should be ported where practical. Windows-specific WPF UI, process paths, tool bootstrapping, and filesystem APIs must be replaced with Android implementations.

GeminiMan WearOS Manager is a behavioral reference for Wireless ADB workflows. Its public repository is documentation-only; do not assume its application source or ADB implementation is reusable:
https://github.com/ITDev93/Geminiman-WearOS-Manager

## Development status

The repository now contains a native Android dashboard, playlist and library screens, Room persistence, transactional playlist reconciliation and deletion tracking, a Kadb-backed TLS Wireless ADB manager with Android NSD discovery and saved-device reconnection, an embedded yt-dlp/QuickJS/FFmpeg pipeline, and opt-in WorkManager jobs with a configurable one-to-168-hour playlist interval, foreground progress/completion notifications, selectable MP3 bitrates, and watch model/storage reporting. This is still an early port: physical Pixel Watch validation, integration testing with the Wear OS media player, remaining Windows feature parity, Android release packaging, and update delivery remain outstanding.

## Safety and reliability requirements

- Never infer playlist removal from a failed, blocked, empty-error, or incomplete fetch.
- Never clear a pending watch deletion until the remote deletion is verified or the remote file is confirmed absent.
- Never mark a transfer complete until remote size verification succeeds.
- Use argument-safe process execution and correctly quote remote paths containing spaces, Unicode, or shell metacharacters.
- Persist transfer and deletion state so process death or device disconnection does not lose work.
- Do not silently re-download manually deleted episodes during startup or reconnection.
- Keep tool versions pinned and updateable independently from the application.



## First-time watch pairing

Wireless ADB requires one initial approval on the watch; Android does not allow an app to silently authorize its own ADB host.

1. Connect the phone and watch to the same Wi-Fi network.
2. On the watch, open **Developer options → Wireless debugging → Pair new device**.
3. In the app's **Watch** tab, discover the pairing endpoint and enter the six-digit code shown by the watch.
4. Connect to the discovered TLS endpoint.

The app stores its ADB host identity and the watch's discovered service name. Later connections can be re-established automatically without entering an IP address, port, or pairing code again.

## Building locally

Requirements:

- JDK 17
- Android SDK Platform 36 and Build Tools 36.0.0
- Android NDK 27.2.12479018
- CMake 3.22.1 or newer
- Gradle 8.13

Build the ABI-specific QuickJS-ng runtime before invoking Gradle:

```bash
bash scripts/build-quickjs-android.sh
gradle testDebugUnitTest assembleDebug
```

The QuickJS executables are generated into `app/src/main/jniLibs/` and are intentionally excluded from Git. Android extracts them into the app native-library directory so they can execute on devices. CI builds them from the pinned upstream tag before compiling the APK.

## GitHub Actions

- **Android Testing** (`.github/workflows/android-test.yml`) runs on pushes to `main`, pull requests, and manual dispatch. It builds QuickJS, runs unit tests, assembles a debug APK, and uploads test reports plus an APK artifact named `jtg-podcast-manager-debug-<run number>`.
- **Android Release** (`.github/workflows/android-release.yml`) runs for `v*` tags or manual dispatch. On manual dispatch, leave the version input blank to create `v1.0.0` for the first release and increment the patch number for later releases, or enter a version such as `1.2.0` to choose it manually. It runs tests, builds a signed release APK with matching Android versionName/versionCode, creates and pushes the tag, and publishes a GitHub Release with generated notes.

Before the first release, configure these repository Actions secrets with a persistent Android upload/release keystore: `ANDROID_KEYSTORE_BASE64` (base64-encoded JKS/PKCS12 file), `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`. Keep the same keystore for future releases so updates can install over previous versions. The release workflow intentionally fails if signing secrets are missing.

## License

The Windows reference project is GPL-3.0. Review source and dependency licenses before copying or adapting code. Preserve applicable notices and license obligations.
