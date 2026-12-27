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
    val label: String = "",
    /**
     * True when the resolver knows this link plays a 4K rendition (or is a
     * master playlist that offers one). [com.example.player.NativeHlsActivity]
     * uses it to warn before creating the hardware decoder.
     */
    val is4k: Boolean = false,
    /**
     * Optional `Cookie` header the stream must be requested with (TukiPlay's
     * session-protected proxy URL depends on the PHPSESSID set by /edge-data).
     * Blank for every other provider.
     */
    val cookie: String = "",
    /**
     * True when [referer]/[userAgent] are the exact headers the provider's own
     * player requires (TukiPlay proxy and CDN). The native player then skips
     * its generic "alternate headers" retry, which would replace them with
     * values the CDN rejects, and moves straight to the next candidate.
     */
    val exactHeaders: Boolean = false
) : Serializable {
    fun isPlayable(): Boolean = url.startsWith("http", ignoreCase = true)
}
