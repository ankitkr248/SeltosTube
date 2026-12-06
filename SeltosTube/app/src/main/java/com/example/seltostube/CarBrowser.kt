package com.example.seltostube

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Shared between the phone screen and the car screen (same app process):
 * which page to show, which service is in use, and the web settings both screens use.
 */
object CarBrowser {
    /** The start page with one tile per service. */
    const val LAUNCHER = "seltostube:home"

    var webView: WebView? = null
    var pendingUrl: String = LAUNCHER

    /** Service of the last page shown; searches go there. */
    var lastService: Service = Service.YOUTUBE
        private set

    // ---- Opening things ----

    /**
     * Opens a link from a supported service, or searches the text on [service].
     * Returns false if the text was a link to an unsupported site.
     */
    fun open(textOrUrl: String, service: Service = lastService): Boolean {
        val text = textOrUrl.trim()
        if (text.isEmpty()) return false
        val link = Regex("https?://\\S+").find(text)?.value
        val url = if (link != null) normalize(link) ?: return false else service.searchUrl(text)
        go(url)
        return true
    }

    fun go(url: String) {
        pendingUrl = url
        Service.of(url)?.let { lastService = it }
        webView?.post { webView?.let { load(it, url) } }
    }

    /** Loads [url] in [web], switching between mobile and desktop site as the service needs. */
    fun load(web: WebView, url: String) {
        if (url == LAUNCHER) {
            web.loadDataWithBaseURL(null, launcherHtml(), "text/html", "utf-8", null)
        } else {
            applyUserAgent(web, url)
            web.loadUrl(url)
        }
    }

    /** Pages that may open: the services, plus Google / Amazon sign-in pages. */
    fun isAllowed(uri: Uri): Boolean {
        if (uri.scheme != "https" && uri.scheme != "http") return false
        val host = uri.host?.lowercase() ?: return false
        return Service.of(uri) != null ||
            Regex("^([a-z0-9-]+\\.)*(google|amazon)\\.[a-z.]+$").matches(host)
    }

    /** youtu.be/ID?t=30 → m.youtube.com/watch?v=ID&t=30. Null if not a supported link. */
    private fun normalize(link: String): String? {
        val uri = Uri.parse(link)
        if (!isAllowed(uri)) return null
        if (uri.host.equals("youtu.be", ignoreCase = true)) {
            val id = uri.pathSegments.firstOrNull() ?: return Service.YOUTUBE.home
            val t = uri.getQueryParameter("t")
            return "${Service.YOUTUBE.home}/watch?v=${Uri.encode(id)}" +
                (t?.let { "&t=${Uri.encode(it)}" } ?: "")
        }
        return link
    }

    // ---- Web settings shared by the car screen and the phone sign-in screen ----

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(web: WebView) {
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        // Stay signed in between drives; sign-ins on the phone carry over to the car.
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
    }

    /** Sets the desktop or mobile user agent for [url]. Returns true if it changed. */
    fun applyUserAgent(web: WebView, url: String): Boolean {
        val service = Service.of(url) ?: return false   // sign-in pages: keep current
        val wanted = if (service.desktopSite) desktopUserAgent(web) else null
        if (web.settings.userAgentString == (wanted ?: defaultUserAgent(web))) return false
        web.settings.userAgentString = wanted   // null = WebView default (mobile)
        return true
    }

    private fun defaultUserAgent(web: WebView) = WebSettings.getDefaultUserAgent(web.context)

    private fun desktopUserAgent(web: WebView): String {
        val chrome = Regex("Chrome/[\\d.]+").find(defaultUserAgent(web))?.value ?: "Chrome/131.0.0.0"
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) $chrome Safari/537.36"
    }

    /** Grants DRM (needed by Netflix, Prime Video, JioHotstar) to supported sites only. */
    fun handlePermission(request: PermissionRequest) {
        val drm = PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
        if (drm in request.resources && isAllowed(request.origin)) {
            request.grant(arrayOf(drm))
        } else {
            request.deny()
        }
    }

    /** Keeps the browser on supported sites and switches desktop/mobile site per service. */
    open class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            if (!isAllowed(request.url)) return true          // e.g. "Open app" links
            val url = request.url.toString()
            Service.of(url)?.let { lastService = it }
            if (applyUserAgent(view, url)) {                    // reload with the right site
                view.loadUrl(url)
                return true
            }
            return false
        }

        override fun onPageFinished(view: WebView, url: String?) {
            Service.of(url)?.let { lastService = it }
            CookieManager.getInstance().flush()
        }
    }

    // ---- Start page ----

    private fun launcherHtml(): String {
        val tiles = Service.entries.joinToString("") {
            """<a href="${it.home}" style="background:${it.color}">${it.label}</a>"""
        }
        return """
            <!DOCTYPE html><html><head>
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <style>
              html,body{margin:0;height:100%;background:#111;font-family:sans-serif}
              .grid{display:grid;grid-template-columns:1fr 1fr;gap:16px;
                    padding:16px;box-sizing:border-box;height:100%}
              a{display:flex;align-items:center;justify-content:center;border-radius:16px;
                color:#fff;text-decoration:none;font-size:7vmin;font-weight:bold}
            </style></head>
            <body><div class="grid">$tiles</div></body></html>
        """.trimIndent()
    }
}
