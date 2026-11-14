package com.example.player

import android.content.Context
import android.content.Intent
import android.media.session.MediaSession
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent

/**
 * Platform media session used to receive the remote control media buttons.
 *
 * Android 5+ routes `KEYCODE_MEDIA_*` through the active [MediaSession]
 * instead of the focused window. Without one, play/pause, next, previous,
 * fast-forward, rewind and stop never reach `dispatchKeyEvent`, so the player
 * looks deaf to the remote even though the D-pad works.
 *
 * The session forwards every media button to [onMediaKey] so each player can
 * reuse its existing key logic.
 */
object PlayerMediaSession {

    fun create(context: Context, onMediaKey: (KeyEvent) -> Unit): MediaSession {
        val session = MediaSession(context, "BloodersTvPlayer")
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
            },
            Handler(Looper.getMainLooper())
        )
        return session
    }
}
