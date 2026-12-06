package com.example.seltostube

import android.net.Uri
import android.webkit.WebView

/** Shared link between the phone screen and the car screen (same app process). */
object CarBrowser {
    const val HOME = "https://m.youtube.com"

    var webView: WebView? = null
    var pendingUrl: String = HOME

    /**
     * Turns a search phrase or a YouTube link into a URL and opens it on the car screen.
     * Returns false if the text was a link to a site other than YouTube.
     */
    fun open(textOrUrl: String): Boolean {
        val text = textOrUrl.trim()
        if (text.isEmpty()) return false
        val link = Regex("https?://\\S+").find(text)?.value
        val url = if (link != null) {
            toYouTubeUrl(link) ?: return false
        } else {
            HOME + "/results?search_query=" + Uri.encode(text)
        }
        pendingUrl = url
        webView?.post { webView?.loadUrl(url) }
        return true
    }

    /** Pages the car screen may open: YouTube, plus Google sign-in and consent pages. */
    fun isAllowed(uri: Uri): Boolean {
        if (uri.scheme != "https" && uri.scheme != "http") return false
        val host = uri.host?.lowercase() ?: return false
        return host == "youtube.com" || host.endsWith(".youtube.com") ||
            host == "youtu.be" ||
            Regex("^([a-z0-9-]+\\.)*google\\.[a-z.]+$").matches(host)
    }

    /** youtu.be/ID?t=30 → m.youtube.com/watch?v=ID&t=30. Null if not a YouTube link. */
    private fun toYouTubeUrl(link: String): String? {
        val uri = Uri.parse(link)
        if (!isAllowed(uri)) return null
        if (uri.host.equals("youtu.be", ignoreCase = true)) {
            val id = uri.pathSegments.firstOrNull() ?: return HOME
            val t = uri.getQueryParameter("t")
            return "$HOME/watch?v=${Uri.encode(id)}" + (t?.let { "&t=${Uri.encode(it)}" } ?: "")
        }
        return link
    }
}
