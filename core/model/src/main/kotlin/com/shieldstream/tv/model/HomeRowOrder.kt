package com.shieldstream.tv.model

/** Orden y visibilidad de las filas de Inicio elegidos por el perfil. */
object HomeRowOrder {
    /** Las filas que salen o no según lo que se haya visto (varias listas, «Porque viste…») cuentan como una. */
    fun group(rowId: String): String = when {
        rowId.startsWith("trakt_list_") -> "trakt_lists"
        rowId.startsWith("because_") -> "because"
        else -> rowId
    }

    /** [rows] en su orden de fábrica → sin las ocultas y en el orden elegido; las nuevas se quedan junto a su vecina. */
    fun <T> apply(rows: List<T>, order: List<String>, hidden: Set<String>, id: (T) -> String): List<T> {
        val visible = rows.filter { group(id(it)) !in hidden }
        if (order.isEmpty()) return visible
        val groups = arrange(visible.map { group(id(it)) }.distinct(), order)
        return visible.sortedBy { groups.indexOf(group(id(it))) }
    }

    fun arrange(defaults: List<String>, order: List<String>): List<String> {
        val result = order.filter { it in defaults }.distinct().toMutableList()
        defaults.forEachIndexed { index, name ->
            if (name in result) return@forEachIndexed
            val previous = defaults.subList(0, index).lastOrNull { it in result }
            result.add(if (previous == null) 0 else result.indexOf(previous) + 1, name)
        }
        return result
    }
}
