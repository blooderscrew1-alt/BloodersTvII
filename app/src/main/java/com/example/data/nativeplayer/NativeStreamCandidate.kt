package com.example.data.nativeplayer

import java.io.Serializable

/**
 * A playable stream option resolved for the native player. Each provider can
 * expose several servers/languages/qualities; [com.example.player.NativeHlsActivity]
 * receives the whole ordered list so it can switch to the next one
 * automatically when the current link fails, instead of retrying only the
 * same URL forever.
 */
data class NativeStreamCandidate(
    val url: String,
    val referer: String = "",
    val userAgent: String = "",
    val label: String = ""
) : Serializable {
    fun isPlayable(): Boolean = url.startsWith("http", ignoreCase = true)
}
