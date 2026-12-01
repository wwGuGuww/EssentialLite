package com.uygar.essentiallite

import android.content.Context

/**
 * Interface language: English or Turkish. Every visible string goes through [T], which picks the Turkish text
 * when Turkish is selected. Changing the language takes effect on screens opened (or recreated) afterwards.
 */
object Lang {
    private const val KEY = "lang"

    /** "en", "tr", or "" for the phone's language. */
    @Volatile private var choice: String? = null
    @Volatile var turkish: Boolean = false
        private set

    fun load(ctx: Context) {
        val c = ctx.getSharedPreferences("essentiallite_prefs", Context.MODE_PRIVATE).getString(KEY, "") ?: ""
        choice = c
        turkish = when (c) {
            "tr" -> true
            "en" -> false
            else -> java.util.Locale.getDefault().language == "tr"
        }
    }

    fun get(ctx: Context): String { if (choice == null) load(ctx); return choice ?: "" }

    fun set(ctx: Context, value: String) {
        ctx.getSharedPreferences("essentiallite_prefs", Context.MODE_PRIVATE).edit().putString(KEY, value).apply()
        load(ctx)
    }
}

/** Interface text: [en] in English, [tr] in Turkish. */
fun T(en: String, tr: String): String = if (Lang.turkish) tr else en
