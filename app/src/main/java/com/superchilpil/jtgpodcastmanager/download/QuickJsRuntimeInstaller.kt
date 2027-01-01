package com.superchilpil.jtgpodcastmanager.download

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Installs the ABI-matched QuickJS-ng executable used by yt-dlp-ejs. */
class QuickJsRuntimeInstaller(context: Context) {
    private val appContext = context.applicationContext

    suspend fun ensureInstalled(): File = withContext(Dispatchers.IO) {
        val abi = Build.SUPPORTED_ABIS.firstOrNull { it == "arm64-v8a" || it == "x86_64" }
            ?: throw IOException("This device ABI is not supported by the bundled JavaScript runtime.")
        val asset = "jsruntime/$abi/qjs"
        val target = File(appContext.filesDir, "runtime/$abi/qjs")
        if (!target.isFile || target.length() == 0L) {
            target.parentFile?.mkdirs()
            appContext.assets.open(asset).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
        if (!target.setExecutable(true, true)) {
            throw IOException("Could not mark the JavaScript runtime executable.")
        }

        val process = ProcessBuilder(target.absolutePath, "--help")
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        if (!output.contains("QuickJS-ng version")) {
            throw IOException("The bundled QuickJS runtime failed its self-check: $output")
        }
        target
    }
}
