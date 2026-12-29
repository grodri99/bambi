package com.shieldstream.tv.home

import android.content.Context
import com.shieldstream.tv.domain.ProfileRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/** Últimas búsquedas de cada perfil (solo las que acabaron abriendo algo). */
class SearchHistory @Inject constructor(
    @ApplicationContext context: Context,
    profiles: ProfileRepository,
) {
    private val prefs = context.getSharedPreferences("search_history", Context.MODE_PRIVATE)
    private val key = "recent_${profiles.active.value.id}"
    private val _recent = MutableStateFlow(prefs.getString(key, null).orEmpty().split('\n').filter { it.isNotBlank() })
    val recent: StateFlow<List<String>> = _recent.asStateFlow()

    fun add(query: String) {
        _recent.value = merged(_recent.value, query)
        prefs.edit().putString(key, _recent.value.joinToString("\n")).apply()
    }

    companion object {
        private const val MAX = 8

        fun merged(recent: List<String>, query: String): List<String> {
            val clean = query.replace('\n', ' ').trim()
            if (clean.length < 2) return recent
            return (listOf(clean) + recent.filterNot { it.equals(clean, ignoreCase = true) }).take(MAX)
        }
    }
}
