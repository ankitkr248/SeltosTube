package com.example.seltostube

import android.annotation.SuppressLint
import android.app.Presentation
import android.graphics.Color
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/**
 * Car screen. Android Auto gives navigation apps a drawing surface; we put a
 * virtual display on it and show a WebView (YouTube) inside.
 *
 * Layout on the virtual display:
 *   root (FrameLayout)
 *     content (FrameLayout, padded to the area the car's buttons never cover)
 *       WebView
 *       YouTube fullscreen video view (only while fullscreen)
 *     driving overlay (covers everything while the car is moving)
 */
class PlayerScreen(carContext: CarContext) : Screen(carContext) {

    private val mainHandler = Handler(Looper.getMainLooper())

    private var virtualDisplay: VirtualDisplay? = null
    private var displaySize: Triple<Int, Int, Int>? = null   // width, height, dpi
    private var presentation: Presentation? = null
    private var root: FrameLayout? = null
    private var content: FrameLayout? = null
    private var overlay: TextView? = null
    private var fullscreenView: View? = null
    private var stableArea: Rect? = null

    private var isPlaying = false

    private val speedWatcher = SpeedWatcher(carContext) { moving -> onMovingChanged(moving) }

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(container: SurfaceContainer) {
            val surface = container.surface ?: return
            val size = Triple(container.width, container.height, container.dpi)
            val vd = virtualDisplay
            if (vd != null && size == displaySize) {
                // Same screen size (e.g. car screen came back): reuse the page, keep playing.
                vd.surface = surface
                return
            }
            // New or resized screen: a Presentation can't change size, so start fresh.
            release()
            val dm = carContext.getSystemService(DisplayManager::class.java)
            val newVd = dm.createVirtualDisplay(
                "SeltosTube", container.width, container.height, container.dpi, surface, 0
            )
            virtualDisplay = newVd
            displaySize = size
            buildPresentation(newVd)
        }

        override fun onSurfaceDestroyed(container: SurfaceContainer) {
            // Keep the page (and the audio) alive; just stop drawing.
            virtualDisplay?.surface = null
        }

        // Area the car's own buttons never cover: keep the page inside it.
        override fun onStableAreaChanged(stableArea: Rect) {
            this@PlayerScreen.stableArea = Rect(stableArea)
            applyPadding()
        }

        // Tap on the car touchscreen → tap inside the web page
        override fun onClick(x: Float, y: Float) = tap(x, y)

