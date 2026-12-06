package com.example.seltostube

import android.app.Activity
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Phone screen: search (the car screen has no keyboard), sign in to services,
 * receive shared links, and handle "Hey Google, play … on SeltosTube".
 */
class MainActivity : Activity() {

    private lateinit var recentList: LinearLayout
    private lateinit var recentTitle: TextView
    private var selected: Service = CarBrowser.lastService

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Shared link or voice request: send it to the car and close, no need to show this screen.
        if (handleIntent(intent)) return

        val info = TextView(this).apply {
            text = "Search or paste a link, then tap the button. " +
                "Open SeltosTube on the car screen to watch.\n\n" +
                "While the car moves, video is hidden until a passenger taps \"Allow video\"."
            textSize = 16f
        }
        val picker = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            for (s in Service.entries) {
                addView(RadioButton(this@MainActivity).apply {
                    id = s.ordinal + 1
                    text = s.label
                    isChecked = s == selected
                })
            }
            setOnCheckedChangeListener { _, id -> selected = Service.entries[id - 1] }
        }
        val input = EditText(this).apply {
            hint = "Search or paste a link"
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
        }
        val send = Button(this).apply { text = "Show on car screen" }
        val signInTitle = TextView(this).apply {
            text = "\nSign in (once – the car screen remembers it)"
            textSize = 16f
        }
        val signIns = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            for (s in Service.entries) {
                addView(Button(this@MainActivity).apply {
                    text = "Sign in to ${s.label}"
                    isAllCaps = false
                    setOnClickListener {
                        startActivity(Intent(this@MainActivity, SignInActivity::class.java)
                            .putExtra(SignInActivity.EXTRA_SERVICE, s.name))
                    }
                })
            }
        }
        recentTitle = TextView(this).apply {
            text = "\nRecent searches"
            textSize = 16f
        }
        recentList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 120, 48, 48)
            addView(info)
            addView(picker)
            addView(input)
            addView(send)
            addView(recentTitle)
            addView(recentList)
            addView(signInTitle)
            addView(signIns)
        }
        setContentView(ScrollView(this).apply { addView(layout) })

        fun submit() {
            if (sendToCar(input.text.toString(), selected)) input.text.clear()
        }
        send.setOnClickListener { submit() }
        input.setOnEditorActionListener { _, _, _ -> submit(); true }

        showRecent()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Sends text to the car; remembers searches. Returns true if it was sent. */
    private fun sendToCar(text: String, service: Service = selected): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        if (!CarBrowser.open(trimmed, service)) {
            Toast.makeText(this, "Only YouTube, Netflix, Prime Video and JioHotstar links work",
                Toast.LENGTH_LONG).show()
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

    /**
     * YouTube/Netflix/... → Share → SeltosTube, or "Hey Google, play lofi music on SeltosTube".
     * Returns true if the intent was handled (the screen then closes).
     */
    private fun handleIntent(intent: Intent?): Boolean {
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH, Intent.ACTION_SEARCH ->
                intent.getStringExtra(SearchManager.QUERY)
            else -> return false
        }
        if (text.isNullOrBlank()) {
            // "Hey Google, play SeltosTube" with nothing to search: just open the start page.
            CarBrowser.go(CarBrowser.LAUNCHER)
        } else {
            sendToCar(text, serviceNamedIn(text) ?: CarBrowser.lastService)
        }
        finish()
        return true
    }

    /** "stranger things netflix" → Netflix. */
    private fun serviceNamedIn(text: String): Service? {
        val t = text.lowercase()
        return when {
            "netflix" in t -> Service.NETFLIX
            "prime" in t -> Service.PRIME_VIDEO
            "hotstar" in t -> Service.HOTSTAR
            "youtube" in t -> Service.YOUTUBE
            else -> null
        }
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
