package com.superchilpil.jtgpodcastmanager.watch

import android.content.Context
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.cert.KadbCert
import com.flyfishxu.kadb.cert.OkioFilePrivateKeyStore
import com.flyfishxu.kadb.mdns.KadbMdnsAndroid
import com.flyfishxu.kadb.mdns.MdnsEndpoint
import com.flyfishxu.kadb.mdns.MdnsServiceType
import kotlinx.coroutines.Dispatchers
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
    private val mdns = KadbMdnsAndroid(appContext)
    private var client: Kadb? = null
    private var connectedEndpoint: MdnsEndpoint? = null

    val discoveryState = mdns.state

    init {
        val keyFile = File(appContext.filesDir, "adb/hostkey.pem")
        KadbCert.configure(
            store = OkioFilePrivateKeyStore(keyFile.absolutePath.toPath())
        )
        // Create the persistent identity now so pairing and future reconnects
        // always use the same ADB host key.
        KadbCert.ensureReady()
    }

    fun startDiscovery() = mdns.start()

    fun stopDiscovery() = mdns.stop()

    suspend fun pair(endpoint: MdnsEndpoint, pairingCode: String) {
        require(endpoint.serviceType == MdnsServiceType.TLS_PAIRING) {
            "Select the pairing endpoint shown by the watch's Pair new device screen."
        }
        require(pairingCode.matches(Regex("\\d{6}"))) {
            "The Wireless debugging pairing code must contain six digits."
        }
        withContext(Dispatchers.IO) {
            Kadb.pair(endpoint.host, endpoint.port, pairingCode)
        }
    }

    suspend fun connect(endpoint: MdnsEndpoint) = operationMutex.withLock {
        require(endpoint.serviceType == MdnsServiceType.TLS_CONNECT || endpoint.serviceType == MdnsServiceType.ADB) {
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
            } catch (error: Throwable) {
                candidate.close()
                throw error
            }
        }
    }

    suspend fun disconnect() = operationMutex.withLock {
        withContext(Dispatchers.IO) {
            client?.close()
            client = null
            connectedEndpoint = null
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

    fun currentEndpoint(): MdnsEndpoint? = connectedEndpoint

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
