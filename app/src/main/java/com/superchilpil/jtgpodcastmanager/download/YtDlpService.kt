package com.superchilpil.jtgpodcastmanager.download

import android.content.Context
import com.chaquo.python.Python
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException

data class PlaylistSnapshot(
    val playlistId: String,
    val title: String,
    val videos: List<DiscoveredVideo>
)

data class DiscoveredVideo(
    val videoId: String,
    val title: String,
    val channelName: String?,
    val webpageUrl: String,
    val publishedAt: Long?
)

/**
 * Runs yt-dlp inside the app's embedded Python runtime.
 * FFmpegKit converts the downloaded audio source to the final MP3.
 */
class YtDlpService(context: Context) {
    private val quickJs = QuickJsRuntimeInstaller(context)
    private val module
        get() = Python.getInstance().getModule("downloader")

    suspend fun getPlaylistSnapshot(url: String): PlaylistSnapshot = withContext(Dispatchers.IO) {
        require(url.startsWith("https://")) { "Playlist URLs must use HTTPS." }
        val runtime = quickJs.ensureInstalled()
        val json = module.callAttr("get_playlist_snapshot", url, runtime.absolutePath).toString()
        val root = JSONObject(json)
        val videosJson = root.getJSONArray("videos")
        val videos = buildList {
            for (index in 0 until videosJson.length()) {
                val item = videosJson.getJSONObject(index)
                add(
                    DiscoveredVideo(
                        videoId = item.getString("videoId"),
                        title = item.optString("title", item.getString("videoId")),
                        channelName = item.optString("channelName").takeIf(String::isNotBlank),
                        webpageUrl = item.getString("webpageUrl"),
                        publishedAt = if (item.isNull("publishedAt")) null else item.optLong("publishedAt")
                    )
                )
            }
        }
        PlaylistSnapshot(root.getString("playlistId"), root.getString("title"), videos)
    }

    suspend fun downloadMp3(
        videoUrl: String,
        videoId: String,
        outputDirectory: File,
        bitrateKbps: Int = 320,
        artwork: File? = null,
        title: String? = null,
        channel: String? = null
    ): File = withContext(Dispatchers.IO) {
        require(bitrateKbps in setOf(128, 192, 256, 320)) { "Unsupported MP3 bitrate." }
        require(videoId.matches(Regex("[A-Za-z0-9_-]{6,20}"))) { "Invalid YouTube video ID." }
        outputDirectory.mkdirs()

        val runtime = quickJs.ensureInstalled()
        val sourcePath = module.callAttr(
            "download_audio_source",
            videoUrl,
            outputDirectory.absolutePath,
            runtime.absolutePath
        ).toString()
        val source = File(sourcePath)
        if (!source.isFile || source.length() == 0L) {
            throw IOException("yt-dlp did not produce an audio source for $videoId.")
        }

        val baseName = source.name.substringBeforeLast('.')
        val temporaryOutput = File(outputDirectory, "$baseName.converted.mp3")
        val output = File(outputDirectory, "$baseName.mp3")
        val arguments = mutableListOf("-y", "-i", source.absolutePath)
        if (artwork?.isFile == true) {
            arguments += listOf(
                "-i", artwork.absolutePath,
                "-map", "0:a:0",
                "-map", "1:v:0",
                "-c:v", "mjpeg",
                "-disposition:v:0", "attached_pic"
            )
        } else {
            arguments += "-vn"
        }
        arguments += listOf(
            "-codec:a", "libmp3lame",
            "-b:a", "${bitrateKbps}k",
            "-id3v2_version", "3",
            "-map_metadata", "0"
        )
        title?.let { arguments += listOf("-metadata", "title=$it") }
        channel?.let { arguments += listOf("-metadata", "artist=$it") }
        arguments += temporaryOutput.absolutePath

        val session = FFmpegKit.executeWithArguments(arguments.toTypedArray())
        if (!ReturnCode.isSuccess(session.returnCode) || !temporaryOutput.isFile || temporaryOutput.length() == 0L) {
            temporaryOutput.delete()
            throw IOException("FFmpeg failed to convert $videoId to MP3 (return code ${session.returnCode}).")
        }
        source.delete()
        output.delete()
        if (!temporaryOutput.renameTo(output)) {
            temporaryOutput.copyTo(output, overwrite = true)
            temporaryOutput.delete()
        }
        output
    }

    suspend fun downloadThumbnail(
        videoUrl: String,
        videoId: String,
        outputDirectory: File
    ): File = withContext(Dispatchers.IO) {
        outputDirectory.mkdirs()
        val runtime = quickJs.ensureInstalled()
        val sourcePath = module.callAttr(
            "download_thumbnail_source",
            videoUrl,
            outputDirectory.absolutePath,
            runtime.absolutePath
        ).toString()
        val source = File(sourcePath)
        if (!source.isFile || source.length() == 0L) {
            throw IOException("yt-dlp did not produce a thumbnail for $videoId.")
        }
        val output = File(outputDirectory, "$videoId.jpg")
        val session = FFmpegKit.executeWithArguments(
            arrayOf("-y", "-i", source.absolutePath, "-frames:v", "1", output.absolutePath)
        )
        if (!ReturnCode.isSuccess(session.returnCode) || !output.isFile || output.length() == 0L) {
            output.delete()
            throw IOException("FFmpeg failed to convert the thumbnail for $videoId.")
        }
        if (source.absolutePath != output.absolutePath) source.delete()
        output
    }
}
