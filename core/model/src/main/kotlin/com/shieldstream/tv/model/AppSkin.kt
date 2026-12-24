package com.shieldstream.tv.model

/** Tema visual de toda la app (colores de fondo, esquinas y bordes). El acento sigue siendo el de cada perfil. */
enum class AppSkin {
    /** El de siempre. */
    BAMBI,

    /** Negro puro y paneles grises neutros, para teles OLED. */
    OLED,

    /** Tarjetas con borde de cristal, botones de píldora, esquinas más redondas y menú flotante. */
    GLASS,
    ;

    companion object {
        fun fromName(name: String?): AppSkin = entries.firstOrNull { it.name == name } ?: BAMBI
    }
}
