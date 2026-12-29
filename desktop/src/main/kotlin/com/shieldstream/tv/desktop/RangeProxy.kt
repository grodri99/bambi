package com.shieldstream.tv.desktop

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

/**
 * Cuántas peticiones van para las miniaturas en el último minuto, entre todas. TorBox deja de contestar a esta conexión
 * (también a la película) si en medio minuto le llegan unas 300, así que nunca se pasa de un tercio de eso.
 */
internal class RequestBudget(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val times = ArrayDeque<Long>()
    private var quietUntil = Long.MIN_VALUE

    @Synchronized
    fun note() {
        times.addLast(now())
    }

    /** ¿Se puede sacar otra? Las del fondo dejan sitio a las de la barra. */
    @Synchronized
    fun allows(urgent: Boolean): Boolean {
        val time = now()
        while (times.isNotEmpty() && time - times.first() > 60_000) times.removeFirst()
        return time >= quietUntil && times.size < if (urgent) URGENT else BACKGROUND
    }

    /** El servidor no contesta o se queja: un rato sin pedirle nada. */
    @Synchronized
    fun rest(ms: Long) {
        quietUntil = maxOf(quietUntil, now() + ms)
    }

    companion object {
        const val URGENT = 100
        const val BACKGROUND = 40
    }
}

/**
 * Un vídeo de internet servido dentro del propio PC, para las miniaturas. ffmpeg abre una conexión nueva cada vez que salta
 * a otro punto y pide desde ahí hasta el final del archivo; aquí las conexiones se reutilizan y cada fotograma sale con una
 * sola petición, del tamaño que se ve que hace falta. La cabecera y el índice, que comparten todos, se bajan una vez.
 */
