package com.shieldstream.tv.settings.transfer

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import com.shieldstream.tv.domain.BackupRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Otra tele con Bambi que está ofreciendo su configuración en la red de casa. */
data class TransferPeer(val name: String, val host: String, val port: Int)

/**
 * Pasa la configuración de Bambi de una tele a otra por la red de casa, sin cuentas ni nubes:
 * - La que la envía abre un pequeño servidor, se anuncia en la red (NSD/mDNS) y enseña un código de 6 cifras.
 * - La que la recibe la encuentra sola, se escribe el código y se descarga la copia, cifrada con ese código.
 * El servidor dura 10 minutos y se cierra tras 5 códigos erróneos.
 */
@Singleton
class DeviceTransfer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backup: BackupRepository,
) {
    private val nsd: NsdManager? get() = context.getSystemService(Context.NSD_SERVICE) as? NsdManager

    // ----------------------------------------------------------------------------------------- envío
    private var server: SendServer? = null
    private var registration: NsdManager.RegistrationListener? = null

    private val _sent = MutableStateFlow(false)
    /** La otra tele ya se ha llevado la configuración. */
    val sent: StateFlow<Boolean> = _sent.asStateFlow()

    /** Empieza a ofrecer la configuración; devuelve el código que hay que escribir en la otra tele. */
    @Synchronized
    fun startSending(): String {
        stopSending()
        _sent.value = false
        val code = (SecureRandom().nextInt(900_000) + 100_000).toString()
        val address = localIpv4Address() ?: throw IOException("Sin red")
        val s = SendServer(address, code)
        s.start(5_000)
        server = s
        val info = NsdServiceInfo().apply {
            serviceName = "Bambi · ${Build.MODEL}"
            serviceType = SERVICE_TYPE
            port = s.listeningPort
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) { Log.w(TAG, "NSD registro: $errorCode") }
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        runCatching { nsd?.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener); registration = listener }
        return code
    }

    @Synchronized
    fun stopSending() {
        registration?.let { runCatching { nsd?.unregisterService(it) } }
        registration = null
        server?.stop()
        server = null
    }

    private inner class SendServer(address: String, private val code: String) : NanoHTTPD(address, 0) {
        private val expiresAt = System.currentTimeMillis() + SESSION_MS
        private var failures = 0

        override fun serve(session: IHTTPSession): Response {
            if (System.currentTimeMillis() > expiresAt || failures >= MAX_FAILURES) {
                return newFixedLengthResponse(Response.Status.GONE, MIME_PLAINTEXT, "expired")
            }
            if (session.method != Method.GET || session.uri != "/backup") {
                return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "not found")
            }
            val supplied = session.headers[CODE_HEADER.lowercase()].orEmpty().toByteArray()
            if (!MessageDigest.isEqual(supplied, code.toByteArray())) {
                failures++
                return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "wrong code")
            }
            val sealed = backup.exportSealed(code)
            _sent.value = true
            return newFixedLengthResponse(Response.Status.OK, "application/octet-stream", ByteArrayInputStream(sealed), sealed.size.toLong())
        }
    }

    // ----------------------------------------------------------------------------------------- recepción
    private val _peers = MutableStateFlow<List<TransferPeer>>(emptyList())
    val peers: StateFlow<List<TransferPeer>> = _peers.asStateFlow()
    private var discovery: NsdManager.DiscoveryListener? = null

    @Synchronized
    fun startDiscovery() {
        stopDiscovery()
        _peers.value = emptyList()
        val manager = nsd ?: return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { Log.w(TAG, "NSD búsqueda: $errorCode") }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceLost(info: NsdServiceInfo) {
                _peers.value = _peers.value.filterNot { it.name == info.serviceName }
            }
            override fun onServiceFound(info: NsdServiceInfo) {
                // Android solo resuelve un servicio a la vez: si falla por eso, basta con volver a abrir la pantalla.
                runCatching {
                    manager.resolveService(
                        info,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) { Log.w(TAG, "NSD resolver: $errorCode") }
                            override fun onServiceResolved(info: NsdServiceInfo) {
                                val host = info.host?.hostAddress?.substringBefore('%') ?: return
                                if (host == localIpv4Address()) return // esta misma tele
                                val peer = TransferPeer(info.serviceName, host, info.port)
                                _peers.value = (_peers.value.filterNot { it.name == peer.name } + peer)
                            }
                        },
                    )
                }
            }
        }
        runCatching { manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener); discovery = listener }
    }

    @Synchronized
    fun stopDiscovery() {
        discovery?.let { runCatching { nsd?.stopServiceDiscovery(it) } }
        discovery = null
    }

    /** Se trae la configuración de [peer] con [code] y la aplica. Después hay que reiniciar la app. */
    fun receive(peer: TransferPeer, code: String): ReceiveResult {
        val connection = URL("http://${peer.host}:${peer.port}/backup").openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 20_000
            connection.setRequestProperty(CODE_HEADER, code)
            when (connection.responseCode) {
                200 -> {
                    val data = connection.inputStream.use { it.readBytes() }
                    backup.importSealed(data, code)
                    ReceiveResult.Done
                }
                403 -> ReceiveResult.WrongCode
                410 -> ReceiveResult.Expired
                else -> ReceiveResult.Failed("HTTP ${connection.responseCode}")
            }
        } catch (e: Exception) {
            ReceiveResult.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            connection.disconnect()
        }
    }

    sealed interface ReceiveResult {
        data object Done : ReceiveResult
        data object WrongCode : ReceiveResult
        data object Expired : ReceiveResult
        data class Failed(val message: String) : ReceiveResult
    }

    private fun localIpv4Address(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .sortedBy { iface -> if (iface.name == "wlan0") 0 else if (iface.name == "eth0") 1 else 2 }
            .flatMap { iface -> iface.inetAddresses.toList() }
            .firstOrNull { a -> a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress }
            ?.hostAddress
            ?.substringBefore('%')
    }.getOrNull()

    private companion object {
        const val TAG = "DeviceTransfer"
        const val SERVICE_TYPE = "_bambiconfig._tcp."
        const val CODE_HEADER = "X-Bambi-Code"
        const val SESSION_MS = 10 * 60 * 1000L
        const val MAX_FAILURES = 5
    }
}
