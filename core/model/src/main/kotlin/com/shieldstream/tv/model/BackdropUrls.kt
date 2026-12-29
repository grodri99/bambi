package com.shieldstream.tv.model

/**
 * Picks the TMDB size for full-screen backdrops. Catalog URLs are stored at w1280.
 */
object BackdropUrls {
    private const val STANDARD = "/w1280/"
    private const val LIGHTWEIGHT = "/w780/"
    private const val HIGH_RES = "/original/"
    private const val CARD = "/w500/"
    private const val SMALL_CARD = "/w300/"

    /** Lightweight UI wins over high resolution: it exists to reduce image work on weak boxes. */
    fun fullScreen(url: String?, lightweight: Boolean, highRes: Boolean): String? = when {
        url == null -> null
        lightweight -> url.replace(STANDARD, LIGHTWEIGHT)
        highRes -> url.replace(STANDARD, HIGH_RES)
        else -> url
    }

    /** Horizontal row cards: about 290 px wide on a 1080p interface. */
    fun card(url: String?, lightweight: Boolean): String? =
        url?.replace(STANDARD, if (lightweight) SMALL_CARD else CARD)

    /** The smallest version, only to read its colors. */
    fun tiny(url: String?): String? = url?.replace(STANDARD, SMALL_CARD)
}