        // Swipe on the car touchscreen → scroll the page
        override fun onScroll(distanceX: Float, distanceY: Float) {
            if (speedWatcher.isMoving || fullscreenView != null) return
            CarBrowser.webView?.scrollBy(distanceX.toInt(), distanceY.toInt())
        }
    }

    init {
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) = speedWatcher.start()
            override fun onDestroy(owner: LifecycleOwner) {
                speedWatcher.stop()
                release()
            }
        })
    }

    private fun buildPresentation(vd: VirtualDisplay) {
        val p = Presentation(carContext, vd.display)
        val ctx = p.context
        val web = createWebView(p)
        val contentFrame = FrameLayout(ctx).apply { addView(web, matchParent()) }
        val drivingOverlay = TextView(ctx).apply {
            text = "Video hidden while driving.\nAudio keeps playing.\n\nPark to watch."
            textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.BLACK)
            visibility = if (speedWatcher.isMoving) View.VISIBLE else View.GONE
        }
        val rootFrame = FrameLayout(ctx).apply {
            setBackgroundColor(Color.BLACK)
            addView(contentFrame, matchParent())
            addView(drivingOverlay, matchParent())
        }
        p.setContentView(rootFrame)
        p.show()

        presentation = p
        root = rootFrame
        content = contentFrame
        overlay = drivingOverlay
        CarBrowser.webView = web
        applyPadding()
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun createWebView(p: Presentation): WebView = WebView(p.context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false

        // Stay signed in to YouTube between drives (Premium = no ads).
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        // The page tells us when the video plays or pauses, so the button icon is right.
        addJavascriptInterface(PlayStateBridge(), "SeltosTube")

        webViewClient = object : WebViewClient() {
            // Only YouTube (and Google sign-in) may open; block "Open App" links etc.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                !CarBrowser.isAllowed(request.url)

            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript(PLAY_STATE_JS, null)
                CookieManager.getInstance().flush()
            }
        }
        webChromeClient = object : WebChromeClient() {
            // YouTube fullscreen button → fill the car screen
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                fullscreenView?.let { content?.removeView(it) }
                fullscreenView = view
                content?.addView(view, matchParent())
                applyPadding()
            }

            override fun onHideCustomView() {
                fullscreenView?.let { content?.removeView(it) }
                fullscreenView = null
                applyPadding()
            }
        }
        loadUrl(CarBrowser.pendingUrl)
    }

    /** Fullscreen video uses the whole screen; web pages stay clear of the car's buttons. */
    private fun applyPadding() {
        val frame = content ?: return
        val area = stableArea
        val (w, h, _) = displaySize ?: return
        if (area == null || fullscreenView != null || area.isEmpty) {
            frame.setPadding(0, 0, 0, 0)
        } else {
            frame.setPadding(
                area.left.coerceAtLeast(0), area.top.coerceAtLeast(0),
                (w - area.right).coerceAtLeast(0), (h - area.bottom).coerceAtLeast(0)
            )
        }
    }

    private fun tap(x: Float, y: Float) {
        if (speedWatcher.isMoving) return
        val target: View = root ?: return
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        up.source = InputDevice.SOURCE_TOUCHSCREEN
        target.dispatchTouchEvent(down)
        target.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    private fun onMovingChanged(moving: Boolean) {
        overlay?.visibility = if (moving) View.VISIBLE else View.GONE
        invalidate()
    }

    // ---- Playback buttons (work on the page's <video>) ----

    private fun togglePlay() = runOnVideo("if(v.paused)v.play();else v.pause();")

    private fun seek(seconds: Int) =
        runOnVideo("v.currentTime=Math.max(0,v.currentTime+($seconds));")

    private fun runOnVideo(js: String) {
        CarBrowser.webView?.evaluateJavascript(
            "(function(){var v=document.querySelector('video');if(!v)return;$js})()", null
        )
    }

    private inner class PlayStateBridge {
        @JavascriptInterface
        fun onPlayState(playing: Boolean) {
            mainHandler.post {
                if (playing != isPlaying) {
                    isPlaying = playing
                    invalidate()
                }
            }
        }
    }

    private fun release() {
        CarBrowser.webView?.let {
            CarBrowser.pendingUrl = it.url?.takeIf { url -> CarBrowser.isAllowed(Uri.parse(url)) }
                ?: CarBrowser.pendingUrl
            CookieManager.getInstance().flush()
            it.destroy()
        }
        CarBrowser.webView = null
        fullscreenView = null
        root = null
        content = null
        overlay = null
        presentation?.dismiss()
        presentation = null
        virtualDisplay?.release()
        virtualDisplay = null
        displaySize = null
        isPlaying = false
    }

    private fun icon(resId: Int) =
        CarIcon.Builder(IconCompat.createWithResource(carContext, resId)).build()

    override fun onGetTemplate(): Template {
        val buttons = ActionStrip.Builder()
            .addAction(
                Action.Builder().setTitle("Back").setOnClickListener {
                    CarBrowser.webView?.let { if (it.canGoBack()) it.goBack() }
                }.build()
            )
            .addAction(
                Action.Builder().setTitle("Home").setOnClickListener {
                    CarBrowser.open(CarBrowser.HOME)
                }.build()
            )
            .build()

        // Right side of the screen: pan (lets swipes reach the page) + playback controls.
        val mapButtons = ActionStrip.Builder()
            .addAction(Action.PAN)
            .addAction(
                Action.Builder().setIcon(icon(R.drawable.ic_rewind))
                    .setOnClickListener { seek(-10) }.build()
            )
            .addAction(
                Action.Builder()
                    .setIcon(icon(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play))
                    .setOnClickListener { togglePlay() }.build()
            )
            .addAction(
                Action.Builder().setIcon(icon(R.drawable.ic_forward))
                    .setOnClickListener { seek(10) }.build()
            )
            .build()

        return NavigationTemplate.Builder()
            .setActionStrip(buttons)
            .setMapActionStrip(mapButtons)
            .build()
    }

    private companion object {
        fun matchParent() = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )

        /** Media events don't bubble, so listen in the capture phase on the whole page. */
        const val PLAY_STATE_JS = """
            (function(){
              if (window.__seltosTube) return; window.__seltosTube = true;
              function on(){ SeltosTube.onPlayState(true); }
              function off(){ SeltosTube.onPlayState(false); }
              document.addEventListener('playing', on, true);
              document.addEventListener('pause', off, true);
              document.addEventListener('ended', off, true);
              var v = document.querySelector('video');
              if (v && !v.paused) on();
            })();
        """
    }
}
