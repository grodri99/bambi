package android.net.nsd

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener
import kotlin.concurrent.thread

/** Servicio anunciado o encontrado en la red local (como en Android). */
class NsdServiceInfo {
    var serviceName: String = ""
    var serviceType: String = ""
    var port: Int = 0
    var host: InetAddress? = null
    var hostAddresses: List<InetAddress> = emptyList()

    /** Datos que acompañan al anuncio (registro TXT). */
    val attributes: MutableMap<String, ByteArray> = LinkedHashMap()

    fun setAttribute(key: String, value: String) { attributes[key] = value.toByteArray() }
}

/**
 * NsdManager de Android sobre JmDNS (mDNS/Bonjour en Java): anunciar, buscar y resolver servicios en la red local.
 * Lo usan el traspaso de configuración y «Pasar a otra tele», así el Mac habla con las teles de casa.
 */
class NsdManager {
    interface RegistrationListener {
        fun onServiceRegistered(info: NsdServiceInfo)
        fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int)
        fun onServiceUnregistered(info: NsdServiceInfo)
        fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int)
    }
    interface DiscoveryListener {
        fun onDiscoveryStarted(serviceType: String)
        fun onDiscoveryStopped(serviceType: String)
        fun onStartDiscoveryFailed(serviceType: String, errorCode: Int)
        fun onStopDiscoveryFailed(serviceType: String, errorCode: Int)
        fun onServiceFound(info: NsdServiceInfo)
        fun onServiceLost(info: NsdServiceInfo)
    }
    interface ResolveListener {
        fun onResolveFailed(info: NsdServiceInfo, errorCode: Int)
        fun onServiceResolved(info: NsdServiceInfo)
    }

    private val registered = ConcurrentHashMap<RegistrationListener, ServiceInfo>()

    /** Los que se están anunciando: anunciar tarda, y se puede pedir que se quite antes de que termine. */
    private val announcing: MutableSet<RegistrationListener> = ConcurrentHashMap.newKeySet()
    private val discoveries = ConcurrentHashMap<DiscoveryListener, Pair<String, ServiceListener>>()

    fun registerService(info: NsdServiceInfo, protocol: Int, listener: RegistrationListener) {
        val service = ServiceInfo.create(fq(info.serviceType), info.serviceName, info.port, 0, 0, info.attributes.toMap())
        announcing += listener
        thread(isDaemon = true, name = "nsd-register") {
            runCatching { mdns().registerService(service) }
                .onSuccess {
                    registered[listener] = service
                    if (announcing.remove(listener)) listener.onServiceRegistered(info) else unregisterService(listener)
                }
                .onFailure { announcing -= listener; listener.onRegistrationFailed(info, FAILURE_INTERNAL_ERROR) }
        }
    }

    fun unregisterService(listener: RegistrationListener) {
        announcing -= listener
        val service = registered.remove(listener) ?: return
        thread(isDaemon = true, name = "nsd-unregister") { runCatching { mdns().unregisterService(service) } }
    }

    fun discoverServices(serviceType: String, protocol: Int, listener: DiscoveryListener) {
        val type = fq(serviceType)
        val jl = object : ServiceListener {
            override fun serviceAdded(event: ServiceEvent) {
                listener.onServiceFound(toNsd(event.name, serviceType, event.info))
                event.dns.requestServiceInfo(event.type, event.name, 3_000)
            }
            override fun serviceRemoved(event: ServiceEvent) = listener.onServiceLost(toNsd(event.name, serviceType, event.info))
            override fun serviceResolved(event: ServiceEvent) = Unit
        }
        discoveries[listener] = type to jl
        thread(isDaemon = true, name = "nsd-discover") {
            runCatching { mdns().addServiceListener(type, jl) }
                .onSuccess { listener.onDiscoveryStarted(serviceType) }
                .onFailure { discoveries.remove(listener); listener.onStartDiscoveryFailed(serviceType, FAILURE_INTERNAL_ERROR) }
        }
    }

    fun stopServiceDiscovery(listener: DiscoveryListener) {
        val (type, jl) = discoveries.remove(listener) ?: return
        runCatching { instance?.removeServiceListener(type, jl) }
        listener.onDiscoveryStopped(type)
    }

    fun resolveService(info: NsdServiceInfo, listener: ResolveListener) {
        thread(isDaemon = true, name = "nsd-resolve") {
            val found = runCatching { mdns().getServiceInfo(fq(info.serviceType), info.serviceName, 5_000) }.getOrNull()
            val host = found?.inet4Addresses?.firstOrNull() ?: found?.inetAddresses?.firstOrNull()
            if (found == null || host == null) listener.onResolveFailed(info, FAILURE_INTERNAL_ERROR)
            else listener.onServiceResolved(toNsd(found.name, info.serviceType, found).also {
                it.host = host
                it.hostAddresses = found.inet4Addresses.toList() + found.inet6Addresses
                for (key in found.propertyNames) found.getPropertyBytes(key)?.let { value -> it.attributes[key] = value }
            })
        }
    }

    private fun toNsd(name: String, type: String, info: ServiceInfo?) = NsdServiceInfo().apply {
        serviceName = name
        serviceType = type
        port = info?.port ?: 0
        host = info?.inet4Addresses?.firstOrNull()
    }

    companion object {
        const val PROTOCOL_DNS_SD = 1
        const val FAILURE_INTERNAL_ERROR = 0

        /** "_bambi._tcp" o "_bambi._tcp." → "_bambi._tcp.local." (JmDNS quiere el nombre completo). */
        fun fq(type: String): String {
            val t = type.trimEnd('.')
            return if (t.endsWith(".local")) "$t." else "$t.local."
        }

        @Volatile private var instance: JmDNS? = null

        /** Un JmDNS por proceso, en la IPv4 de la red local (la misma que anuncia el traspaso). */
        @Synchronized private fun mdns(): JmDNS = instance ?: JmDNS.create(localIpv4() ?: InetAddress.getLocalHost(), "bambi-mac").also {
            instance = it
            Runtime.getRuntime().addShutdownHook(Thread { runCatching { it.close() } })
        }

        private fun localIpv4(): InetAddress? = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            // La wifi o el cable (en0, en1…) antes que una VPN o la red de una máquina virtual.
            .sortedBy { if (it.name.startsWith("en")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
    }
}
