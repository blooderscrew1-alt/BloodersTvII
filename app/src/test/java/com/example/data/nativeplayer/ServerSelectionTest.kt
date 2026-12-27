package com.example.data.nativeplayer

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Server selector data: candidates are grouped by source server so the native
 * player can list every server/language the selected source offers and switch
 * to any of them.
 */
@RunWith(RobolectricTestRunner::class)
class ServerSelectionTest {

    @Test
    fun candidatesOfTheSameServerAreGroupedTogether() {
        val candidates = listOf(
            NativeStreamCandidate(
                "https://a.example/1080.m3u8", label = "quality",
                serverId = "unlimplay:latino:vimeos", serverName = "Latino · Vimeos"
            ),
            NativeStreamCandidate(
                "https://a.example/720.m3u8", label = "quality",
                serverId = "unlimplay:latino:vimeos", serverName = "Latino · Vimeos"
            ),
            NativeStreamCandidate(
                "https://a.example/master.m3u8", label = "master",
                serverId = "unlimplay:latino:vimeos", serverName = "Latino · Vimeos"
            ),
            NativeStreamCandidate(
                "https://b.example/live.m3u8", label = "direct",
                serverId = "unlimplay:espanol:filelions", serverName = "Español · Filelions"
            ),
            NativeStreamCandidate(
                "https://c.example/live.m3u8", label = "direct",
                serverId = "unlimplay:subtitulado:vimeos", serverName = "Subtitulado · Vimeos"
            )
        )

        val groups = groupNativeServers(candidates)

        assertEquals(
            listOf("Latino · Vimeos", "Español · Filelions", "Subtitulado · Vimeos"),
            groups.map { it.name }
        )
        assertEquals(listOf(0, 1, 2), groups[0].candidateIndices)
        assertEquals(0, groups[0].firstIndex)
        assertEquals(3, groups[1].firstIndex)
        assertEquals(4, groups[2].firstIndex)
    }

    @Test
    fun eachTukiServerKeepsItsOwnLinks() {
        val candidates = listOf(
            tuki("https://t.example/proxy", "Latino · StreamWish", "tuki:latino:streamwish"),
            tuki("https://cdn.example/a.m3u8", "Latino · StreamWish", "tuki:latino:streamwish"),
            tuki("https://other.example/b.m3u8", "Español · FileLions", "tuki:espanol:filelions"),
            tuki("https://play.example/c.m3u8", "Español · Vimeos", "tuki:espanol:vimeos")
        )

        val groups = groupNativeServers(candidates)

        assertEquals(3, groups.size)
        assertEquals(listOf(0, 1), groups[0].candidateIndices)
        assertEquals(2, groups[1].firstIndex)
        assertEquals(3, groups[2].firstIndex)
    }

    @Test
    fun legacyCandidatesWithoutServerIdGroupByHost() {
        val candidates = listOf(
            NativeStreamCandidate("https://cdn.example.com/master.m3u8", label = "quality"),
            NativeStreamCandidate("https://cdn.example.com/master.m3u8", label = "master"),
            NativeStreamCandidate("https://mirror.example.net/live.m3u8", label = "direct")
        )

        val groups = groupNativeServers(candidates)

        assertEquals(listOf("cdn.example.com", "mirror.example.net"), groups.map { it.name })
        assertEquals(listOf(0, 1), groups[0].candidateIndices)
        assertEquals(2, groups[1].firstIndex)
    }

    @Test
    fun emptyOrUnplayableCandidatesGiveNoServers() {
        assertTrue(groupNativeServers(emptyList()).isEmpty())
        assertTrue(
            groupNativeServers(
                listOf(NativeStreamCandidate("about:blank", serverId = "x", serverName = "X"))
            ).isEmpty()
        )
    }

    @Test
    fun tukiServersListLiveServersBeforeVimeosMirrors() {
        val config = JSONObject(
            """
            {
              "langs": {
                "espanol": {
                  "servers": [
                    {"server": "FileLions", "link": "https://f.example/e", "popular": 5},
                    {"server": "Vimeos", "link": "https://v.example/es", "popular": 100}
                  ]
                },
                "latino": {
                  "servers": [
                    {"server": "Vimeos", "link": "https://v.example/lat", "popular": 99},
                    {"server": "StreamWish", "link": "https://s.example/lat", "picks": 2, "popular": 1},
                    {"server": "SinEnlace", "link": ""}
                  ]
                },
                "subtitulado": {
                  "servers": [
                    {"server": "Vimeos", "link": "https://v.example/sub"}
                  ]
                }
              }
            }
            """.trimIndent()
        )

        val entries = NativeHlsResolver.tukiServerEntries(config)

        assertEquals(
            listOf(
                "Latino · StreamWish",
                "Español · FileLions",
                "Español · Vimeos",
                "Latino · Vimeos",
                "Subtitulado · Vimeos"
            ),
            entries.map { it.displayName }
        )
        assertEquals(
            listOf(
                "tuki:latino:StreamWish",
                "tuki:espanol:FileLions",
                "tuki:espanol:Vimeos",
                "tuki:latino:Vimeos",
                "tuki:subtitulado:Vimeos"
            ),
            entries.map { it.id }
        )
    }

    @Test
    fun unlimplayServersHaveReadableNamesAndStableIds() {
        assertEquals("Latino · Vimeos", UnlimplayResolver.serverName("latino", "vimeos"))
        assertEquals("Español · FileLions", UnlimplayResolver.serverName("espanol", "fileLions"))
        assertEquals("Subtitulado · Streamwish", UnlimplayResolver.serverName("subtitulado", "streamwish"))
        assertEquals(
            UnlimplayResolver.serverId("Latino", "Vimeos"),
            UnlimplayResolver.serverId("latino", "vimeos")
        )
        assertTrue(
            UnlimplayResolver.serverId("latino", "vimeos") !=
                UnlimplayResolver.serverId("espanol", "vimeos")
        )
    }

    private fun tuki(url: String, name: String, id: String) = NativeStreamCandidate(
        url = url,
        referer = "https://tukiplay.com/",
        userAgent = "UA",
        label = NativeHlsResolver.LABEL_DIRECT,
        exactHeaders = true,
        serverId = id,
        serverName = name
    )
}
