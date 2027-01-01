package com.superchilpil.jtgpodcastmanager.download

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Locates the ABI-matched QuickJS-ng executable packaged as an Android native
 * library. Android extracts native libraries into its executable library
 * directory; app files/cache directories may be mounted noexec.
 */
class QuickJsRuntimeInstaller(context: Context) {
    private val appContext = context.applicationContext

    suspend fun ensureInstalled(): File = withContext(Dispatchers.IO) {
        val abi = Build.SUPPORTED_ABIS.firstOrNull { it == "arm64-v8a" || it == "x86_64" }
            ?: throw IOException("This device ABI is not supported by the bundled JavaScript runtime.")

        val nativeLibraryDir = File(appContext.applicationInfo.nativeLibraryDir)
        val candidates = listOf(
            File(nativeLibraryDir, "libqjs.so"),
            File(nativeLibraryDir, "libqjs-$abi.so")
        )
        val runtime = candidates.firstOrNull { it.isFile }
            ?: throw IOException("The bundled QuickJS runtime is missing for $abi. Reinstall the app.")

        if (!runtime.canExecute() && !runtime.setExecutable(true, true)) {
            throw IOException("Android did not grant execute permission to the bundled QuickJS runtime.")
        }

        val output = readHelp(runtime)
        if (!output.contains("QuickJS-ng version 0.19.0")) {
            throw IOException("The bundled QuickJS runtime failed its self-check: $output")
        }
        runtime
    }

    private fun readHelp(binary: File): String {
        val process = ProcessBuilder(binary.absolutePath, "--help")
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            throw IOException("QuickJS self-check exited with code $exitCode: $output")
        }
        return output
    }
}
