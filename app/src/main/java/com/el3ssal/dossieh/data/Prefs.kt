package com.el3ssal.dossieh.data

import android.content.Context
import com.el3ssal.dossieh.ui.theme.DossiehThemeMode

/** Small settings store. Language and theme follow the system by default
 *  (Ahmed, 21 Dec 2026); Arabic/English and light/dark/AMOLED are choices
 *  in settings. */
class Prefs(context: Context) {
    private val prefs = context.getSharedPreferences("dossieh", Context.MODE_PRIVATE)

    /** Null = follow the system language. */
    var language: String?
        get() = prefs.getString(KEY_LANGUAGE, null)
        set(value) = prefs.edit().apply {
            if (value == null) remove(KEY_LANGUAGE) else putString(KEY_LANGUAGE, value)
        }.apply()

    /** Null = follow the system. */
    var themeMode: DossiehThemeMode?
        get() = prefs.getString(KEY_THEME, null)?.let {
            runCatching { DossiehThemeMode.valueOf(it) }.getOrNull()
        }
        set(value) = prefs.edit().apply {
            if (value == null) remove(KEY_THEME) else putString(KEY_THEME, value.name)
        }.apply()

    /**
     * Last known category counts/sizes, shown instantly on open while the
     * index refreshes behind them — the home screen never waits on a query.
     */
    fun cachedStats(category: Category): CategoryStats? {
        val raw = prefs.getString("stats_${category.name}", null) ?: return null
        val parts = raw.split(":")
        if (parts.size != 2) return null
        val count = parts[0].toLongOrNull() ?: return null
        val size = parts[1].toLongOrNull() ?: return null
        return CategoryStats(count, size)
    }

    fun cacheStats(category: Category, stats: CategoryStats) {
        prefs.edit()
            .putString("stats_${category.name}", "${stats.count}:${stats.sizeBytes}")
            .apply()
    }

    private companion object {
        const val KEY_LANGUAGE = "language"
        const val KEY_THEME = "theme"
    }
}
