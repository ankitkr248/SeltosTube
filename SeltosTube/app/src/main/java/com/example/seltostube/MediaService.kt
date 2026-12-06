package com.example.seltostube

import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat.MediaItem
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.media.MediaBrowserServiceCompat

/**
 * The music-style side of SeltosTube in Android Auto. It gives:
 *  - steering-wheel / car buttons: play, pause, next = +10 s, previous = −10 s
 *  - the "Now playing" card in Android Auto's split screen
 *  - "Hey Google, play <something> on SeltosTube"
 *  - lists (Continue watching, Apps, Recent searches) in Android Auto's media view
 *
 * The video itself lives on the SeltosTube video screen; this service controls it.
 */
class MediaService : MediaBrowserServiceCompat() {

    private companion object {
        const val ROOT = "root"
        const val CONTINUE = "continue"
        const val APPS = "apps"
        const val RECENT = "recent"
        const val URL = "url:"
        const val SEARCH = "search:"

        const val ACTIONS = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_FAST_FORWARD or
            PlaybackStateCompat.ACTION_REWIND or
            PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH or
            PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID
    }

    private lateinit var session: MediaSessionCompat

    /** True after a command that needs the video screen, while it isn't open. */
    private var needsVideoScreen = false

    private val onPlayerChanged: () -> Unit = { updateSession() }

    override fun onCreate() {
        super.onCreate()
        session = MediaSessionCompat(this, "SeltosTube").apply {
            setCallback(Callback())
            isActive = true
        }
        sessionToken = session.sessionToken
        CarBrowser.addListener(onPlayerChanged)
        updateSession()
    }

    override fun onDestroy() {
        CarBrowser.removeListener(onPlayerChanged)
        session.release()
        super.onDestroy()
    }

    private inner class Callback : MediaSessionCompat.Callback() {
        override fun onPlay() = control { CarBrowser.play() }
        override fun onPause() = control { CarBrowser.pause() }
        override fun onSkipToNext() = control { CarBrowser.seek(10) }
        override fun onSkipToPrevious() = control { CarBrowser.seek(-10) }
        override fun onFastForward() = control { CarBrowser.seek(10) }
        override fun onRewind() = control { CarBrowser.seek(-10) }

        // "Hey Google, play lofi music on SeltosTube"
        override fun onPlayFromSearch(query: String?, extras: Bundle?) {
            if (query.isNullOrBlank()) {
                onPlay()
                return
            }
            History.addSearch(this@MediaService, query)
            CarBrowser.open(query, Service.namedIn(query) ?: CarBrowser.lastService, autoplay = true)
            afterOpen()
        }

        // Tapped an item in Android Auto's media lists
        override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
            when {
                mediaId == null -> return
                mediaId.startsWith(URL) -> CarBrowser.go(mediaId.removePrefix(URL))
                mediaId.startsWith(SEARCH) -> CarBrowser.open(mediaId.removePrefix(SEARCH))
                else -> return
            }
            afterOpen()
        }
    }

    private fun control(action: () -> Unit) {
        if (CarBrowser.webView == null) {
            needsVideoScreen = true
            updateSession()
            return
        }
        action()
    }

    private fun afterOpen() {
        needsVideoScreen = CarBrowser.webView == null
        updateSession()
    }

    private fun updateSession() {
        val screenOpen = CarBrowser.webView != null
        if (screenOpen) needsVideoScreen = false

        val state = PlaybackStateCompat.Builder().setActions(ACTIONS)
        if (needsVideoScreen) {
            state.setState(PlaybackStateCompat.STATE_ERROR, 0, 0f)
                .setErrorMessage(
                    PlaybackStateCompat.ERROR_CODE_APP_ERROR,
                    "Open the SeltosTube video screen to watch"
                )
        } else {
            state.setState(
                if (CarBrowser.isPlaying) PlaybackStateCompat.STATE_PLAYING
                else PlaybackStateCompat.STATE_PAUSED,
                PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN,
                if (CarBrowser.isPlaying) 1f else 0f
            )
        }
        session.setPlaybackState(state.build())

        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(
                    MediaMetadataCompat.METADATA_KEY_TITLE,
                    CarBrowser.nowPlayingTitle.ifBlank { "SeltosTube" }
                )
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, CarBrowser.lastService.label)
                .build()
        )
    }

    // ---- Lists shown in Android Auto's media view ----

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?) =
        BrowserRoot(ROOT, null)

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaItem>>) {
        val items = when (parentId) {
            ROOT -> mutableListOf(
                folder(CONTINUE, "Continue watching"),
                folder(APPS, "Apps"),
                folder(RECENT, "Recent searches"),
            )
            CONTINUE -> History.watched(this).map { w ->
                playable(URL + w.url, w.title, Service.of(w.url)?.label)
            }.toMutableList()
            APPS -> Service.entries.map { s ->
                playable(URL + s.home, s.label, null)
            }.toMutableList()
            RECENT -> History.searches(this).map { q ->
                playable(SEARCH + q, q, "Search ${CarBrowser.lastService.label}")
            }.toMutableList()
            else -> mutableListOf()
        }
        result.sendResult(items)
    }

    private fun folder(id: String, title: String) = MediaItem(
        MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).build(),
        MediaItem.FLAG_BROWSABLE
    )

    private fun playable(id: String, title: String, subtitle: String?) = MediaItem(
        MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).setSubtitle(subtitle).build(),
        MediaItem.FLAG_PLAYABLE
    )
}
