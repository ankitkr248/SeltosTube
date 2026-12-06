package com.example.seltostube

import android.Manifest
import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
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
import androidx.core.content.ContextCompat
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

    private var virtualDisplay: VirtualDisplay? = null
    private var displaySize: Triple<Int, Int, Int>? = null   // width, height, dpi
    private var presentation: Presentation? = null
    private var root: FrameLayout? = null
    private var content: FrameLayout? = null
    private var overlay: TextView? = null
    private var fullscreenView: View? = null
    private var stableArea: Rect? = null

    /** Day/night look of the current page; changed pages follow the car's setting. */
    private var pageIsDark = false
    private var pageThemeOutdated = false

    /** "Allow video" was tapped: video may play while moving until Android Auto disconnects. */
    private var videoAllowedWhileMoving = false

    private val speedWatcher = SpeedWatcher(carContext) { updateLock() }
    private val voiceSearch = VoiceSearch(carContext) { text ->
        CarNotifier.show(carContext, "Voice search", "Searching ${CarBrowser.lastService.label}: $text")
        History.addSearch(carContext, text)
        CarBrowser.open(text)
    }
    private val onPlayerChanged: () -> Unit = { invalidate() }

    /** Video hidden and page taps ignored. */
    private val isLocked get() = speedWatcher.isMoving && !videoAllowedWhileMoving

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(container: SurfaceContainer) {
            val surface = container.surface ?: return
            val size = Triple(container.width, container.height, container.dpi)
            val vd = virtualDisplay
            if (vd != null) {
                // Car screen came back, or changed size (full screen ↔ split-screen dashboard):
                // keep the same page and video, just resize the display under it.
                if (size != displaySize) {
                    vd.resize(container.width, container.height, container.dpi)
                    displaySize = size
                    applyPadding()
                }
                vd.surface = surface
                return
            }
            val dm = carContext.getSystemService(DisplayManager::class.java)
            val newVd = dm.createVirtualDisplay(
                "SeltosTube", container.width, container.height, container.dpi, surface, 0
            )
            virtualDisplay = newVd
            displaySize = size
            buildPage(newVd)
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
            override fun onCreate(owner: LifecycleOwner) {
                CarBrowser.addListener(onPlayerChanged)
                CarBrowser.beforeGo = { url -> rebuildIfThemeOutdated(url) }
                requestPermissionsThen { speedWatcher.start() }
            }

            override fun onDestroy(owner: LifecycleOwner) {
                CarBrowser.removeListener(onPlayerChanged)
                CarBrowser.beforeGo = null
                speedWatcher.stop()
                voiceSearch.stop()
                release()
            }
        })
    }

    /** Car speed (driving lock) and notifications (car alerts), asked together on the phone. */
    private fun requestPermissionsThen(then: () -> Unit) {
        val wanted = buildList {
            add(SpeedWatcher.PERMISSION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.filter {
            ContextCompat.checkSelfPermission(carContext, it) != PackageManager.PERMISSION_GRANTED
        }
        if (wanted.isEmpty()) then()
        else carContext.requestPermissions(wanted) { _, _ -> then() }
    }

    // ---- Page ----

    /**
     * Android closes a Presentation when its display changes size. Ours lives on our own
     * virtual display, which we resize on purpose, so it ignores that and simply relays out.
     * (We close it ourselves with dismiss().)
     */
    private class CarPresentation(ctx: Context, display: Display) : Presentation(ctx, display) {
        override fun cancel() {}
    }

    private fun buildPage(vd: VirtualDisplay) {
        val p = CarPresentation(carContext, vd.display)
        // Safety net: if Android closes the page anyway, build it again (reloads the page).
        p.setOnDismissListener {
            if (presentation === p) {
                CarBrowser.webView?.url?.takeIf { CarBrowser.isAllowed(Uri.parse(it)) }
                    ?.let { CarBrowser.pendingUrl = it }
                releasePage()
                virtualDisplay?.let { buildPage(it) }
            }
        }
        // A dark theme makes sites that follow the system setting (YouTube) show dark.
        pageIsDark = carContext.isDarkMode
        pageThemeOutdated = false
        val ctx = ContextThemeWrapper(
            p.context,
            if (pageIsDark) android.R.style.Theme_Material_NoActionBar
            else android.R.style.Theme_Material_Light_NoActionBar
        )
        val web = createWebView(ctx)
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
        CarBrowser.notifyChanged()   // media service: video screen is open
    }

    @SuppressLint("JavascriptInterface")
    private fun createWebView(ctx: android.content.Context): WebView = WebView(ctx).apply {
        CarBrowser.configure(this)

        // The page tells us when the video plays or pauses (button icon, now playing, history).
        addJavascriptInterface(CarBrowser.JsBridge, "SeltosTube")

        webViewClient = object : CarBrowser.Client() {
            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                CarBrowser.onCarPageFinished(view, url)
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

    /** Called by the session when the car switches between day and night. */
    fun onDarkModeChanged() {
        val vd = virtualDisplay ?: return
        if (carContext.isDarkMode == pageIsDark) {
            pageThemeOutdated = false
            return
        }
        if (CarBrowser.isPlaying) {
            // Don't interrupt a video; switch when the next page opens.
            pageThemeOutdated = true
        } else {
            CarBrowser.webView?.url?.takeIf { CarBrowser.isAllowed(Uri.parse(it)) }
                ?.let { CarBrowser.pendingUrl = it }
            releasePage()
            buildPage(vd)
        }
    }

    /** Before opening a new page: if day/night changed during a video, switch now. */
    private fun rebuildIfThemeOutdated(url: String): Boolean {
        val vd = virtualDisplay ?: return false
        if (!pageThemeOutdated) return false
        CarBrowser.pendingUrl = url
        releasePage()
        buildPage(vd)
        return true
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

    // ---- Driving lock ----

    /** Shows or hides the driving overlay and refreshes the buttons. */
    private fun updateLock() {
        overlay?.visibility = if (isLocked) View.VISIBLE else View.GONE
        invalidate()
    }

    private fun setVideoAllowed(allowed: Boolean) {
        videoAllowedWhileMoving = allowed
        if (allowed) {
            CarNotifier.show(carContext, "Video allowed", "Plays until Android Auto disconnects")
        } else {
            CarNotifier.show(carContext, "Video hidden", "Hidden while the car is moving")
        }
        updateLock()
    }

    // ---- Clean-up ----

    /** Removes the page but keeps the car display. */
    private fun releasePage() {
        // Clear first so the dismiss listener knows this close is on purpose.
        val p = presentation
        presentation = null
        CarBrowser.webView?.let {
            CookieManager.getInstance().flush()
            it.destroy()
        }
        CarBrowser.webView = null
        fullscreenView = null
        root = null
        content = null
        overlay = null
        p?.dismiss()
        CarBrowser.setPlaying(false)
    }

    private fun release() {
        CarBrowser.webView?.url?.takeIf { CarBrowser.isAllowed(Uri.parse(it)) }
            ?.let { CarBrowser.pendingUrl = it }
        releasePage()
        virtualDisplay?.release()
        virtualDisplay = null
        displaySize = null
        CarBrowser.notifyChanged()   // media service: video screen is closed
    }

    // ---- Buttons ----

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
                // Lists: type a search, continue watching, apps, recent searches
                Action.Builder().setTitle("Browse").setOnClickListener {
                    screenManager.push(BrowseScreen(carContext))
                }.build()
            )
            .addAction(
                Action.Builder().setIcon(icon(R.drawable.ic_mic))
                    .setOnClickListener {
                        CarBrowser.pause()   // so the mic doesn't hear the video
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
                    .setOnClickListener { CarBrowser.seek(-10) }.build()
            )
            .addAction(
                Action.Builder()
                    .setIcon(icon(if (CarBrowser.isPlaying) R.drawable.ic_pause else R.drawable.ic_play))
                    .setOnClickListener { CarBrowser.togglePlay() }.build()
            )
            .addAction(
                Action.Builder().setIcon(icon(R.drawable.ic_forward))
                    .setOnClickListener { CarBrowser.seek(10) }.build()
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
    }
}