internal class RangeProxy private constructor(
    private val original: String,
    private val client: OkHttpClient,
    private val budget: RequestBudget,
) : AutoCloseable {
    /** Un trozo que se está bajando o ya está; lo que va llegando se puede leer. */
    private class Load(val from: Long, val size: Int) {
        val bytes = ByteArray(size)
        var done = 0
        var error: IOException? = null
    }

    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val workers = Executors.newCachedThreadPool { r -> Thread(r, "bambi-trozos").apply { isDaemon = true } }

    /** Con su propio cerrojo, los más nuevos al final. */
    private val loads = ArrayList<Load>()

    /** Lo que se ha leído de verdad en los últimos fotogramas. */
    private val used = ArrayDeque<Long>()
    private var total = 0L
    private var first = 0
    @Volatile private var resolved = original
    @Volatile private var closed = false

    val url: String get() = "http://127.0.0.1:${server.localPort}/v"

    private fun start() {
        workers.execute {
            while (!closed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                workers.execute { socket.use { runCatching { serve(it) } } }
            }
        }
    }

    private fun serve(socket: Socket) {
        socket.tcpNoDelay = true
        // Con los de serie caben varios megas de camino, y se bajaría más de lo que mpv llega a leer.
        socket.sendBufferSize = 64 * 1024
        val input = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val head = input.readLine() ?: return
        var from = 0L
        while (true) {
            val line = input.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Range:", ignoreCase = true)) from = line.substringAfter("bytes=", "0").substringBefore('-').trim().toLongOrNull() ?: 0L
        }
        val out = socket.getOutputStream()
        if (from >= total) {
            out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$total\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        out.write(
            ("HTTP/1.1 206 Partial Content\r\nContent-Type: application/octet-stream\r\nAccept-Ranges: bytes\r\n" +
                "Content-Range: bytes $from-${total - 1}/$total\r\nContent-Length: ${total - from}\r\nConnection: close\r\n\r\n").toByteArray(),
        )
        if (head.startsWith("HEAD")) return
        var at = from
        try {
            while (at < total) {
                val load = loadFor(at)
                val offset = (at - load.from).toInt()
                val ready = synchronized(load) {
                    while (load.done <= offset && load.error == null && !closed) (load as Object).wait(1_000)
                    if (load.done <= offset) throw load.error ?: IOException("cerrado")
                    load.done
                }
                val n = minOf(ready - offset, 64 * 1024)
                out.write(load.bytes, offset, n)
                at += n
            }
            out.flush()
        } finally {
            // Solo cuentan los fotogramas, no la cabecera ni el índice del final.
            if (at > from && from > HEADER_BYTES && total - from > HEADER_BYTES) synchronized(loads) {
                used.addLast(at - from)
                if (used.size > 6) used.removeFirst()
            }
        }
    }

    /** El trozo que tiene (o va a tener) el byte [at]. */
    private fun loadFor(at: Long): Load = synchronized(loads) {
        if (closed) throw IOException("cerrado")
        loads.lastOrNull { at >= it.from && at < it.from + it.size }?.let { return it }
        // Lo que han necesitado los últimos, sin contar el que más (alguno se sale de lo normal).
        val learned = used.sortedDescending().getOrNull(1)?.plus(128 * 1024)
        val want = learned?.coerceIn(256L * 1024, 4L * 1024 * 1024) ?: first.toLong()
        val next = loads.filter { it.from > at }.minOfOrNull { it.from } ?: total
        val load = Load(at, minOf(want, next - at, total - at).toInt())
        loads += load
        while (loads.sumOf { it.size.toLong() } > CACHE_BYTES && loads.size > 1) loads.removeAt(0)
        workers.execute { fetch(load) }
        load
    }

    /** Lo baja entero aunque quien lo pidió se haya ido: así la conexión vale para el siguiente. */
    private fun fetch(load: Load) {
        val askedAt = System.nanoTime()
        try {
            get(load.from, load.from + load.size - 1).use { response ->
                if (response.code != 206) throw IOException("HTTP ${response.code}").also { budget.rest(SILENT_MS) }
                val source = checkNotNull(response.body).byteStream()
                val startedAt = System.nanoTime()
                while (load.done < load.size) {
                    val n = source.read(load.bytes, load.done, load.size - load.done)
                    if (n < 0) throw IOException("cortado")
                    synchronized(load) {
                        load.done += n
                        (load as Object).notifyAll()
                    }
                }
                trace { "${load.from / 1_000_000} MB, ${load.size / 1024} kB: empieza a los ${(startedAt - askedAt) / 1_000_000} ms, entero a los ${(System.nanoTime() - askedAt) / 1_000_000} ms" }
            }
        } catch (e: Exception) {
            if (!closed) {
                System.err.println("miniaturas, trozo: ${e::class.simpleName}")
                budget.rest(5_000)
            }
            synchronized(loads) { loads -= load }
            synchronized(load) {
                load.error = e as? IOException ?: IOException(e)
                (load as Object).notifyAll()
            }
        }
    }

    private fun get(from: Long, to: Long): okhttp3.Response {
        fun call(url: String): okhttp3.Response {
            budget.note()
            try {
                return client.newCall(Request.Builder().url(url).header("Range", "bytes=$from-$to").header("Accept-Encoding", "identity").build()).execute()
            } catch (e: IOException) {
                if (!closed) budget.rest(SILENT_MS)
                throw e
            }
        }
        val target = resolved
        val response = call(target)
        if (response.code == 206 || target == original) return response
        // El enlace directo ha caducado: se vuelve a pedir desde el principio.
        response.close()
        return call(original).also { resolved = it.request.url.toString() }
    }

    private fun open(): Boolean {
        get(0, 256L * 1024 - 1).use { response ->
            if (response.code != 206) return false
            total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: return false
            resolved = response.request.url.toString()
            val head = checkNotNull(response.body).bytes()
            loads += Load(0, head.size).also { head.copyInto(it.bytes); it.done = head.size }
            // Un fotograma clave ocupa más cuanto más pesa el vídeo; luego se ajusta a lo que se va leyendo.
            first = if (total > 12_000_000_000L) 2 * 1024 * 1024 else if (total > 3_000_000_000L) 1024 * 1024 else 512 * 1024
        }
        return total > 0
    }

    override fun close() {
        closed = true
        runCatching { server.close() }
        workers.shutdownNow()
        client.connectionPool.evictAll()
    }

    companion object {
        private const val CACHE_BYTES = 48L * 1024 * 1024
        private const val HEADER_BYTES = 8L * 1024 * 1024
        private const val SILENT_MS = 120_000L

        /** Null si ese servidor no deja pedir trozos sueltos; si no contesta, la excepción. */
        fun open(url: String, client: OkHttpClient, budget: RequestBudget): RangeProxy? {
            val proxy = RangeProxy(url, client, budget)
            var ok = false
            try {
                ok = proxy.open()
            } finally {
                if (!ok) proxy.close()
            }
            if (!ok) return null
            proxy.start()
            return proxy
        }

        /** Solo en el recorrido de prueba. */
        private inline fun trace(text: () -> String) {
            if (System.getProperty("bambi.tour") != null) System.err.println("trozo: " + text())
        }
    }
}
