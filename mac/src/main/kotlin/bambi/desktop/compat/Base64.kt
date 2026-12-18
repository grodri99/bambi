package android.util

import java.util.Base64 as J

object Base64 {
    const val DEFAULT = 0
    const val NO_PADDING = 1
    const val NO_WRAP = 2
    const val CRLF = 4
    const val URL_SAFE = 8

    fun encodeToString(input: ByteArray, flags: Int): String {
        var enc = if (flags and URL_SAFE != 0) J.getUrlEncoder() else J.getEncoder()
        if (flags and NO_PADDING != 0) enc = enc.withoutPadding()
        val s = enc.encodeToString(input)
        if (flags and NO_WRAP != 0) return s
        // Android parte en líneas de 76 y termina con salto de línea.
        val nl = if (flags and CRLF != 0) "\r\n" else "\n"
        return if (s.isEmpty()) s else s.chunked(76).joinToString(nl) + nl
    }

    fun decode(input: String, flags: Int): ByteArray {
        val clean = input.filter { !it.isWhitespace() }
        val dec = if (flags and URL_SAFE != 0) J.getUrlDecoder() else J.getDecoder()
        return dec.decode(clean)
    }
}
