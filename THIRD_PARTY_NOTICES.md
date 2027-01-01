# Third-party notices

This application incorporates or depends on the following third-party projects. Their licenses remain applicable to the corresponding components.

## Kadb
- Project: https://github.com/flyfishxu/Kadb
- License: Apache License 2.0
- Used for: Wireless ADB pairing, shell access, and file transfer.

## SPAKE2-Java
- Project: https://github.com/Flyfish233/spake2-java
- License: GNU General Public License v3.0
- Used transitively by Kadb for Wireless ADB pairing authentication.

## Coil
- Project: https://github.com/coil-kt/coil
- License: Apache License 2.0
- Used for: Rendering locally downloaded episode artwork.

## Chaquopy
- Project: https://github.com/chaquo/chaquopy
- License: MIT
- Used for: Embedded CPython runtime and Python/Kotlin bridge.

## CPython
- Project: https://www.python.org/
- License: Python Software Foundation License
- Used for: Embedded Python 3.13 runtime supplied through Chaquopy.

## yt-dlp
- Project: https://github.com/yt-dlp/yt-dlp
- License: The Unlicense
- Used for: Public YouTube playlist metadata and media downloads.

## yt-dlp-ejs
- Project: https://github.com/yt-dlp/ejs
- License: The Unlicense; bundled components retain their own MIT/ISC notices.
- Used for: YouTube JavaScript challenge solver scripts. QuickJS-ng is bundled as the supported JavaScript runtime.

## QuickJS-ng
- Project: https://github.com/quickjs-ng/quickjs
- Version: v0.19.0
- License: MIT
- Used for: The JavaScript runtime required by yt-dlp-ejs for YouTube challenge solving.

## FFmpegKit maintained fork
- Project: https://github.com/ffmpegkit-maintained/ffmpeg
- Artifact: `dev.ffmpegkit-maintained:ffmpeg-kit-full`
- License: GNU Lesser General Public License v3.0
- Used for: Audio transcoding and thumbnail conversion.
- The non-GPL `full` artifact is used; do not replace it with a `-gpl` artifact without reviewing the resulting licensing obligations.

## AndroidX, Kotlin, Room, WorkManager, and Jetpack Compose
- Projects: https://developer.android.com/jetpack
- License: Apache License 2.0
- Used for: Android UI, lifecycle, persistence, and background scheduling.

The application is distributed under GPL-3.0. See `LICENSE`. Include all required upstream license texts and notices in release packages.
