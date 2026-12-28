package com.shieldstream.tv.settings.nearby

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.shieldstream.tv.domain.ApiKeysRepository
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.Handoff
import com.shieldstream.tv.domain.HandoffResult
import com.shieldstream.tv.domain.NearbyTv
import com.shieldstream.tv.domain.NearbyTvs
import com.shieldstream.tv.domain.ProfileRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.settings.phoneconfig.localIpv4Address
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Las teles de casa se encuentran solas por la red (NSD) mientras tienen Bambi a la vista y se hablan cifrado, sin
 * cuentas ni servidores de nadie.
 */
@Singleton
class LocalNearbyTvs @Inject constructor(
    @ApplicationContext private val context: Context,
    private val apiKeys: ApiKeysRepository,
    private val settings: SettingsRepository,
    private val profiles: ProfileRepository,
) : NearbyTvs {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nsd: NsdManager? get() = context.getSystemService(Context.NSD_SERVICE) as? NsdManager

    override val ownName: StateFlow<String> = settings.extras.map { it.tvName ?: deviceName() }
        .stateIn(scope, SharingStarted.Eagerly, settings.currentExtras.tvName ?: deviceName())

    private val _tvs = MutableStateFlow<List<NearbyTv>>(emptyList())
    override val tvs: StateFlow<List<NearbyTv>> = _tvs.asStateFlow()
    private val _incoming = MutableStateFlow<Handoff?>(null)
    override val incoming: StateFlow<Handoff?> = _incoming.asStateFlow()
    private val _waiting = MutableStateFlow<Handoff?>(null)
    override val waiting: StateFlow<Handoff?> = _waiting.asStateFlow()

    @Volatile private var visible = false
    @Volatile private var watching = false

    /** Lo que esta tele tiene esperando a otra, y hasta cuándo. */
    @Volatile private var left: Pair<Handoff, Long>? = null

    /** De qué tele viene lo de [waiting]. */
    @Volatile private var waitingFrom: NearbyPeer? = null

    private fun homeKeys() = HomeKeys(
        apiKeys.keys.value.filterKeys { it.isDebrid || it in PERSONAL_KEYS }.values.mapNotNull { it?.trim() },
    )

    private fun deviceName(): String =
        runCatching { Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL

    // ------------------------------------------------------------------------------------ lo que ven las demás

    private val host = object : NearbyHost {
        override fun keys() = homeKeys()
        override fun name() = ownName.value
        override fun state(): String = when {
            profiles.active.value.kids -> NearbyTv.State.KIDS
            // En segundo plano solo se atiende por lo que está esperando: aquí no se abriría nada.
            watching || !visible || _incoming.value != null -> NearbyTv.State.WATCHING
            else -> NearbyTv.State.FREE
        }.name

        override fun waiting(): HandoffDto? = left?.takeIf { SystemClock.elapsedRealtime() < it.second }?.first?.toDto()
        override fun receive(handoff: HandoffDto): Boolean {
            if (state() != NearbyTv.State.FREE.name) return false
            Log.i(TAG, "Recibido de otra tele: ${handoff.sources.size} fuentes")
            _incoming.value = handoff.toHandoff()
            return true
        }

        override fun waitingTaken() {
            left = null
            if (!visible) close()
        }
    }

    private var server: NearbyServer? = null
    private var registration: NsdManager.RegistrationListener? = null

    @Synchronized
    private fun open() {
        if (server != null) return
        val address = localIpv4Address() ?: return
        val started = runCatching { NearbyServer(address, host).apply { start(SOCKET_TIMEOUT_MS) } }
            .onFailure { Log.w(TAG, "No se pudo abrir: ${it.message}") }.getOrNull() ?: return
        server = started
        val info = NsdServiceInfo().apply {
            serviceName = "Bambi-${randomId(6)}"
            serviceType = SERVICE_TYPE
            port = started.listeningPort
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) { Log.w(TAG, "NSD registro: $errorCode") }
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        runCatching { nsd?.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }.onSuccess { registration = listener }
    }

    @Synchronized
    private fun close() {
        registration?.let { runCatching { nsd?.unregisterService(it) } }
        registration = null
        server?.stop()
        server = null
    }

    private var closeJob: Job? = null

    override fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        scope.launch {
            if (visible) {
                open()
                askForWaiting()
            } else if (left == null) {
                close()
            }
        }
    }

    override fun setWatching(watching: Boolean) {
        this.watching = watching
        // Se ha vuelto a poner algo aquí: ya no espera a ninguna.
        if (watching) left = null
    }

    override fun leaveWaiting(handoff: Handoff) {
        left = handoff.copy(from = ownName.value) to SystemClock.elapsedRealtime() + WAITING_MS
        closeJob?.cancel()
        closeJob = scope.launch {
            open()
            delay(WAITING_MS)
            left = null
            if (!visible) close()
        }
    }

    // ------------------------------------------------------------------------------------ buscar a las demás

    private val peers = ConcurrentHashMap<String, NearbyPeer>()
    private var lookJob: Job? = null

    @Synchronized
    override fun look() {
        if (lookJob?.isActive == true) return
        peers.clear()
        _tvs.value = emptyList()
        lookJob = scope.launch { search { refresh(it) } }
    }

    @Synchronized
    override fun stopLooking() {
        lookJob?.cancel()
        lookJob = null
    }

    /** Busca hasta que se cancela; cada poco vuelve a preguntar a las encontradas por si han empezado a ver algo. */
    private suspend fun search(onFound: suspend (NearbyPeer) -> Unit) {
        val manager = nsd ?: return
        val found = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { Log.w(TAG, "NSD búsqueda: $errorCode") }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onServiceFound(info: NsdServiceInfo) { found.trySend(info) }
        }
        try {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            while (currentCoroutineActive()) {
                // Android solo resuelve un servicio a la vez: de uno en uno.
                val info = withTimeoutOrNull(REFRESH_MS) { found.receive() }
                if (info == null) {
                    peers.values.forEach { onFound(it) }
                    continue
                }
                val (address, port) = resolve(manager, info) ?: continue
                if (address == localIpv4Address()) continue
                val peer = peers.getOrPut("$address:$port") { NearbyPeer(address, port) }
                onFound(peer)
            }
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "NSD: ${e.message}")
        } finally {
            runCatching { manager.stopServiceDiscovery(listener) }
        }
    }

    private suspend fun currentCoroutineActive() = kotlin.coroutines.coroutineContext.isActive

    private suspend fun resolve(manager: NsdManager, info: NsdServiceInfo): Pair<String, Int>? = withTimeoutOrNull(RESOLVE_MS) {
        suspendCancellableCoroutine { continuation ->
            val listener = object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    Log.w(TAG, "NSD resolver: $errorCode")
                    if (continuation.isActive) continuation.resume(null)
                }

                override fun onServiceResolved(info: NsdServiceInfo) {
                    val address = info.host?.hostAddress?.substringBefore('%')
                    if (continuation.isActive) continuation.resume(address?.let { it to info.port })
                }
            }
            runCatching { manager.resolveService(info, listener) }.onFailure { if (continuation.isActive) continuation.resume(null) }
        }
    }

    private fun refresh(peer: NearbyPeer) {
        val id = "${peer.host}:${peer.port}"
        val tv = when (val hello = peer.hello(homeKeys())) {
            is NearbyPeer.Hello.Known ->
                NearbyTv(id, hello.name, NearbyTv.State.entries.firstOrNull { it.name == hello.state } ?: NearbyTv.State.WATCHING)
            NearbyPeer.Hello.Stranger -> NearbyTv(id, "Bambi", NearbyTv.State.OTHER_ACCOUNT)
            NearbyPeer.Hello.Gone -> null
        }
        _tvs.update { list ->
            val others = list.filterNot { it.id == id }
            // En su sitio: si cambiara de orden al refrescarse, el foco acabaría en otra tele.
            when {
                tv == null -> others
                list.any { it.id == id } -> list.map { if (it.id == id) tv else it }
                else -> list + tv
            }
        }
    }

    override suspend fun send(tv: NearbyTv, handoff: Handoff): HandoffResult = withContext(Dispatchers.IO) {
        val peer = peers[tv.id] ?: return@withContext HandoffResult.FAILED
        val dto = handoff.copy(from = ownName.value).toDto()
        // Si acaba de reabrir Bambi, su sesión es otra: se saluda y se repite.
        var code = peer.send(dto)
        if (code == null || code == 403) {
            peer.hello(homeKeys())
            code = peer.send(dto)
        }
        Log.i(TAG, "Pasar a otra tele: $code")
        when (code) {
            200 -> HandoffResult.SENT
            409 -> HandoffResult.BUSY
            else -> HandoffResult.FAILED
        }
    }

    /** Al abrir Bambi: por si en otra tele se dejó algo esperando. */
    private suspend fun askForWaiting() {
        if (profiles.active.value.kids || homeKeys().keys.isEmpty()) return
        withTimeoutOrNull(ASK_MS) {
            search { peer ->
                val hello = peer.hello(homeKeys()) as? NearbyPeer.Hello.Known ?: return@search
                if (!hello.waiting || _waiting.value != null) return@search
                val handoff = peer.waiting() ?: return@search
                waitingFrom = peer
                _waiting.value = handoff.toHandoff()
            }
        }
    }

    override fun opened() {
        _incoming.value = null
    }

    override fun answerWaiting(accept: Boolean) {
        val handoff = _waiting.value ?: return
        val peer = waitingFrom
        _waiting.value = null
        waitingFrom = null
        // También al decir que no: si no, preguntaría otra vez cada vez que se abre.
        scope.launch { peer?.taken() }
        if (accept) _incoming.value = handoff
    }

    private companion object {
        const val TAG = "NearbyTvs"
        const val SERVICE_TYPE = "_bambitv._tcp."
        const val SOCKET_TIMEOUT_MS = 5_000
        const val WAITING_MS = 2 * 60 * 60_000L
        const val REFRESH_MS = 4_000L
        const val RESOLVE_MS = 5_000L
        const val ASK_MS = 8_000L

        /** Claves gratuitas pero personales: valen para reconocerse a quien no use debrid. */
        val PERSONAL_KEYS = setOf(ApiService.SUBDL, ApiService.OPENSUBTITLES, ApiService.MDBLIST)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class NearbyModule {
    @Binds
    abstract fun bindNearbyTvs(impl: LocalNearbyTvs): NearbyTvs
}
