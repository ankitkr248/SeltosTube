package com.example.seltostube

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Shared by the car screen, the media service (steering wheel, "Hey Google") and the
 * phone screen (same app process): which page to show, playback controls, now playing,
 * and the web settings every browser in the app uses.
 */
@SuppressLint("StaticFieldLeak")   // only the application context and the car-screen WebView
object CarBrowser {
    /** The start page with one tile per service. */
    const val LAUNCHER = "seltostube:home"

    var webView: WebView? = null
    var pendingUrl: String = LAUNCHER

    /** Service of the last page shown; searches go there. */
    var lastService: Service = Service.YOUTUBE
        private set

    /** Set by "play X" requests: start the first search result (YouTube) automatically. */
    var autoplay = false

    /**
     * Lets the car screen rebuild its page before loading [url] (used to switch day/night).
     * Returns true if it took care of loading.
     */
    var beforeGo: ((String) -> Boolean)? = null

    private var appContext: Context? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    // ---- Now playing (car buttons, media session) ----

    var isPlaying = false
        private set
    var nowPlayingTitle = ""
        private set
    private val listeners = mutableSetOf<() -> Unit>()

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    fun setPlaying(playing: Boolean, title: String? = null) {
        val newTitle = title?.let(::cleanTitle)?.takeIf { it.isNotBlank() } ?: nowPlayingTitle
        if (playing == isPlaying && newTitle == nowPlayingTitle) return
        isPlaying = playing
        nowPlayingTitle = newTitle
        notifyChanged()
    }

    /** Tells the car screen and the media service that something changed. */
    fun notifyChanged() = listeners.toList().forEach { it() }

    private fun cleanTitle(t: String) =
        t.replace(Regex("\\s*[-|]\\s*(YouTube|Netflix|Prime Video|JioHotstar|Hotstar)\\s*$"), "")
            .trim()

    /** Called from the page's JavaScript (see [PLAY_STATE_JS]). */
    object JsBridge {
        @JavascriptInterface
        fun onPlayState(playing: Boolean, url: String?, title: String?) {
            mainHandler.post {
                setPlaying(playing, title)
                val ctx = appContext
                if (playing && ctx != null && url != null) {
                    History.addWatched(ctx, url, cleanTitle(title ?: "").ifBlank { lastService.label })
                }
            }
        }
    }

    // ---- Opening things ----

    /**
     * Opens a link from a supported service, or searches the text on [service].
     * Returns false if the text was a link to an unsupported site.
     */
    fun open(textOrUrl: String, service: Service = lastService, autoplay: Boolean = false): Boolean {
        val text = textOrUrl.trim()
        if (text.isEmpty()) return false
        val link = Regex("https?://\\S+").find(text)?.value
        val url = if (link != null) normalize(link) ?: return false else service.searchUrl(text)
        this.autoplay = autoplay && link == null
        go(url)
        return true
    }

    fun go(url: String) {
        pendingUrl = url
        Service.of(url)?.let { lastService = it }
        webView?.post {
            val web = webView ?: return@post
            if (beforeGo?.invoke(url) != true) load(web, url)
        }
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

    // ---- Playback controls (car buttons, steering wheel, voice) ----

    fun play() = runOnVideo("v.play();")
    fun pause() = runOnVideo("v.pause();")
    fun togglePlay() = runOnVideo("if(v.paused)v.play();else v.pause();")

    /**
     * YouTube: move the video directly. Netflix, Prime Video and JioHotstar break if the
     * video position is changed behind their back, so press the arrow keys instead
     * (their players skip 10 s per press).
     */
    fun seek(seconds: Int) {
        val web = webView ?: return
        if (Service.of(web.url) == Service.YOUTUBE) {
            runOnVideo("v.currentTime=Math.max(0,v.currentTime+($seconds));")
        } else {
            val key = if (seconds < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            web.requestFocus()
            web.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            web.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
    }

    /** Runs [js] with `v` = the biggest video on the page (skips small trailer previews). */
    private fun runOnVideo(js: String) {
        webView?.evaluateJavascript(
            "(function(){var v=[].slice.call(document.querySelectorAll('video'))" +
                ".sort(function(a,b){return b.clientWidth*b.clientHeight-a.clientWidth*a.clientHeight})[0];" +
                "if(!v)return;$js})()", null
        )
    }

    /** Called when a car-screen page finishes loading. */
    fun onCarPageFinished(web: WebView, url: String?) {
        web.evaluateJavascript(PLAY_STATE_JS, null)
        if (!autoplay) return
        val uri = url?.let { Uri.parse(it) }
        when {
            Service.of(uri) != Service.YOUTUBE -> autoplay = false
            uri?.path?.startsWith("/results") == true -> web.evaluateJavascript(OPEN_FIRST_RESULT_JS, null)
            Service.watchKey(url) != null -> { autoplay = false; web.evaluateJavascript(START_VIDEO_JS, null) }
            else -> autoplay = false
        }
    }

    // ---- Web settings shared by the car screen and the phone sign-in screen ----

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(web: WebView) {
        appContext = web.context.applicationContext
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

    // ---- Page scripts ----

    /** Media events don't bubble, so listen in the capture phase on the whole page. */
    private const val PLAY_STATE_JS = """
        (function(){
          if (window.__seltosTube) return; window.__seltosTube = true;
          function report(p){ SeltosTube.onPlayState(p, location.href, document.title); }
          document.addEventListener('playing', function(){ report(true); }, true);
          document.addEventListener('pause', function(){ report(false); }, true);
          document.addEventListener('ended', function(){ report(false); }, true);
          var vs = document.querySelectorAll('video');
          for (var i = 0; i < vs.length; i++) if (!vs[i].paused) report(true);
        })();
    """

    /** YouTube search results: open the first video (results load a moment after the page). */
    private const val OPEN_FIRST_RESULT_JS = """
        (function(){
          var n = 0, t = setInterval(function(){
            var a = document.querySelector('a[href*="/watch?v="]');
            if (a) { clearInterval(t); location.href = a.href; }
            else if (++n > 40) clearInterval(t);
          }, 250);
        })();
    """

    /** YouTube watch page: start the video once it appears. */
    private const val START_VIDEO_JS = """
        (function(){
          var n = 0, t = setInterval(function(){
            var v = document.querySelector('video');
            if (v) { clearInterval(t); v.play(); }
            else if (++n > 40) clearInterval(t);
          }, 250);
        })();
    """

    // ---- Start page ----

    private fun launcherHtml(): String {
        val tiles = Service.entries.joinToString("") {
            """<a href="${it.home}" style="background:${it.color}">${it.label}</a>"""
        }
        return """
            <!DOCTYPE html><html><head>
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <meta name="color-scheme" content="light dark">
            <style>
              html,body{margin:0;height:100%;background:#eee;font-family:sans-serif}
              @media (prefers-color-scheme: dark){html,body{background:#111}}
              .grid{display:grid;grid-template-columns:1fr 1fr;gap:16px;
                    padding:16px;box-sizing:border-box;height:100%}
              a{display:flex;align-items:center;justify-content:center;border-radius:16px;
                color:#fff;text-decoration:none;font-size:7vmin;font-weight:bold}
            </style></head>
            <body><div class="grid">$tiles</div></body></html>
        """.trimIndent()
    }
}
