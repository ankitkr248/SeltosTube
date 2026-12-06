package com.example.seltostube

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Phone screen: type a search (the car screen has no keyboard) or share a YouTube link here. */
class MainActivity : Activity() {

    private lateinit var recentList: LinearLayout
    private lateinit var recentTitle: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Shared from the YouTube app: send it and close, no need to show this screen.
        if (handleShare(intent)) return

        val info = TextView(this).apply {
            text = "Type a YouTube search or paste a link, then tap the button. " +
                "Open SeltosTube on the car screen to watch.\n\n" +
                "Video is hidden while the car is moving. Watch only when parked."
            textSize = 16f
        }
        val input = EditText(this).apply {
            hint = "Search YouTube or paste a link"
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
        }
        val send = Button(this).apply { text = "Show on car screen" }
        recentTitle = TextView(this).apply {
            text = "\nRecent searches"
            textSize = 16f
        }
        recentList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 120, 48, 48)
            addView(info)
            addView(input)
            addView(send)
            addView(recentTitle)
            addView(recentList)
        }
        setContentView(ScrollView(this).apply { addView(layout) })

        fun submit() {
            if (sendToCar(input.text.toString())) input.text.clear()
        }
        send.setOnClickListener { submit() }
        input.setOnEditorActionListener { _, _, _ -> submit(); true }

        showRecent()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** Sends text to the car; remembers searches. Returns true if it was sent. */
    private fun sendToCar(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        if (!CarBrowser.open(trimmed)) {
            Toast.makeText(this, "Only YouTube links can be opened", Toast.LENGTH_SHORT).show()
            return false
        }
        if (!trimmed.contains("://")) {
            Recent.add(this, trimmed)
            if (::recentList.isInitialized) showRecent()
        }
        val msg = if (CarBrowser.webView != null) "Sent to car screen"
                  else "Saved. Open SeltosTube on the car screen."
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        return true
    }

    private fun showRecent() {
        val items = Recent.load(this)
        recentList.removeAllViews()
        recentTitle.visibility = if (items.isEmpty()) TextView.GONE else TextView.VISIBLE
        for (item in items) {
            recentList.addView(Button(this).apply {
                text = item
                isAllCaps = false
                setOnClickListener { sendToCar(item) }
            })
        }
        if (items.isNotEmpty()) {
            recentList.addView(Button(this).apply {
                text = "Clear recent"
                setOnClickListener { Recent.clear(this@MainActivity); showRecent() }
            })
        }
    }

    /** Handles YouTube app → Share → SeltosTube. Returns true if it was a share. */
    private fun handleShare(intent: Intent?): Boolean {
        if (intent?.action != Intent.ACTION_SEND) return false
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return false
        sendToCar(text)
        finish()
        return true
    }

    /** Last few searches, newest first, stored on the phone. */
    private object Recent {
        private const val PREFS = "recent"
        private const val KEY = "searches"
        private const val MAX = 8
        private const val SEP = "\n"

        fun load(ctx: Context): List<String> =
            ctx.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY, "")!!
                .split(SEP).filter { it.isNotBlank() }

        fun add(ctx: Context, search: String) {
            val oneLine = search.replace(SEP, " ")
            val items = (listOf(oneLine) + load(ctx).filterNot { it.equals(oneLine, true) })
                .take(MAX)
            ctx.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY, items.joinToString(SEP)).apply()
        }

        fun clear(ctx: Context) {
            ctx.getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY).apply()
        }
    }
}
