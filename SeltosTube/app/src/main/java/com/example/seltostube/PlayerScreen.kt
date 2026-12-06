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
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.CarToast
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
 * virtual display on it and show a WebView (YouTube, Netflix, ...) inside.
 *
 * Layout on the virtual display:
 *   root (FrameLayout)
 *     content (FrameLayout, padded to the area the car's buttons never cover)
 *       WebView
 *       fullscreen video view (only while fullscreen)
 *     driving overlay (covers everything while moving, until "Allow video" is tapped)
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

    /** "Allow video" was tapped: video may play while moving until Android Auto disconnects. */
    private var videoAllowedWhileMoving = false

    private val speedWatcher = SpeedWatcher(carContext) { updateLock() }
    private val voiceSearch = VoiceSearch(carContext) { text ->
        CarToast.makeText(carContext, "Searching ${CarBrowser.lastService.label}: $text",
            CarToast.LENGTH_SHORT).show()
        CarBrowser.open(text)
    }

    /** Video hidden and page taps ignored. */
    private val isLocked get() = speedWatcher.isMoving && !videoAllowedWhileMoving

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
            if (isLocked || fullscreenView != null) return
            CarBrowser.webView?.scrollBy(distanceX.toInt(), distanceY.toInt())
        }
    }

    init {
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) = speedWatcher.start()
            override fun onDestroy(owner: LifecycleOwner) {
                speedWatcher.stop()
                voiceSearch.stop()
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
            text = "Video hidden while driving.\nAudio keeps playing.\n\n" +
                "Passenger watching? Tap \"Allow video\" at the top."
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.BLACK)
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
        updateLock()
    }

    @SuppressLint("JavascriptInterface")
    private fun createWebView(p: Presentation): WebView = WebView(p.context).apply {
        CarBrowser.configure(this)

        // The page tells us when the video plays or pauses, so the button icon is right.
        addJavascriptInterface(PlayStateBridge(), "SeltosTube")

        webViewClient = object : CarBrowser.Client() {
            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                view.evaluateJavascript(PLAY_STATE_JS, null)
                invalidate()   // service may have changed
            }
        }
        webChromeClient = object : WebChromeClient() {
            // Netflix / Prime Video / JioHotstar need DRM permission to play.
            override fun onPermissionRequest(request: PermissionRequest) =
                CarBrowser.handlePermission(request)

            // Fullscreen button → fill the car screen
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
        CarBrowser.load(this, CarBrowser.pendingUrl)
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
        if (isLocked) return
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

    /** Shows or hides the driving overlay and refreshes the buttons. */
    private fun updateLock() {
        overlay?.visibility = if (isLocked) View.VISIBLE else View.GONE
        invalidate()
    }

    private fun setVideoAllowed(allowed: Boolean) {
        videoAllowedWhileMoving = allowed
        CarToast.makeText(
            carContext,
            if (allowed) "Video allowed until Android Auto disconnects" else "Video hidden while driving",
            CarToast.LENGTH_SHORT
        ).show()
        updateLock()
    }

    // ---- Playback buttons ----

    private fun togglePlay() = runOnVideo("if(v.paused)v.play();else v.pause();")

    /**
     * YouTube: move the video directly. Netflix, Prime Video and JioHotstar break if the
     * video position is changed behind their back, so press the arrow keys instead
     * (their players skip 10 s per press).
     */
    private fun seek(seconds: Int) {
        val web = CarBrowser.webView ?: return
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
        CarBrowser.webView?.evaluateJavascript(
            "(function(){var v=[].slice.call(document.querySelectorAll('video'))" +
                ".sort(function(a,b){return b.clientWidth*b.clientHeight-a.clientWidth*a.clientHeight})[0];" +
                "if(!v)return;$js})()", null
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
                // Start page with YouTube / Netflix / Prime Video / JioHotstar
                Action.Builder().setTitle("Apps").setOnClickListener {
                    CarBrowser.go(CarBrowser.LAUNCHER)
                }.build()
            )
            .addAction(
                Action.Builder().setIcon(icon(R.drawable.ic_mic))
                    .setOnClickListener {
                        runOnVideo("v.pause();")   // so the mic doesn't hear the video
                        voiceSearch.start()
                    }.build()
            )
        if (speedWatcher.isMoving) {
            buttons.addAction(
                if (videoAllowedWhileMoving) {
                    Action.Builder().setTitle("Hide video")
                        .setOnClickListener { setVideoAllowed(false) }.build()
                } else {
                    Action.Builder().setTitle("Allow video")
                        .setOnClickListener { setVideoAllowed(true) }.build()
                }
            )
        }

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
            .setActionStrip(buttons.build())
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
              var vs = document.querySelectorAll('video');
              for (var i = 0; i < vs.length; i++) if (!vs[i].paused) on();
            })();
        """
    }
}
