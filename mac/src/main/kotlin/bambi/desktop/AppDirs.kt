package bambi.desktop

import java.io.File

/** Carpetas de datos y cachés; las pruebas y las capturas las cambian con -Dbambi.data y -Dbambi.cache. */
data class AppDirs(val data: File, val cache: File) {
    companion object {
        fun fromSystem(): AppDirs {
            val home = System.getProperty("user.home")
            return AppDirs(
                File(System.getProperty("bambi.data") ?: "$home/Library/Application Support/Bambi"),
                File(System.getProperty("bambi.cache") ?: "$home/Library/Caches/Bambi"),
            )
        }
    }
}
