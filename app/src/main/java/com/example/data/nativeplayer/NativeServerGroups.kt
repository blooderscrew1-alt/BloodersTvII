package com.example.data.nativeplayer

import android.net.Uri

/** One selectable server/link offered by the source in the native player. */
data class NativeServerGroup(
    val id: String,
    val name: String,
    /** Index in the flat candidate list where this server starts. */
    val firstIndex: Int,
    /** Every candidate index belonging to this server, best first. */
    val candidateIndices: List<Int>
) {
    val size: Int get() = candidateIndices.size
}

/**
 * Groups the flat candidate list of [com.example.player.NativeHlsActivity]
 * into the servers (or languages+servers) offered by the selected source.
 * Renditions of a quality ladder stay inside their server so picking a server
 * starts from its best link and automatic failover can still walk the rest.
 */
fun groupNativeServers(candidates: List<NativeStreamCandidate>): List<NativeServerGroup> {
    if (candidates.isEmpty()) return emptyList()
    val grouped = LinkedHashMap<String, MutableList<Int>>()
    for ((index, candidate) in candidates.withIndex()) {
        if (!candidate.isPlayable()) continue
        val host = hostOf(candidate.url)
        val key = candidate.serverId.ifBlank {
            if (host.isNotBlank()) "host:$host" else "candidate:$index"
        }
        grouped.getOrPut(key) { mutableListOf() }.add(index)
    }
    return grouped.map { (key, indices) ->
        val first = candidates[indices.first()]
        val host = hostOf(first.url)
        val name = first.serverName.ifBlank {
            if (host.isNotBlank()) host else "Servidor ${indices.first() + 1}"
        }
        NativeServerGroup(
            id = key,
            name = name,
            firstIndex = indices.first(),
            candidateIndices = indices
        )
    }
}

private fun hostOf(url: String): String =
    runCatching { Uri.parse(url).host }.getOrNull().orEmpty()
