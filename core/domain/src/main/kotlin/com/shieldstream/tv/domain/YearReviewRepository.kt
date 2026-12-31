package com.shieldstream.tv.domain

import com.shieldstream.tv.model.YearReview

interface YearReviewRepository {
    /** El resumen de [year] del perfil abierto; null si no se vio casi nada. */
    suspend fun load(year: Int): YearReview?
}

/** Deja una imagen un rato en la red de casa para llevársela con el móvil. */
interface ImageShare {
    /** Dirección para el QR; null si no hay red. */
    fun share(png: ByteArray, fileName: String): String?

    fun stop()
}
