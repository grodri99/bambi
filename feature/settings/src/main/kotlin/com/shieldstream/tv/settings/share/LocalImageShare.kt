package com.shieldstream.tv.settings.share

import android.util.Base64
import com.shieldstream.tv.domain.ImageShare
import com.shieldstream.tv.settings.phoneconfig.localIpv4Address
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

/** Sirve una sola imagen, en una dirección que nadie puede adivinar, mientras está su QR en la tele. */
@Singleton
class LocalImageShare @Inject constructor() : ImageShare {
    private var server: Server? = null

    @Synchronized
    override fun share(png: ByteArray, fileName: String): String? {
        stop()
        val address = localIpv4Address() ?: return null
        val token = Base64.encodeToString(ByteArray(15).also(SecureRandom()::nextBytes), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val path = "/$token/$fileName"
        val started = Server(address, path, png).apply { start(SOCKET_TIMEOUT_MS) }
        server = started
        return "http://$address:${started.listeningPort}$path"
    }

    @Synchronized
    override fun stop() {
        server?.stop()
        server = null
    }

    private class Server(address: String, private val path: String, private val png: ByteArray) : NanoHTTPD(address, 0) {
        override fun serve(session: IHTTPSession): Response {
            if (session.method != Method.GET || session.uri != path) {
                return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "")
            }
            return newFixedLengthResponse(Response.Status.OK, "image/png", ByteArrayInputStream(png), png.size.toLong())
                .apply { addHeader("Cache-Control", "no-store") }
        }
    }

    private companion object {
        const val SOCKET_TIMEOUT_MS = 5_000
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ImageShareModule {
    @Binds
    abstract fun bindImageShare(impl: LocalImageShare): ImageShare
}
