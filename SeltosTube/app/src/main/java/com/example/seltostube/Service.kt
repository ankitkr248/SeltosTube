package com.example.seltostube

import android.net.Uri

/**
 * Video services the car screen can show.
 *
 * [desktopSite]: the service's mobile website only says "get the app", so we ask for
 * the desktop website instead (desktop browser user agent).
 */
enum class Service(
    val label: String,
    val home: String,
    private val domains: List<String>,
    val desktopSite: Boolean,
    private val searchPrefix: String,
    val color: String,
) {
    YOUTUBE(
        "YouTube", "https://m.youtube.com", listOf("youtube.com", "youtu.be"), false,
        "https://m.youtube.com/results?search_query=", "#FF0000",
    ),
    NETFLIX(
        "Netflix", "https://www.netflix.com/browse", listOf("netflix.com"), true,
        "https://www.netflix.com/search?q=", "#E50914",
    ),
    PRIME_VIDEO(
        "Prime Video", "https://www.primevideo.com", listOf("primevideo.com"), true,
        "https://www.primevideo.com/search?phrase=", "#1A98FF",
    ),
    HOTSTAR(
        "JioHotstar", "https://www.hotstar.com/in", listOf("hotstar.com", "jiohotstar.com"), true,
        "https://www.hotstar.com/in/explore?search_query=", "#0F1E6B",
    );

    fun searchUrl(query: String) = searchPrefix + Uri.encode(query)

    fun owns(host: String) = domains.any { host == it || host.endsWith(".$it") }

    companion object {
        fun of(uri: Uri?): Service? {
            val host = uri?.host?.lowercase() ?: return null
            return entries.firstOrNull { it.owns(host) }
        }

        fun of(url: String?): Service? = url?.let { of(Uri.parse(it)) }
    }
}
