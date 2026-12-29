package com.shieldstream.tv.desktop

import com.shieldstream.tv.domain.Handoff
import com.shieldstream.tv.domain.HandoffResult
import com.shieldstream.tv.domain.NearbyTv
import com.shieldstream.tv.settings.nearby.HandoffDto
import com.shieldstream.tv.settings.nearby.HomeKeys
import com.shieldstream.tv.settings.nearby.NearbyHost
import com.shieldstream.tv.settings.nearby.NearbyPeer
import com.shieldstream.tv.settings.nearby.NearbyServer
import com.shieldstream.tv.settings.nearby.homeAddress
import com.shieldstream.tv.settings.nearby.randomId
import com.shieldstream.tv.settings.nearby.toDto
import com.shieldstream.tv.settings.nearby.toHandoff
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener

/**
 * Pasar lo que se está viendo entre este PC y las teles (u otros PC) de casa, sin cuentas ni servidores: se encuentran
 * por la red y se hablan cifrado con el mismo código que la tele (HandoffCodec y NearbyLink). Si algo falla (sin red,
 * un cortafuegos), se queda sin las demás, pero Bambi sigue.
 */
class DesktopNearby(private val config: ConfigStore, private val state: () -> NearbyTv.State) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> System.err.println("otras teles: $e") })

    /** Recién llegado de otra: hay que abrirlo. */
    val incoming = MutableStateFlow<Handoff?>(null)

    /** Otra lo dejó esperando: hay que preguntar. */
    val waiting = MutableStateFlow<Handoff?>(null)
    private val found = MutableStateFlow<List<NearbyTv>>(emptyList())
    val tvs: StateFlow<List<NearbyTv>> = found

    private val peers = ConcurrentHashMap<String, NearbyPeer>()
    private var mdns: JmDNS? = null
    private var server: NearbyServer? = null
    private var ownService: String? = null
    private var address: String? = null
    private var look: Job? = null
    @Volatile private var left: Pair<Handoff, Long>? = null
    @Volatile private var waitingFrom: NearbyPeer? = null
    @Volatile private var asked = false

    val name: String get() = config.current.deviceName.trim().ifBlank { System.getenv("COMPUTERNAME")?.trim().orEmpty().ifBlank { "PC" } }

    /** Las mismas que cuentan en la tele: las de debrid y las gratuitas personales. */
    private fun keys() = config.current.let { c -> HomeKeys(listOf(c.debridKey, c.backupKey, c.mdbListKey, c.openSubtitlesKey).map { it.trim() }) }

    private val host = object : NearbyHost {
        override fun keys() = this@DesktopNearby.keys()
        override fun name() = this@DesktopNearby.name
        override fun state(): String = (if (incoming.value != null) NearbyTv.State.WATCHING else this@DesktopNearby.state()).name
        override fun waiting(): HandoffDto? = left?.takeIf { System.currentTimeMillis() < it.second }?.first?.toDto()
        override fun receive(handoff: HandoffDto): Boolean {
            if (state() != NearbyTv.State.FREE.name) return false
            incoming.value = handoff.toHandoff()
            return true
        }
        override fun waitingTaken() { left = null }
    }

    /** Se anuncia y pregunta una vez si en otra tele se dejó algo esperando. */
    fun start() {
        if (!config.current.nearby || keys().keys.isEmpty()) return
        scope.launch {
            open()
            if (!asked && state() != NearbyTv.State.KIDS) {
                asked = true
                delay(4_000)
                for (peer in peers.values) {
                    val hello = peer.hello(keys()) as? NearbyPeer.Hello.Known ?: continue
                    if (!hello.waiting || waiting.value != null) continue
                    waitingFrom = peer
                    waiting.value = peer.waiting()?.toHandoff()
                }
            }
        }
    }

    @Synchronized
    private fun open() {
        if (mdns != null) return
        val own = lanAddress() ?: return
        address = own.hostAddress
        val started = NearbyServer(own.hostAddress, host).apply { start(5_000) }
        server = started
        val dns = JmDNS.create(own, "bambi-${randomId(4).filter { it.isLetterOrDigit() }.lowercase()}")
        mdns = dns
        val service = "Bambi-${randomId(6)}"
        ownService = service
        dns.addServiceListener(TYPE, object : ServiceListener {
            override fun serviceAdded(event: ServiceEvent) { dns.requestServiceInfo(event.type, event.name, true) }
            override fun serviceRemoved(event: ServiceEvent) = Unit
            override fun serviceResolved(event: ServiceEvent) {
                val info = event.info ?: return
                if (event.name == ownService || info.port <= 0) return
                val found = (info.inet4Addresses.orEmpty().toList<InetAddress>() + info.inet6Addresses.orEmpty().toList<InetAddress>())
                val address = homeAddress(found, info.getPropertyString("ip")) ?: return
                if (address == this@DesktopNearby.address && info.port == started.listeningPort) return
                peers.getOrPut("$address:${info.port}") { NearbyPeer(address, info.port) }
            }
        })
        dns.registerService(ServiceInfo.create(TYPE, service, started.listeningPort, 0, 0, mapOf("ip" to own.hostAddress)))
    }

    fun close() {
        look?.cancel()
        server?.stop()
        // Cerrar JmDNS tarda unos segundos (se despide de la red): aparte, para no frenar el cierre de la ventana.
        mdns?.let { d -> kotlin.concurrent.thread(isDaemon = true) { runCatching { d.close() } } }
        mdns = null
        server = null
    }

    /** Pregunta a las encontradas cada poco, por si han empezado a ver algo, hasta [stopLooking]. */
    fun look() {
        if (look?.isActive == true) return
        found.value = emptyList()
        look = scope.launch {
            open()
            while (isActive) {
                peers.values.forEach { refresh(it) }
                delay(2_500)
            }
        }
    }

    fun stopLooking() { look?.cancel(); look = null }

    private fun refresh(peer: NearbyPeer) {
        val id = "${peer.host}:${peer.port}"
        val tv = when (val hello = peer.hello(keys())) {
            is NearbyPeer.Hello.Known -> NearbyTv(id, hello.name, NearbyTv.State.entries.firstOrNull { it.name == hello.state } ?: NearbyTv.State.WATCHING)
            NearbyPeer.Hello.Stranger -> NearbyTv(id, "Bambi", NearbyTv.State.OTHER_ACCOUNT)
            NearbyPeer.Hello.Gone -> null
        }
        found.update { list ->
            when {
                tv == null -> list.filterNot { it.id == id }
                list.any { it.id == id } -> list.map { if (it.id == id) tv else it }
                else -> list + tv
            }
        }
    }

    suspend fun send(tv: NearbyTv, handoff: Handoff): HandoffResult = withContext(Dispatchers.IO) {
        val peer = peers[tv.id] ?: return@withContext HandoffResult.FAILED
        val dto = handoff.copy(from = name).toDto()
        // Si acaba de reabrir Bambi, su sesión es otra: se saluda y se repite.
        var code = peer.send(dto)
        if (code == null || code == 403) {
            peer.hello(keys())
            code = peer.send(dto)
        }
        when (code) {
            200 -> HandoffResult.SENT
            409 -> HandoffResult.BUSY
            else -> HandoffResult.FAILED
        }
    }

    /** Se queda esperando dos horas: la primera tele que abra Bambi pregunta si se sigue en ella. */
    fun leaveWaiting(handoff: Handoff) {
        left = handoff.copy(from = name) to System.currentTimeMillis() + 2 * 3600_000L
        scope.launch { open() }
    }

    fun answerWaiting(accept: Boolean) {
        val handoff = waiting.value ?: return
        val peer = waitingFrom
        waiting.value = null
        waitingFrom = null
        // También al decir que no: si no, preguntaría otra vez cada vez que se abre.
        scope.launch { peer?.taken() }
        if (accept) incoming.value = handoff
    }

    companion object {
        private const val TYPE = "_bambitv._tcp.local."
        private val VIRTUAL = Regex("virtual|vmware|vethernet|hyper-v|wsl|loopback|tap-|nordlynx|wireguard|tailscale|zerotier|docker|bluetooth", RegexOption.IGNORE_CASE)

        /** La dirección de este PC en la red de casa, saltando adaptadores virtuales y VPN. */
        internal fun lanAddress(): InetAddress? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && !VIRTUAL.containsMatchIn("${it.name} ${it.displayName}") }
                .flatMap { it.inetAddresses.toList() }
                .filter { it is Inet4Address && it.isSiteLocalAddress }
                .minByOrNull { if (it.hostAddress.startsWith("192.168.")) 0 else 1 }
        }.getOrNull()
    }
}
