package com.example.seltostube

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Recent searches and "Continue watching", stored on the phone. Newest first. */
object History {
    data class Watched(val url: String, val title: String)

    private const val PREFS = "recent"
    private const val SEARCHES = "searches"
    private const val WATCHED = "watched"
    private const val MAX = 8
    private const val SEP = "\n"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---- Searches ----

    fun searches(ctx: Context): List<String> =
        prefs(ctx).getString(SEARCHES, "")!!.split(SEP).filter { it.isNotBlank() }

    fun addSearch(ctx: Context, search: String) {
        val oneLine = search.replace(SEP, " ").trim()
        if (oneLine.isEmpty()) return
        val items = (listOf(oneLine) + searches(ctx).filterNot { it.equals(oneLine, true) })
            .take(MAX)
        prefs(ctx).edit().putString(SEARCHES, items.joinToString(SEP)).apply()
    }

    fun clearSearches(ctx: Context) {
        prefs(ctx).edit().remove(SEARCHES).apply()
    }

    // ---- Continue watching ----

    fun watched(ctx: Context): List<Watched> {
        val json = JSONArray(prefs(ctx).getString(WATCHED, "[]"))
        return (0 until json.length()).map {
            val o = json.getJSONObject(it)
            Watched(o.getString("url"), o.getString("title"))
        }
    }

    fun addWatched(ctx: Context, url: String, title: String) {
        val key = Service.watchKey(url) ?: return
        val items = (listOf(Watched(url, title)) +
            watched(ctx).filterNot { Service.watchKey(it.url) == key }).take(MAX)
        val json = JSONArray()
        items.forEach { json.put(JSONObject().put("url", it.url).put("title", it.title)) }
        prefs(ctx).edit().putString(WATCHED, json.toString()).apply()
    }
}
