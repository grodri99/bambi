package android.util

/** Lo justo de la de Android para el código compartido con la tele (NearbyLink.kt). */
internal object Base64 {
    const val NO_PADDING = 1
    const val NO_WRAP = 2
    const val URL_SAFE = 8

    fun encodeToString(input: ByteArray, flags: Int): String {
        val base = if (flags and URL_SAFE != 0) java.util.Base64.getUrlEncoder() else java.util.Base64.getEncoder()
        return (if (flags and NO_PADDING != 0) base.withoutPadding() else base).encodeToString(input)
    }

    fun decode(text: String, flags: Int): ByteArray =
        (if (flags and URL_SAFE != 0) java.util.Base64.getUrlDecoder() else java.util.Base64.getDecoder()).decode(text)
}
