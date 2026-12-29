package com.shieldstream.tv.settings.remote

import android.app.Instrumentation
import android.content.Context
import android.util.Base64
import android.util.Log
import android.view.KeyEvent
import com.shieldstream.tv.domain.RemoteBridge
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.settings.phoneconfig.localIpv4Address
import dagger.hilt.android.qualifiers.ApplicationContext
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.Response
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

/** Teclas que el móvil puede mandar; nada fuera de esta lista. */
internal enum class RemoteKey(val code: Int) {
    UP(KeyEvent.KEYCODE_DPAD_UP),
    DOWN(KeyEvent.KEYCODE_DPAD_DOWN),
    LEFT(KeyEvent.KEYCODE_DPAD_LEFT),
    RIGHT(KeyEvent.KEYCODE_DPAD_RIGHT),
    OK(KeyEvent.KEYCODE_DPAD_CENTER),
    BACK(KeyEvent.KEYCODE_BACK),
    PLAY(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
    REWIND(KeyEvent.KEYCODE_MEDIA_REWIND),
    FORWARD(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD),
    MENU(KeyEvent.KEYCODE_MENU),
    ;

    companion object {
        fun of(name: String?): RemoteKey? = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}

/**
 * El móvil como mando: una página servida en la red de casa que manda teclas y búsquedas. Solo se arranca al abrir su
 * pantalla en Ajustes, y sin el código del QR no acepta nada. Las teclas solo llegan a las ventanas de Bambi (Android
 * no deja a una app pulsar en otras).
 */
@Singleton
class PhoneRemoteServer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val bridge: RemoteBridge,
) {
    private val keys = Executors.newSingleThreadExecutor()
    private val instrumentation = Instrumentation()
    private var server: Server? = null
    private val _url = MutableStateFlow<String?>(null)

    /** Dirección con el código, para el QR; null = apagado. */
    val url: StateFlow<String?> = _url.asStateFlow()

    @Synchronized
    fun start(): String {
        _url.value?.let { return it }
        val address = localIpv4Address() ?: throw IOException("Sin red local")
        val token = Base64.encodeToString(ByteArray(24).also(SecureRandom()::nextBytes), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val asset = if (Lang.isEnglish) "phone_remote_en.html" else "phone_remote_es.html"
        val html = context.assets.open(asset).bufferedReader().use { it.readText() }
        val started = Server(address, html, token)
        started.start(5_000)
        server = started
        return "http://$address:${started.listeningPort}/#$token".also { _url.value = it }
    }

    @Synchronized
    fun stop() {
        server?.stop()
        server = null
        _url.value = null
    }

    private fun press(key: RemoteKey) {
        keys.execute {
            // Con otra app delante Android lo rechaza: se ignora.
            runCatching { instrumentation.sendKeyDownUpSync(key.code) }.onFailure { Log.i("PhoneRemote", "Tecla ignorada: ${it.javaClass.simpleName}") }
        }
    }

    private inner class Server(address: String, private val html: String, private val token: String) : NanoHTTPD(address, 0) {
        override fun serve(session: IHTTPSession): Response {
            if (session.method == Method.GET && session.uri == "/") return reply(Response.Status.OK, "text/html; charset=utf-8", html)
            if (session.method != Method.POST) return reply(Response.Status.NOT_FOUND, "text/plain", "")
            val supplied = session.headers["authorization"]?.removePrefix("Bearer ").orEmpty()
            if (!MessageDigest.isEqual(supplied.toByteArray(), token.toByteArray())) return reply(Response.Status.UNAUTHORIZED, "text/plain", "")
            val length = session.headers["content-length"]?.toLongOrNull() ?: 0L
            if (length > MAX_BODY) return reply(Response.Status.BAD_REQUEST, "text/plain", "")
            val body = HashMap<String, String>()
            val text = runCatching {
                session.parseBody(body)
                body["postData"].orEmpty()
            }.getOrDefault("").trim()
            return when (session.uri) {
                "/key" -> {
                    val key = RemoteKey.of(text) ?: return reply(Response.Status.BAD_REQUEST, "text/plain", "")
                    press(key)
                    reply(Response.Status.OK, "text/plain", "")
                }
                "/search" -> {
                    if (text.isNotEmpty()) bridge.search(text.take(MAX_QUERY))
                    reply(Response.Status.OK, "text/plain", "")
                }
                else -> reply(Response.Status.NOT_FOUND, "text/plain", "")
            }
        }

        private fun reply(status: Response.Status, mime: String, body: String): Response = newFixedLengthResponse(status, mime, body).apply {
            addHeader("Cache-Control", "no-store")
            addHeader("X-Content-Type-Options", "nosniff")
            addHeader("Referrer-Policy", "no-referrer")
            addHeader(
                "Content-Security-Policy",
                "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
            )
        }
    }

    private companion object {
        const val MAX_BODY = 2_048L
        const val MAX_QUERY = 100
    }
}
