"""Anonymous, public-content-only yt-dlp bridge for the Android app.

No cookies, browser profiles, credentials, or authenticated fallback are used.
"""
import datetime
import glob
import json
import os

from yt_dlp import YoutubeDL


class PublicContentError(ValueError):
    pass


def _base_options(js_runtime_path):
    options = {
        "quiet": True,
        "no_warnings": True,
        "ignoreerrors": False,
        "noplaylist": False,
        "cachedir": False,
        "overwrites": False,
        "continuedl": True,
        # Deliberately do not set cookiefile, cookiesfrombrowser, username,
        # password, netrc, or any authentication-related options.
    }
    if not js_runtime_path:
        raise RuntimeError("The bundled JavaScript runtime is unavailable; refusing to run yt-dlp without YouTube EJS support.")
    options["js_runtimes"] = {"quickjs": {"path": js_runtime_path}}
    return options


def _require_public(info, label):
    availability = (info or {}).get("availability")
    if availability != "public":
        raise PublicContentError(
            "{} is not confirmed public (availability={!r}). "
            "Only public YouTube content is supported.".format(label, availability)
        )


def _playlist_id_from_url(url):
    from urllib.parse import parse_qs, urlparse
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname not in ("youtube.com", "www.youtube.com", "m.youtube.com"):
        raise ValueError("Only https://www.youtube.com playlist URLs are supported.")
    playlist_id = parse_qs(parsed.query).get("list", [None])[0]
    if not playlist_id:
        raise ValueError("The URL does not contain a YouTube playlist ID.")
    return playlist_id


def get_playlist_snapshot(url, js_runtime_path):
    _playlist_id_from_url(url)
    options = _base_options(js_runtime_path)
    options.update({
        # Playlist scans only need stable IDs and display metadata. Full video
        # extraction here causes yt-dlp to resolve every episode individually.
        # "in_playlist" keeps playlist entries flat while still extracting the
        # playlist itself, dramatically reducing requests for large playlists.
        "extract_flat": "in_playlist",
        "skip_download": True,
        "lazy_playlist": False,
    })
    with YoutubeDL(options) as ydl:
        info = ydl.extract_info(url, download=False)
        _require_public(info, "Playlist")
        entries = info.get("entries")
        if entries is None:
            raise ValueError("yt-dlp did not return playlist entries.")

        videos = []
        for entry in entries:
            if entry is None:
                # A partial snapshot must never be treated as an empty/removal snapshot.
                raise RuntimeError("yt-dlp returned an incomplete playlist entry; refusing reconciliation.")
            # Flat playlist entries intentionally omit per-video availability.
            # Keep their stable IDs and metadata so scans remain fast. Explicit
            # private/deleted placeholders are excluded; every candidate is
            # independently checked as public before audio or artwork download.
            video_id = entry.get("id")
            if not video_id:
                raise RuntimeError("A playlist entry did not include a video ID.")
            title = (entry.get("title") or "").strip()
            if title.lower() in ("private video", "deleted video", "[private video]", "[deleted video]"):
                continue
            published = entry.get("release_timestamp") or entry.get("timestamp")
            if published is None and entry.get("upload_date"):
                try:
                    published = int(datetime.datetime.strptime(
                        entry["upload_date"], "%Y%m%d"
                    ).replace(tzinfo=datetime.timezone.utc).timestamp())
                except (TypeError, ValueError):
                    published = None

            videos.append({
                "videoId": video_id,
                "title": title or video_id,
                "channelName": entry.get("channel") or entry.get("uploader"),
                "webpageUrl": entry.get("webpage_url") or "https://www.youtube.com/watch?v=" + video_id,
                "publishedAt": published,
            })

        return json.dumps({
            "playlistId": info.get("id") or _playlist_id_from_url(url),
            "title": info.get("title") or "YouTube Playlist",
            "videos": videos,
        }, ensure_ascii=False)


def download_audio_source(video_url, output_directory, js_runtime_path):
    os.makedirs(output_directory, exist_ok=True)
    options = _base_options(js_runtime_path)
    options.update({
        "noplaylist": True,
        "format": "bestaudio/best",
        "outtmpl": os.path.join(output_directory, "%(title).180B [%(id)s].%(ext)s"),
        "skip_download": False,
    })
    with YoutubeDL(options) as ydl:
        info = ydl.extract_info(video_url, download=False)
        _require_public(info, "Video")
        ydl.download([video_url])
        prepared = ydl.prepare_filename(info)
        if os.path.isfile(prepared):
            return prepared

        # Some extractors revise the extension after format selection.
        video_id = info.get("id")
        matches = glob.glob(os.path.join(output_directory, "*" + glob.escape(" [" + video_id + "]") + ".*"))
        matches = [path for path in matches if not path.lower().endswith((".part", ".ytdl"))]
        if len(matches) != 1:
            raise RuntimeError("yt-dlp finished without producing one unambiguous audio source file.")
        return matches[0]


def download_thumbnail_source(video_url, output_directory, js_runtime_path):
    os.makedirs(output_directory, exist_ok=True)
    options = _base_options(js_runtime_path)
    options.update({
        "noplaylist": True,
        "skip_download": True,
        "writethumbnail": True,
        "outtmpl": os.path.join(output_directory, "%(id)s.%(ext)s"),
    })
    with YoutubeDL(options) as ydl:
        info = ydl.extract_info(video_url, download=False)
        _require_public(info, "Video")
        ydl.download([video_url])
        video_id = info.get("id")
        matches = glob.glob(os.path.join(output_directory, video_id + ".*"))
        matches = [path for path in matches if not path.lower().endswith((".part", ".ytdl"))]
        if not matches:
            raise RuntimeError("yt-dlp did not produce a thumbnail.")
        return matches[0]
