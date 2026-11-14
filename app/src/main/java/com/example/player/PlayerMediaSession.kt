package com.example.player

import android.content.Context
import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent

/**
 * Platform media session used to receive the remote control media buttons.
 *
 * Android 5+ routes `KEYCODE_MEDIA_*` through the active [MediaSession]
 * instead of the focused window, and only picks a session that advertises
 * media-button handling plus a playback state. Without one, play/pause, next,
 * previous, fast-forward, rewind and stop never reach `dispatchKeyEvent`, so
 * the player looks deaf to the remote even though the D-pad works.
 *
 * Every media button is forwarded to [onMediaKey] so each player can reuse its
 * existing key logic.
 */
object PlayerMediaSession {

    private const val TAG = "BloodersTvPlayer"

    private const val TRANSPORT_ACTIONS =
        PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_FAST_FORWARD or
            PlaybackState.ACTION_REWIND or
            PlaybackState.ACTION_SEEK_TO

    fun create(context: Context, onMediaKey: (KeyEvent) -> Unit): MediaSession {
        val session = MediaSession(context, TAG)
        val now = SystemClock.uptimeMillis()

        fun synthesize(keyCode: Int) {
            val at = SystemClock.uptimeMillis()
            onMediaKey(KeyEvent(at, at, KeyEvent.ACTION_DOWN, keyCode, 0))
            onMediaKey(KeyEvent(at, at, KeyEvent.ACTION_UP, keyCode, 0))
        }

        session.setFlags(
            MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS
        )
        // The session has to look like an active media player, otherwise
        // MediaSessionManager keeps the media buttons for itself instead of
        // delivering them here.
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(TRANSPORT_ACTIONS)
                .setState(
                    PlaybackState.STATE_PLAYING,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    1f,
                    now
                )
                .build()
        )
        session.setCallback(
            object : MediaSession.Callback() {
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    @Suppress("DEPRECATION")
                    val event = mediaButtonIntent
                        .getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
                    if (event != null) {
                        onMediaKey(event)
                        return true
                    }
                    return super.onMediaButtonEvent(mediaButtonIntent)
                }

                // Controllers (and some remote firmwares) send transport
                // commands instead of raw key events.
                override fun onPlay() = synthesize(KeyEvent.KEYCODE_MEDIA_PLAY)

                override fun onPause() = synthesize(KeyEvent.KEYCODE_MEDIA_PAUSE)

                override fun onStop() = synthesize(KeyEvent.KEYCODE_MEDIA_STOP)

                override fun onSkipToNext() =
                    synthesize(KeyEvent.KEYCODE_MEDIA_NEXT)

                override fun onSkipToPrevious() =
                    synthesize(KeyEvent.KEYCODE_MEDIA_PREVIOUS)

                override fun onFastForward() =
                    synthesize(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)

                override fun onRewind() = synthesize(KeyEvent.KEYCODE_MEDIA_REWIND)
            },
            Handler(Looper.getMainLooper())
        )
        return session
    }
}
