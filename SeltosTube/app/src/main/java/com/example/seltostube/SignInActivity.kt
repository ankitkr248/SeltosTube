package com.example.seltostube

import android.app.Activity
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Button
import android.widget.LinearLayout

/**
 * Sign in to a service on the phone (the car screen has no keyboard).
 * The car screen uses the same saved login.
 */
class SignInActivity : Activity() {

    companion object {
        const val EXTRA_SERVICE = "service"
    }

    private lateinit var web: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val service = intent.getStringExtra(EXTRA_SERVICE)
            ?.let { name -> Service.entries.firstOrNull { it.name == name } }
            ?: Service.YOUTUBE
        title = "Sign in to ${service.label}"

        web = WebView(this).apply {
            CarBrowser.configure(this)
            webViewClient = CarBrowser.Client()
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) =
                    CarBrowser.handlePermission(request)
            }
        }
        val done = Button(this).apply {
            text = "Done – use on car screen"
            setOnClickListener { finish() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(done)
            addView(web, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        })
        CarBrowser.load(web, service.home)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
