package com.superchilpil.jtgpodcastmanager.watch

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class WatchAdbServiceType {
    ADB,
    TLS_CONNECT,
    TLS_PAIRING
}

data class WatchAdbEndpoint(
    val name: String,
    val host: String,
    val port: Int,
    val serviceType: WatchAdbServiceType
)

data class WatchMdnsState(
    val loading: Boolean = false,
    val status: String = "Stopped",
    val connectDevices: List<WatchAdbEndpoint> = emptyList(),
    val pairDevices: List<WatchAdbEndpoint> = emptyList()
)

/** Android NSD-based discovery for the three Wireless ADB Bonjour services. */
class WatchMdnsDiscovery(context: Context) : AutoCloseable {
    private val manager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val lock = Any()
    private val listeners = mutableMapOf<String, NsdManager.DiscoveryListener>()
    private val _state = MutableStateFlow(WatchMdnsState())
    val state: StateFlow<WatchMdnsState> = _state.asStateFlow()

    fun start() {
        synchronized(lock) {
            if (listeners.isNotEmpty()) return
            _state.update { it.copy(loading = true, status = "Discovering", connectDevices = emptyList(), pairDevices = emptyList()) }
            listOf(
                "_adb._tcp.",
                "_adb-tls-connect._tcp.",
                "_adb-tls-pairing._tcp."
            ).forEach { serviceType ->
                val listener = createListener(serviceType)
                listeners[serviceType] = listener
                try {
                    manager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
                } catch (error: Exception) {
                    listeners.remove(serviceType)
                    _state.update { it.copy(status = error.message ?: "Discovery failed") }
                }
            }
            if (listeners.isEmpty()) _state.update { it.copy(loading = false) }
        }
    }

    fun stop() {
        synchronized(lock) {
            listeners.values.toList().forEach { listener ->
                runCatching { manager.stopServiceDiscovery(listener) }
            }
            listeners.clear()
            _state.value = WatchMdnsState(status = "Stopped")
        }
    }

    private fun createListener(expectedType: String) = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) {
            _state.update { it.copy(loading = false, status = "Discovering") }
        }

        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            val type = serviceType(serviceInfo.serviceType) ?: serviceType(expectedType) ?: return
            try {
                manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                        _state.update { it.copy(status = "Could not resolve ${info.serviceName} (error $errorCode)") }
                    }

                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = info.host?.hostAddress ?: return
                        val endpoint = WatchAdbEndpoint(info.serviceName, host, info.port, type)
                        _state.update { current ->
                            val connect = current.connectDevices.filterNot { it.name == endpoint.name && it.serviceType == endpoint.serviceType } +
                                if (type == WatchAdbServiceType.TLS_PAIRING) emptyList() else listOf(endpoint)
                            val pairing = current.pairDevices.filterNot { it.name == endpoint.name } +
                                if (type == WatchAdbServiceType.TLS_PAIRING) listOf(endpoint) else emptyList()
                            current.copy(connectDevices = connect, pairDevices = pairing)
                        }
                    }
                })
            } catch (error: Exception) {
                _state.update { it.copy(status = error.message ?: "Service resolution failed") }
            }
        }

        override fun onServiceLost(serviceInfo: NsdServiceInfo) {
            _state.update { current ->
                current.copy(
                    connectDevices = current.connectDevices.filterNot { it.name == serviceInfo.serviceName },
                    pairDevices = current.pairDevices.filterNot { it.name == serviceInfo.serviceName }
                )
            }
        }

        override fun onDiscoveryStopped(serviceType: String) = Unit

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            runCatching { manager.stopServiceDiscovery(this) }
            _state.update { it.copy(loading = false, status = "Discovery failed for $serviceType (error $errorCode)") }
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
            runCatching { manager.stopServiceDiscovery(this) }
            _state.update { it.copy(status = "Could not stop discovery for $serviceType (error $errorCode)") }
        }
    }

    private fun serviceType(value: String): WatchAdbServiceType? = when {
        value.contains("_adb-tls-pairing") -> WatchAdbServiceType.TLS_PAIRING
        value.contains("_adb-tls-connect") -> WatchAdbServiceType.TLS_CONNECT
        value.contains("_adb._tcp") -> WatchAdbServiceType.ADB
        else -> null
    }

    override fun close() = stop()
}
