package com.shieldstream.tv.settings.nearby

import android.util.Base64
import fi.iki.elonen.NanoHTTPD
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.security.SecureRandom
import java.util.Collections
import kotlinx.serialization.KSerializer

private fun ByteArray.base64(): String = Base64.encodeToString(this, Base64.NO_WRAP)
private fun String.unbase64(): ByteArray? = runCatching { Base64.decode(this, Base64.NO_WRAP) }.getOrNull()

internal fun randomId(bytes: Int = 9): String =
    Base64.encodeToString(ByteArray(bytes).also(SecureRandom()::nextBytes), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

/** Lo que esta tele contesta a las otras. */
internal interface NearbyHost {
    fun keys(): HomeKeys
    fun name(): String
    fun state(): String

    /** Lo que se ha dejado esperando; null si nada. */
    fun waiting(): HandoffDto?

    /** False si ahora no se puede recibir. */
    fun receive(handoff: HandoffDto): Boolean

    /** Otra tele se ha llevado lo que esperaba. */
    fun waitingTaken()
}

/** Servidor en la red de casa. A quien no tenga las claves de la casa solo le dice que no. */
internal class NearbyServer(address: String?, private val host: NearbyHost) : NanoHTTPD(address, 0) {
    private val session = randomId()
    private val seen = Collections.synchronizedSet(LinkedHashSet<String>())

    override fun serve(request: IHTTPSession): Response {
        if (request.method != Method.POST) return reply(Response.Status.NOT_FOUND)
        val length = request.headers["content-length"]?.toLongOrNull() ?: 0L
        if (length !in 1..MAX_BODY) return reply(Response.Status.BAD_REQUEST)
        val body = HashMap<String, String>()
        val text = runCatching {
            request.parseBody(body)
            body["postData"].orEmpty()
        }.getOrDefault("")
        val message = text.trim().unbase64() ?: return reply(Response.Status.BAD_REQUEST)
        val (plain, key) = host.keys().open(message) ?: return reply(Response.Status.FORBIDDEN)
        return runCatching { answer(request.uri, plain, key, text) }.getOrElse { reply(Response.Status.BAD_REQUEST) }
    }

    private fun answer(path: String, plain: String, key: ByteArray, raw: String): Response {
        if (path == "/hello") {
            val ask = NearbyJson.decodeFromString(AskDto.serializer(), plain)
            return sealed(HelloDto.serializer(), HelloDto(ask.nonce, session, host.name(), host.state(), host.waiting() != null), key)
        }
        if (path == "/send") {
            val sent = NearbyJson.decodeFromString(SendDto.serializer(), plain)
            // Un mensaje grabado y repetido no vale: ni de otra sesión ni dos veces.
            if (sent.session != session || !seen.add(raw.take(SEEN_CHARS))) return reply(Response.Status.FORBIDDEN)
            return reply(if (host.receive(sent.handoff)) Response.Status.OK else Response.Status.CONFLICT)
        }
        val ask = NearbyJson.decodeFromString(AskDto.serializer(), plain)
        if (ask.session != session) return reply(Response.Status.FORBIDDEN)
        return when (path) {
            "/waiting" -> host.waiting()?.let { sealed(HandoffDto.serializer(), it, key) } ?: reply(Response.Status.NOT_FOUND)
            "/taken" -> {
                host.waitingTaken()
                reply(Response.Status.OK)
            }
            else -> reply(Response.Status.NOT_FOUND)
        }
    }

    private fun <T> sealed(serializer: KSerializer<T>, value: T, key: ByteArray): Response =
        reply(Response.Status.OK, HomeKeys.encrypt(NearbyJson.encodeToString(serializer, value), key).base64())

    private fun reply(status: Response.Status, text: String = ""): Response =
        newFixedLengthResponse(status, MIME_PLAINTEXT, text).apply { addHeader("Cache-Control", "no-store") }

    private companion object {
        const val MAX_BODY = 512L * 1024
        const val SEEN_CHARS = 16
    }
}

/**
 * La dirección IPv4 de una tele encontrada, que es por la que atiende: de las que da Android ([found]) o, si solo da IPv6,
 * la que dice ella misma ([said]), siempre que sea de una red de casa. Null si no hay ninguna que sirva.
 */
internal fun homeAddress(found: List<InetAddress>, said: String?): String? =
    found.firstOrNull { it is Inet4Address }?.hostAddress
        ?: said?.takeIf { IPV4.matches(it) }?.takeIf { text ->
            val parts = text.split('.').map { it.toInt() }
            parts.all { it <= 255 } && InetAddress.getByAddress(ByteArray(4) { parts[it].toByte() }).isSiteLocalAddress
        }

private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

/** Una tele encontrada en la red, para hablar con ella. */
internal class NearbyPeer(val host: String, val port: Int) {
    /** La clave con la que respondió y su sesión, desde el primer saludo. */
    private var key: ByteArray? = null
    private var session: String = ""

    sealed interface Hello {
        data class Known(val name: String, val state: String, val waiting: Boolean) : Hello

        /** Es una Bambi, pero con otras claves. */
        data object Stranger : Hello
        data object Gone : Hello
    }

    fun hello(keys: HomeKeys): Hello {
        var answered = false
        for (candidate in keys.keys) {
            val nonce = randomId()
            val (code, body) = post("/hello", AskDto.serializer(), AskDto(nonce), candidate) ?: return Hello.Gone
            answered = true
            if (code != 200) continue
            val hello = body?.let { read(HelloDto.serializer(), it, candidate) }?.takeIf { it.nonce == nonce } ?: continue
            key = candidate
            session = hello.session
            return Hello.Known(hello.name, hello.state, hello.waiting)
        }
        return if (answered || keys.keys.isEmpty()) Hello.Stranger else Hello.Gone
    }

    /** Código HTTP: 200 recibido, 409 ocupada; null si no contesta. */
    fun send(handoff: HandoffDto): Int? = key?.let { post("/send", SendDto.serializer(), SendDto(session, handoff), it)?.first }

    fun waiting(): HandoffDto? {
        val key = key ?: return null
        val (code, body) = post("/waiting", AskDto.serializer(), AskDto(randomId(), session), key) ?: return null
        return if (code == 200 && body != null) read(HandoffDto.serializer(), body, key) else null
    }

    fun taken() {
        key?.let { post("/taken", AskDto.serializer(), AskDto(randomId(), session), it) }
    }

    private fun <T> read(serializer: KSerializer<T>, body: String, key: ByteArray): T? = runCatching {
        body.trim().unbase64()?.let { HomeKeys.decrypt(it, key) }?.let { NearbyJson.decodeFromString(serializer, it) }
    }.getOrNull()

    private fun <T> post(path: String, serializer: KSerializer<T>, value: T, key: ByteArray): Pair<Int, String?>? {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL("http://$host:$port$path").openConnection() as HttpURLConnection
            connection.connectTimeout = CONNECT_MS
            connection.readTimeout = READ_MS
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            val body = HomeKeys.encrypt(NearbyJson.encodeToString(serializer, value), key).base64().toByteArray()
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            code to if (code == 200) connection.inputStream.bufferedReader().use { it.readText() } else null
        } catch (_: Exception) {
            // Sin red, sin respuesta o con una dirección que no se entiende: esa tele no está.
            null
        } finally {
            connection?.disconnect()
        }
    }

    private companion object {
        const val CONNECT_MS = 2_500
        const val READ_MS = 5_000
    }
}
