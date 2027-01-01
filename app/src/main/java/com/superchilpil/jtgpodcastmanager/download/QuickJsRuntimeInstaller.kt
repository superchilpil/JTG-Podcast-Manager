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
        val expectedVersion = "QuickJS-ng version 0.19.0"

        val installedVersion = if (target.isFile) runCatching { readHelp(target) }.getOrDefault("") else ""
        if (!installedVersion.contains(expectedVersion)) {
            target.parentFile?.mkdirs()
            appContext.assets.open(asset).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
        if (!target.setExecutable(true, true)) {
            throw IOException("Could not mark the JavaScript runtime executable.")
        }

        val output = readHelp(target)
        if (!output.contains(expectedVersion)) {
            throw IOException("The bundled QuickJS runtime failed its self-check: $output")
        }
        target
    }

    private fun readHelp(binary: File): String {
        val process = ProcessBuilder(binary.absolutePath, "--help")
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        return output
    }
}
