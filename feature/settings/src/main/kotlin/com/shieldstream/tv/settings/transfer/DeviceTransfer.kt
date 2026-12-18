package com.shieldstream.tv.settings.transfer

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import org.bouncycastle.crypto.CryptoException
import com.shieldstream.tv.domain.BackupRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.security.SecureRandom
import org.json.JSONObject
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
 * - La que la recibe la encuentra sola y usa el código en un intercambio J-PAKE. El código nunca viaja por HTTP.
 * - La copia se cifra con la clave de sesión acordada, no con el código de seis cifras.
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
        private var completed = false
        private var handshake: TransferHandshake? = null

        @Synchronized
        override fun serve(session: IHTTPSession): Response {
            if (System.currentTimeMillis() > expiresAt || failures >= MAX_FAILURES || completed) {
                return newFixedLengthResponse(Response.Status.GONE, MIME_PLAINTEXT, "expired")
            }
            if (session.method == Method.GET && session.uri == "/pair/start") {
                handshake = TransferHandshake("sender", code)
                return jsonResponse(handshake!!.round1())
            }
            if (session.method != Method.POST || session.uri !in PAIR_ENDPOINTS) {
                return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "not found")
            }
            val current = handshake ?: return newFixedLengthResponse(Response.Status.CONFLICT, MIME_PLAINTEXT, "start pairing first")
            return try {
                val request = readJson(session)
                when (session.uri) {
                    "/pair/round1" -> {
                        current.acceptRound1(request)
                        jsonResponse(current.round2())
                    }
                    "/pair/round2" -> {
                        current.acceptRound2(request)
                        jsonResponse(current.confirmation())
                    }
                    else -> {
                        current.acceptConfirmation(request)
                        val sealed = backup.exportSealed(current.sessionPassword())
                        completed = true
                        _sent.value = true
                        newFixedLengthResponse(Response.Status.OK, "application/octet-stream", ByteArrayInputStream(sealed), sealed.size.toLong())
                    }
                }
            } catch (_: Exception) {
                failures++
                handshake = null
                newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "pairing failed")
            }
        }

        private fun readJson(session: IHTTPSession): JSONObject {
            val length = session.headers["content-length"]?.toIntOrNull() ?: throw IOException("missing length")
            require(length in 1..MAX_HANDSHAKE_BYTES)
            val bytes = ByteArray(length)
            java.io.DataInputStream(session.inputStream).readFully(bytes)
            return JSONObject(String(bytes, Charsets.UTF_8))
        }

        private fun jsonResponse(data: JSONObject): Response =
            newFixedLengthResponse(Response.Status.OK, "application/json", data.toString()).apply {
                addHeader("Cache-Control", "no-store")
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

    /** Se empareja con [peer], descarga la copia con una clave de sesión y la aplica. */
    fun receive(peer: TransferPeer, code: String): ReceiveResult {
        return try {
            val local = TransferHandshake("receiver", code)
            val receiverRound1 = local.round1()
            local.acceptRound1(exchange(peer, "/pair/start"))
            val receiverRound2 = local.round2()
            val senderRound2 = exchange(peer, "/pair/round1", receiverRound1)
            local.acceptRound2(senderRound2)
            val receiverConfirmation = local.confirmation()
            val senderConfirmation = exchange(peer, "/pair/round2", receiverRound2)
            local.acceptConfirmation(senderConfirmation)
            val data = exchangeBytes(peer, "/pair/finish", receiverConfirmation)
            backup.importSealed(data, local.sessionPassword())
            ReceiveResult.Done
        } catch (_: WrongTransferCode) {
            ReceiveResult.WrongCode
        } catch (_: CryptoException) {
            ReceiveResult.WrongCode
        } catch (_: ExpiredTransfer) {
            ReceiveResult.Expired
        } catch (_: IncompatibleTransfer) {
            ReceiveResult.Incompatible
        } catch (e: Exception) {
            ReceiveResult.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun exchange(peer: TransferPeer, path: String, payload: JSONObject? = null): JSONObject =
        JSONObject(String(exchangeBytes(peer, path, payload, MAX_HANDSHAKE_BYTES), Charsets.UTF_8))

    private fun exchangeBytes(peer: TransferPeer, path: String, payload: JSONObject?, limit: Int = MAX_BACKUP_BYTES): ByteArray {
        val connection = URL("http://${peer.host}:${peer.port}$path").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 20_000
            if (payload != null) {
                val body = payload.toString().toByteArray(Charsets.UTF_8)
                require(body.size <= MAX_HANDSHAKE_BYTES)
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            when (connection.responseCode) {
                403 -> throw WrongTransferCode()
                410 -> throw ExpiredTransfer()
                404 -> throw IncompatibleTransfer()
                200 -> Unit
                else -> throw IOException("HTTP ${connection.responseCode}: incompatible or unavailable transfer")
            }
            connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (output.size() + read > limit) throw IOException("Transfer too large")
                    output.write(buffer, 0, read)
                }
                return output.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }

    private class WrongTransferCode : IOException()
    private class ExpiredTransfer : IOException()
    private class IncompatibleTransfer : IOException()

    sealed interface ReceiveResult {
        data object Done : ReceiveResult
        data object WrongCode : ReceiveResult
        data object Expired : ReceiveResult
        data object Incompatible : ReceiveResult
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
        val PAIR_ENDPOINTS = setOf("/pair/round1", "/pair/round2", "/pair/finish")
        const val SESSION_MS = 10 * 60 * 1000L
        const val MAX_FAILURES = 5
        const val MAX_HANDSHAKE_BYTES = 8 * 1024
        const val MAX_BACKUP_BYTES = 16 * 1024 * 1024
    }
}
