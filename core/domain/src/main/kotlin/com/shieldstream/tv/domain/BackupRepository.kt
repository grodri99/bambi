package com.shieldstream.tv.domain

/** Copia de la configuración para llevarla a otro dispositivo, y limpieza de cachés. */
interface BackupRepository {
    /** Configuración entera cifrada con [code]. */
    fun exportSealed(code: String): ByteArray

    /** Sustituye la configuración por la de [data] (cifrada con [code]). Falla si el código no es el bueno. */
    fun importSealed(data: ByteArray, code: String)

    /** Borra cachés (imágenes, subtítulos, Inicio guardado, actualizaciones descargadas). Devuelve los bytes liberados. */
    fun clearCaches(): Long

    /** Lo que ocupan ahora esas cachés. */
    fun cacheSize(): Long
}
