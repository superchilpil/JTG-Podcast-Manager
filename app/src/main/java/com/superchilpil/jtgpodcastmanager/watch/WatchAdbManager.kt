package com.superchilpil.jtgpodcastmanager.watch

import android.content.Context
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.cert.KadbCert
import com.flyfishxu.kadb.cert.OkioFilePrivateKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.Path.Companion.toPath
import java.io.File
import java.io.IOException

/**
 * Owns the phone-to-watch Wireless ADB session.
 *
 * Pairing credentials are stored in app-private storage. The user must still
 * enable Wireless debugging and approve the initial pairing code on the watch.
 */
class WatchAdbManager(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val operationMutex = Mutex()
    private val preferences = appContext.getSharedPreferences("watch_adb", Context.MODE_PRIVATE)
    private val mdns = WatchMdnsDiscovery(appContext)
    private var client: Kadb? = null
    private var connectedEndpoint: WatchAdbEndpoint? = null

    val discoveryState = mdns.state

    init {
        val keyFile = File(appContext.filesDir, "adb/hostkey.pem")
        KadbCert.configure(
            store = OkioFilePrivateKeyStore(keyFile.absolutePath.toPath())
        )
        // Kadb loads or creates this persistent identity lazily during pairing
        // or connection, on the IO dispatcher.
    }

    fun startDiscovery() = mdns.start()

    fun stopDiscovery() = mdns.stop()

    suspend fun pair(endpoint: WatchAdbEndpoint, pairingCode: String) {
        require(endpoint.serviceType == WatchAdbServiceType.TLS_PAIRING) {
            "Select the pairing endpoint shown by the watch's Pair new device screen."
        }
        require(pairingCode.matches(Regex("\\d{6}"))) {
            "The Wireless debugging pairing code must contain six digits."
        }
        withContext(Dispatchers.IO) {
            Kadb.pair(endpoint.host, endpoint.port, pairingCode)
        }
    }

    suspend fun connect(endpoint: WatchAdbEndpoint) = operationMutex.withLock {
        require(endpoint.serviceType == WatchAdbServiceType.TLS_CONNECT) {
            "Select the watch's Wireless debugging connection endpoint."
        }
        withContext(Dispatchers.IO) {
            val candidate = Kadb.create(endpoint.host, endpoint.port)
            try {
                val response = candidate.shell("echo JTG_PODCAST_MANAGER_READY")
                check(response.exitCode == 0 && response.allOutput.contains("JTG_PODCAST_MANAGER_READY")) {
                    "The watch did not complete its ADB connection: ${response.allOutput}"
                }
                client?.close()
                client = candidate
                connectedEndpoint = endpoint
                preferences.edit().putString("service_name", endpoint.name).apply()
            } catch (error: Throwable) {
                candidate.close()
                throw error
            }
        }
    }

    suspend fun disconnect(forgetDevice: Boolean = false) = operationMutex.withLock {
        withContext(Dispatchers.IO) {
            client?.close()
            client = null
            connectedEndpoint = null
            if (forgetDevice) preferences.edit().remove("service_name").apply()
        }
    }

    fun lastKnownWatchName(): String? = preferences.getString("watch_model", null)

    suspend fun reconnectLastKnown(timeoutMs: Long = 12_000): Boolean {
        if (isConnected()) return true
        val savedName = preferences.getString("service_name", null) ?: return false
        mdns.start()
        return try {
            val endpoint = withTimeoutOrNull(timeoutMs) {
                mdns.state.map { state -> state.connectDevices.firstOrNull { it.name == savedName } }
                    .first { it != null }
            } ?: return false
            connect(endpoint)
            true
        } finally {
            mdns.stop()
        }
    }

    suspend fun remoteFileSize(remotePath: String): Long? {
        requireAbsoluteRemotePath(remotePath)
        return operationMutex.withLock {
            withContext(Dispatchers.IO) {
                val active = client ?: throw IOException("No watch is connected.")
                val response = active.shell("stat -c %s -- ${quote(remotePath)}")
                if (response.exitCode != 0) null else response.allOutput.trim().toLongOrNull()
            }
        }
    }

    suspend fun runShell(command: String): String = operationMutex.withLock {
        withContext(Dispatchers.IO) {
            val active = client ?: throw IOException("No watch is connected.")
            val response = active.shell(command)
            if (response.exitCode != 0) {
                throw IOException(response.errorOutput.ifBlank { response.allOutput })
            }
            response.allOutput
        }
    }

    suspend fun getDeviceInfo(): WatchDeviceInfo {
        val model = runShell("getprop ro.product.model").trim().ifBlank { "Wear OS watch" }
        // Persist the identity as soon as the connection is proven. Optional
        // storage queries must not make a paired watch appear unpaired.
        preferences.edit().putString("watch_model", model).apply()
        val androidVersion = runShell("getprop ro.build.version.release").trim()
        val dfOutput = runCatching { runShell("df -k /sdcard") }.getOrDefault("")
        val columns = dfOutput.lineSequence()
            .map { it.trim().split(Regex("\\s+")) }
            .lastOrNull { it.size >= 4 && it[1].toLongOrNull() != null }
        val total = columns?.getOrNull(1)?.toLongOrNull()?.times(1024)
        val used = columns?.getOrNull(2)?.toLongOrNull()?.times(1024)
        val available = columns?.getOrNull(3)?.toLongOrNull()?.times(1024)
        return WatchDeviceInfo(model, androidVersion, total, used, available)
    }

    suspend fun remoteSha256(remotePath: String): String? {
        requireAbsoluteRemotePath(remotePath)
        return operationMutex.withLock {
            withContext(Dispatchers.IO) {
                val active = client ?: throw IOException("No watch is connected.")
                val response = active.shell("sha256sum -- ${quote(remotePath)}")
                if (response.exitCode != 0) return@withContext null
                response.allOutput.trim().split(Regex("\\s+")).firstOrNull()
                    ?.takeIf { it.matches(Regex("[0-9a-fA-F]{64}")) }
                    ?.lowercase()
            }
        }
    }

    suspend fun listFiles(remoteDirectory: String): List<String> {
        requireAbsoluteRemotePath(remoteDirectory)
        val output = runShell("mkdir -p -- ${quote(remoteDirectory)} && find ${quote(remoteDirectory)} -type f -print")
        return output.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
    }

    suspend fun pushFile(localFile: File, remotePath: String) = operationMutex.withLock {
        requireAbsoluteRemotePath(remotePath)
        require(localFile.isFile) { "Local podcast file does not exist: ${localFile.name}" }
        withContext(Dispatchers.IO) {
            val active = client ?: throw IOException("No watch is connected.")
            val remoteDirectory = remotePath.substringBeforeLast('/', "")
            check(remoteDirectory.isNotEmpty()) { "Remote destination must include a directory." }
            val mkdir = active.shell("mkdir -p -- ${quote(remoteDirectory)}")
            check(mkdir.exitCode == 0) { "Could not create the watch destination: ${mkdir.allOutput}" }

            active.push(localFile.absolutePath.toPath(), remotePath)

            val size = active.shell("stat -c %s -- ${quote(remotePath)}")
            check(size.exitCode == 0) { "Could not verify the transferred watch file: ${size.allOutput}" }
            val remoteSize = size.allOutput.trim().toLongOrNull()
                ?: throw IOException("The watch returned an invalid file size for $remotePath.")
            check(remoteSize == localFile.length()) {
                "Transfer verification failed for ${localFile.name}: phone=${localFile.length()} bytes, watch=$remoteSize bytes."
            }
        }
    }

    suspend fun deleteRemoteFile(remotePath: String) = operationMutex.withLock {
        requireAbsoluteRemotePath(remotePath)
        withContext(Dispatchers.IO) {
            val active = client ?: throw IOException("No watch is connected.")
            val quoted = quote(remotePath)
            val deleted = active.shell("rm -f -- $quoted")
            check(deleted.exitCode == 0) { "Could not delete watch file: ${deleted.allOutput}" }
            val verification = active.shell("test ! -e $quoted && test ! -L $quoted")
            check(verification.exitCode == 0) {
                "The watch file still exists after the delete operation: $remotePath"
            }
        }
    }

    fun isConnected(): Boolean = client?.connectionCheck() == true

    fun currentEndpoint(): WatchAdbEndpoint? = connectedEndpoint

    override fun close() {
        runCatching { client?.close() }
        client = null
        connectedEndpoint = null
        mdns.close()
    }

    private fun requireAbsoluteRemotePath(path: String) {
        require(path.startsWith("/") && !path.contains('\u0000')) {
            "Watch paths must be absolute device paths."
        }
    }

    private fun quote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"
}
 
data class WatchDeviceInfo(
    val model: String,
    val androidVersion: String,
    val storageTotalBytes: Long?,
    val storageUsedBytes: Long?,
    val storageAvailableBytes: Long?
)
