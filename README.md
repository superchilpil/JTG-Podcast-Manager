# JTG Podcast Manager

JTG Podcast Manager is an Android app for managing public YouTube podcast playlists and keeping their audio organized on a Wear OS watch. It is the Android successor to the [Windows Pixel Watch Podcast Manager](https://github.com/superchilpil/Pixel-Watch-Podcast-Manager).

The phone handles playlist monitoring, audio downloads, library organization, and synchronization. The watch is connected directly from the phone using Android Wireless Debugging (Wireless ADB), so a Windows PC or a separate transfer utility is not required.

> **Copyright and responsible use**  
> JTG Podcast Manager is a media-management tool and does not condone, encourage, or authorize piracy, copyright infringement, or unauthorized downloading or distribution of copyrighted material. Users are responsible for ensuring they have the necessary rights or permission to download, convert, store, and transfer any content they use with this application. Please respect content creators, copyright law, and applicable platform terms.

## Features

### YouTube playlists
- Add and manage multiple public YouTube playlists.
- Discover episode titles, channel names, publication dates, and video IDs.
- Check playlists for new episodes and reconcile changes against the local library.
- Keep a single episode record when the same video appears in multiple tracked playlists.
- Check playlists in the background using Android WorkManager, with a configurable interval and a one-hour minimum.

**Only public YouTube videos in public playlists are supported.** Private and unlisted content is intentionally out of scope. The app does not request YouTube credentials, use browser cookies, or provide an authenticated fallback. If YouTube does not make a video available anonymously, the app treats it as unavailable.

### Audio downloads and library
- Download audio with yt-dlp and convert it to MP3 using FFmpeg.
- Select the MP3 bitrate (320 kbps by default).
- Organize downloaded episodes in folders named after their playlist.
- Keep episode IDs and playlist membership in a local Room database backed by SQLite.
- Track download state so queued, downloading, completed, and failed episodes can be shown in the app.
- Avoid automatically re-downloading episodes that were manually deleted.

### Wear OS synchronization
- Pair and connect to a Wear OS watch using Wireless ADB.
- Discover the watch's pairing and connection endpoints over the local network.
- Remember the paired ADB identity and reconnect to the previously used watch when it is reachable.
- Transfer MP3 files into playlist-named folders under the watch's podcast directory.
- Verify transferred files by comparing local and remote file sizes.
- Browse files on the connected watch and manage remote files.
- Keep pending watch deletions queued while the watch is disconnected.

### Automatic reconciliation
- Detect episodes that have disappeared from a successfully checked playlist.
- Keep an episode if it is still present in another tracked playlist.
- Remove the local episode and queue its watch copy for deletion once it is no longer in any tracked playlist.
- Queue watch-side deletion when an episode is manually deleted from the phone library.
- Apply pending deletions during a later watch sync and retain them until the remote removal is confirmed.

A failed or incomplete playlist fetch must not be treated as a playlist change and must never cause episode files to be removed.

## How it works

1. **Add a playlist.** Add the URL of a public YouTube playlist. The app stores its URL, title, and enabled state.
2. **Read the playlist.** The embedded yt-dlp downloader retrieves the playlist and its episode metadata. The app records stable YouTube video IDs and playlist membership in its local database. Playlist scans use flat extraction to avoid fully resolving every episode just to populate the list.
3. **Download audio.** New episodes are queued and downloaded by the background worker. yt-dlp retrieves the audio and FFmpeg converts it to the selected MP3 bitrate. Files are stored in a folder named after the playlist.
4. **Pair the watch once.** Enable Wireless debugging on the watch and approve the initial pairing request using the code displayed by Wear OS. Android requires this first-time approval; the app cannot silently authorize itself.
5. **Connect and sync.** The app connects to the watch using its saved ADB identity. It creates the playlist folders under the watch's podcast directory, transfers missing MP3s, and verifies the resulting file sizes.
6. **Keep both libraries aligned.** Later playlist checks detect additions and removals. Episodes still found in another tracked playlist are retained. When an episode is removed from every tracked playlist, its local copy is removed and the watch deletion is queued for the next successful sync.

The default watch destination is:

```text
/sdcard/Music/Podcasts/
```

The folder layout is organized by playlist:

```text
Music/Podcasts/
  Playlist Name/
    Episode Title [VIDEO_ID].mp3
  Another Playlist/
    Another Episode [VIDEO_ID].mp3
```

The app stores the playlist and episode records locally, so it can resume queued work after the app or phone restarts. Background checks and synchronization are subject to Android's background-work scheduling and network availability.

## First-time setup

### 1. Install the app

Install the Android APK from the project's [GitHub Releases](https://github.com/superchilpil/JTG-Podcast-Manager/releases) when a release is available. For development builds, download the debug APK artifact from the **Android Testing** GitHub Actions workflow.

### 2. Prepare the watch and network

**The phone and Wear OS watch must be connected to the same Wi-Fi network for Wireless ADB pairing, discovery, connection, and file transfer.** This is a current requirement of the app's network-based ADB transport. Having Wi-Fi enabled on both devices is not enough if they are connected to different networks or the router isolates devices from one another.

1. Connect the phone and watch to the same Wi-Fi network.
2. Enable **Developer options** on the watch.
3. Open **Developer options → Wireless debugging** and turn it on.
4. In JTG Podcast Manager, open the Watch screen and start pairing.
5. On the watch, select **Pair new device** and enter the six-digit pairing code shown by the watch into the app.
6. After pairing, connect using the watch's Wireless debugging connection endpoint.

Pairing and connecting use separate endpoints. Pairing is normally a one-time step; later connections use the saved ADB host identity. The watch must still have Wireless debugging enabled and be reachable on the same local network.

## How the Android implementation works

The app is built as a native Android application:

- **User interface:** Jetpack Compose screens for the dashboard, playlists, library, watch connection/sync, and settings.
- **Persistence:** Room over SQLite stores playlists, episodes, playlist memberships, and pending watch deletions.
- **Playlist and audio retrieval:** Embedded Python 3.13 runs yt-dlp and yt-dlp-ejs through Chaquopy. A bundled QuickJS-ng runtime supports YouTube's JavaScript challenge requirements.
- **MP3 conversion:** FFmpegKit performs audio conversion and encoding.
- **Wireless ADB:** [Kadb](https://github.com/flyfishxu/Kadb) handles TLS pairing, shell commands, and file transfers. Android Network Service Discovery (NSD) discovers the watch's `_adb-tls-pairing._tcp` and `_adb-tls-connect._tcp` services over the local Wi-Fi network.
- **Background tasks:** WorkManager runs playlist checks, downloads, and watch synchronization with persistent work state and notifications.

No Termux installation or separately installed ADB executable is required on the phone.

## Reliability and deletion behavior

Playlist reconciliation is deliberately conservative:

- A playlist is reconciled only after a complete successful fetch.
- Failed or partial fetches do not remove playlist memberships or files.
- An episode is retained while it belongs to at least one tracked playlist.
- Manual deletion is remembered so the next scan does not automatically download that episode again.
- Watch deletions remain pending while the watch is disconnected.
- A pending deletion is only acknowledged after the remote file is confirmed absent.
- A transfer is not marked complete until remote file-size verification succeeds.

## Build from source

### Requirements

- JDK 17
- Android SDK Platform 36
- Android Build Tools 36.0.0
- Android NDK 27.2.12479018
- CMake 3.22.1 or newer
- Gradle 8.13
- Python 3.13 for the QuickJS build script

### Build

From the repository root:

```bash
bash scripts/build-quickjs-android.sh
gradle testDebugUnitTest assembleDebug
```

The QuickJS native runtime is built for the supported Android ABIs and placed in `app/src/main/jniLibs/`. These generated native binaries are intentionally excluded from Git; CI builds them from the pinned upstream source before compiling the app.

The debug APK is generated under:

```text
app/build/outputs/apk/debug/
```

## GitHub Actions

- **Android Testing** runs on pushes to `main`, pull requests, and manual dispatch. It builds QuickJS, runs unit tests, assembles a debug APK, and uploads test reports and the APK as workflow artifacts.
- **Android Release** runs for version tags (`v*`) or manual dispatch. On a manual run, leave the version input blank to automatically choose the next patch version, or enter a version explicitly. The workflow builds and signs the release APK and publishes a GitHub Release.

Release signing requires the repository Actions secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`. The same signing keystore must be retained for future releases so updates can install over earlier versions. Never commit the keystore or publish its passwords.

## Current limitations

- Only public YouTube playlists and public videos are supported. Private and unlisted content is not supported.
- YouTube availability, rate limits, and platform changes may prevent individual videos from being listed or downloaded.
- Initial watch pairing requires a user-approved Wireless debugging pairing code on the watch.
- The phone and watch must be on the same Wi-Fi network for the current Wireless ADB implementation; network isolation can prevent discovery or connection.
- Android may defer background work based on battery, network, and system scheduling conditions.
- Watch synchronization and deletion behavior should be validated against the specific Wear OS device and firmware; the Pixel Watch 5 is the primary test device.

## Reference project

The Windows application whose behavior this Android project is porting is [Pixel Watch Podcast Manager](https://github.com/superchilpil/Pixel-Watch-Podcast-Manager). The Android app is intended to preserve its playlist mirroring, local library, watch folder organization, and deferred deletion behavior while replacing Windows-specific UI and tooling with native Android components.
