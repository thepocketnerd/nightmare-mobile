package com.abrah.nightmare.vlm

import android.content.Context
import com.abrah.nightmare.rinchat.RinBackend
import com.abrah.nightmare.rinchat.RinModelEntry

/**
 * ⭐ What the Enhance window keeps (the user, 2026-12-21 and 2026-12-27, `docs/FLORENCE.md` §7): the person's own instructions
 * per model family, and which of the phone's prompt models writes. A plain tap on the sparkle uses both.
 */
internal object EnhanceSettings {
    private const val PREFS = "vlm"
    private const val RINCHAT_PREFS = "rinchat_prefs"
    private const val TEXT = "enhance_text:"
    private const val MODEL = "enhance_model"
    private const val DESCRIBE_MODEL = "describe_model"
    private const val LITERT_BACKEND = "litert_backend"
    private const val LITERT_PREFIX = "LITERT:"
    private const val GGUF_PREF = "GGUF"

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The person's own instructions for [family], or null while the built-in ones stand. */
    fun own(ctx: Context, family: PromptEnhance.Instructions): String? = prefs(ctx).getString(TEXT + family.name.lowercase(), null)

    /** ⚠ An empty text or the built-in one is not kept, so a later version's better built-in one reaches whoever changed nothing. */
    fun setOwn(ctx: Context, family: PromptEnhance.Instructions, text: String) {
        val key = TEXT + family.name.lowercase()
        val keep = text.isNotBlank() && text.trim() != PromptEnhance.builtIn(family)
        prefs(ctx).edit().apply { if (keep) putString(key, text) else remove(key) }.apply()
    }

    /** The GGUF model picked in the window, or null when LiteRT-LM is picked or the app's own order stands ([PromptSources.pick]). */
    fun model(ctx: Context): PromptSources.Kind? {
        val raw = prefs(ctx).getString(MODEL, null) ?: return null
        if (raw.startsWith(LITERT_PREFIX)) return null
        return PromptSources.kindNamed(raw)
    }

    fun setModel(ctx: Context, kind: PromptSources.Kind) = prefs(ctx).edit().putString(MODEL, kind.name).apply()

    fun liteRtModelKey(ctx: Context): String? {
        val raw = prefs(ctx).getString(MODEL, null) ?: return null
        return if (raw.startsWith(LITERT_PREFIX)) raw.removePrefix(LITERT_PREFIX) else null
    }

    fun setLiteRtModel(ctx: Context, entry: RinModelEntry) {
        prefs(ctx).edit().putString(MODEL, LITERT_PREFIX + (entry.playablePath ?: entry.id)).apply()
    }

    fun describeLiteRtKey(ctx: Context): String? {
        val raw = prefs(ctx).getString(DESCRIBE_MODEL, null) ?: return null
        return if (raw.startsWith(LITERT_PREFIX)) raw.removePrefix(LITERT_PREFIX) else null
    }

    fun describePrefersGguf(ctx: Context): Boolean = prefs(ctx).getString(DESCRIBE_MODEL, null) == GGUF_PREF

    fun describeExplicit(ctx: Context): Boolean = prefs(ctx).getString(DESCRIBE_MODEL, null) != null

    fun setDescribeGguf(ctx: Context) = prefs(ctx).edit().putString(DESCRIBE_MODEL, GGUF_PREF).apply()

    fun setDescribeLiteRtModel(ctx: Context, entry: RinModelEntry) {
        prefs(ctx).edit().putString(DESCRIBE_MODEL, LITERT_PREFIX + (entry.playablePath ?: entry.id)).apply()
    }

    fun liteRtBackend(ctx: Context): RinBackend {
        val saved = prefs(ctx).getString(LITERT_BACKEND, null)
            ?: ctx.applicationContext.getSharedPreferences(RINCHAT_PREFS, Context.MODE_PRIVATE).getString("backend", null)
        return saved?.let { name -> RinBackend.entries.firstOrNull { it.name == name } } ?: RinBackend.CPU
    }

    fun setLiteRtBackend(ctx: Context, backend: RinBackend) {
        prefs(ctx).edit().putString(LITERT_BACKEND, backend.name).apply()
    }
}

