package com.example.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import com.example.data.model.BufferMode
import com.example.data.model.VideoSourcePreference
import com.example.data.model.ItemType
import com.example.data.model.PlaylistItem
import com.example.data.model.PlaylistSource
import com.example.data.model.SourceType
import com.example.data.model.ThemeAccent
import com.example.data.model.WatchHistoryItem
import com.example.data.nsrplay.NsrHistoryItem
import com.example.data.nsrplay.NsrMedia
import com.example.data.nsrplay.NsrMediaType
import com.example.data.nsrplay.watchKey
import com.example.data.vimeus.VimeusHistoryItem
import com.example.data.vimeus.VimeusMedia
import com.example.data.vimeus.VimeusType
import com.example.data.unlimplay.UnlimplayHistoryItem
import com.example.data.unlimplay.UnlimplayMedia
import com.example.data.unlimplay.UnlimplayType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import com.example.data.webepisodes.WebEpisodeWatchStore
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class IptvRepository(private val context: Context) {

    companion object {
        // NSRPlay was removed from the sources list.
        val DEFAULT_VIDEO_SOURCES = listOf(
            VideoSourcePreference("vimeus", true),
            VideoSourcePreference("unlimplay", true),
            VideoSourcePreference("facilitoplay", true),
            VideoSourcePreference("moviemaster", true),
            VideoSourcePreference("tukiplay", true),
            VideoSourcePreference("novatv", true)
        )
    }

    private val prefs: SharedPreferences = context.getSharedPreferences("blooders_tv_prefs", Context.MODE_PRIVATE)
    private val repoScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var channelPersistJob: Job? = null

    private val _items = MutableStateFlow<List<PlaylistItem>>(emptyList())
    val items: StateFlow<List<PlaylistItem>> = _items.asStateFlow()

    private val _playlists = MutableStateFlow<List<PlaylistSource>>(emptyList())
    val playlists: StateFlow<List<PlaylistSource>> = _playlists.asStateFlow()

    /** Items from hidden lists are excluded without deleting them. */
    val visibleItems: StateFlow<List<PlaylistItem>> = combine(_items, _playlists) { items, playlists ->
        val hiddenIds = playlists.filter { it.isHidden }.map { it.id }.toSet()
        if (hiddenIds.isEmpty()) items else items.filter { it.sourceId !in hiddenIds }
    }.stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    private val _history = MutableStateFlow<List<WatchHistoryItem>>(emptyList())
    val history: StateFlow<List<WatchHistoryItem>> = _history.asStateFlow()

    private val _watchedEpisodeIds = MutableStateFlow<Set<String>>(emptySet())
    val watchedEpisodeIds: StateFlow<Set<String>> = _watchedEpisodeIds.asStateFlow()

    private val _watchedNsr = MutableStateFlow<Set<String>>(emptySet())
    val watchedNsr: StateFlow<Set<String>> = _watchedNsr.asStateFlow()

    val watchedWebEpisodes: StateFlow<Set<String>> = WebEpisodeWatchStore.watched

    private val _nsrHistory = MutableStateFlow<List<NsrHistoryItem>>(emptyList())
    val nsrHistory: StateFlow<List<NsrHistoryItem>> = _nsrHistory.asStateFlow()

    private val _vimeusWatched = MutableStateFlow<Set<String>>(emptySet())
    val vimeusWatched: StateFlow<Set<String>> = _vimeusWatched.asStateFlow()

    private val _vimeusHistory = MutableStateFlow<List<VimeusHistoryItem>>(emptyList())
    val vimeusHistory: StateFlow<List<VimeusHistoryItem>> = _vimeusHistory.asStateFlow()

    private val _unlimplayWatched = MutableStateFlow<Set<String>>(emptySet())
    val unlimplayWatched: StateFlow<Set<String>> = _unlimplayWatched.asStateFlow()

    private val _unlimplayHistory = MutableStateFlow<List<UnlimplayHistoryItem>>(emptyList())
    val unlimplayHistory: StateFlow<List<UnlimplayHistoryItem>> = _unlimplayHistory.asStateFlow()

    private val _isContentLoaded = MutableStateFlow(false)
    val isContentLoaded: StateFlow<Boolean> = _isContentLoaded.asStateFlow()

    private val _searchPosterScale = MutableStateFlow(0.5f)
    val searchPosterScale: StateFlow<Float> = _searchPosterScale.asStateFlow()

    private val _searchHistory = MutableStateFlow<List<String>>(emptyList())
    val searchHistory: StateFlow<List<String>> = _searchHistory.asStateFlow()

    private val _blockGamblingAds = MutableStateFlow(true)
    val blockGamblingAds: StateFlow<Boolean> = _blockGamblingAds.asStateFlow()

    private val _tvLauncherSyncEnabled = MutableStateFlow(true)
    val tvLauncherSyncEnabled: StateFlow<Boolean> = _tvLauncherSyncEnabled.asStateFlow()

    private val _tvLauncherLiveRowEnabled = MutableStateFlow(false)
    val tvLauncherLiveRowEnabled: StateFlow<Boolean> = _tvLauncherLiveRowEnabled.asStateFlow()

    private val _tvLauncherFavoritesRowEnabled = MutableStateFlow(true)
    val tvLauncherFavoritesRowEnabled: StateFlow<Boolean> = _tvLauncherFavoritesRowEnabled.asStateFlow()

    private val _playerMode = MutableStateFlow("auto")
    val playerMode: StateFlow<String> = _playerMode.asStateFlow()

    private val _ambilightFix = MutableStateFlow(false)
    val ambilightFix: StateFlow<Boolean> = _ambilightFix.asStateFlow()

    private val _nativeMaxQuality = MutableStateFlow(false)
    val nativeMaxQuality: StateFlow<Boolean> = _nativeMaxQuality.asStateFlow()

    private val _videoFitMode = MutableStateFlow(com.example.data.model.VideoFitMode.AUTO)
    val videoFitMode: StateFlow<com.example.data.model.VideoFitMode> =
        _videoFitMode.asStateFlow()

    private val videoFitPrefListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "video_fit_mode") {
                _videoFitMode.value = com.example.data.model.VideoFitMode.fromId(
                    prefs.getString("video_fit_mode", "auto")
                )
            }
        }

    private val _videoSources = MutableStateFlow(DEFAULT_VIDEO_SOURCES)
    val videoSources: StateFlow<List<VideoSourcePreference>> = _videoSources.asStateFlow()

    private val _homeProvider = MutableStateFlow("tukiplay")
    val homeProvider: StateFlow<String> = _homeProvider.asStateFlow()

    var lastTvChannelId: String? = prefs.getString("last_tv_channel_id", null)
        private set
    var lastTvCategory: String? = prefs.getString("last_tv_category", null)
        private set

    private val _favorites = MutableStateFlow<Set<String>>(emptySet())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    private val _lockedCategories = MutableStateFlow<Set<String>>(emptySet())
    val lockedCategories: StateFlow<Set<String>> = _lockedCategories.asStateFlow()

    private val _parentalPin = MutableStateFlow("0000")
    val parentalPin: StateFlow<String> = _parentalPin.asStateFlow()

    private val _adultUnlocked = MutableStateFlow(false)
    val adultUnlocked: StateFlow<Boolean> = _adultUnlocked.asStateFlow()

    private val _themeAccent = MutableStateFlow(ThemeAccent.NEON_LIME)
    val themeAccent: StateFlow<ThemeAccent> = _themeAccent.asStateFlow()

    private val _bufferMode = MutableStateFlow(BufferMode.SMOOTH_LOW_SPEED)
    val bufferMode: StateFlow<BufferMode> = _bufferMode.asStateFlow()

    init {
        // The Ambilight TextureView fix crashes on Android 14+ (HWUI abort):
        // drop a stored "true" once so the players and settings stay in sync.
        com.example.data.player.AmbilightFix.migrateIfUnsupported(context)
        // The web and native-HLS players change this preference from their own
        // activities. Keep the repository's flow in sync when they return.
        prefs.registerOnSharedPreferenceChangeListener(videoFitPrefListener)
        // Every disk read (settings, histories and persisted channel lists)
        // runs on the IO dispatcher. Doing this in the constructor blocked the
        // main thread before the first Compose frame, which was visible as a
        // long freeze on "Cargando listas..." on low-end boxes.
        repoScope.launch {
            try {
                loadSettings()
                loadSearchHistory()
                loadHistory()
                _watchedEpisodeIds.value =
                    prefs.getStringSet("watched_episode_ids", emptySet()) ?: emptySet()
                loadFavorites()
                WebEpisodeWatchStore.init(context)
                loadWatchedNsr()
                loadNsrHistory()
                loadVimeus()
                loadUnlimplay()
                loadItems()
            } finally {
                _isContentLoaded.value = true
            }
        }
    }

    private fun loadVimeus() {
        _vimeusWatched.value = prefs.getStringSet("watched_vimeus_keys", emptySet()) ?: emptySet()
        val raw = prefs.getString("vimeus_history_json", null) ?: return
        try {
            val array = JSONArray(raw)
            val list = mutableListOf<VimeusHistoryItem>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                if (id.isBlank()) continue
                val type = try {
                    VimeusType.valueOf(obj.optString("type", VimeusType.MOVIE.apiValue).uppercase())
                } catch (_: Exception) {
                    VimeusType.MOVIE
                }
                list.add(
                    VimeusHistoryItem(
                        id = id,
                        type = type,
                        title = obj.optString("title").ifBlank { id },
                        posterUrl = obj.optString("posterUrl").takeIf { it.isNotBlank() },
                        year = obj.optString("year").takeIf { it.isNotBlank() },
                        apiEmbedUrl = obj.optString("apiEmbedUrl").takeIf { it.isNotBlank() },
                        lastWatchedTimestamp = obj.optLong("lastWatchedTimestamp", 0L)
                    )
                )
            }
            _vimeusHistory.value = list.sortedByDescending { it.lastWatchedTimestamp }.take(30)
        } catch (_: Throwable) {
        }
    }

    private fun saveVimeusHistory(list: List<VimeusHistoryItem>) {
        repoScope.launch {
            try {
                val array = JSONArray()
                list.forEach { entry ->
                    array.put(
                        JSONObject().apply {
                            put("id", entry.id)
                            put("type", entry.type.apiValue)
                            put("title", entry.title)
                            put("posterUrl", entry.posterUrl ?: "")
                            put("year", entry.year ?: "")
                            put("apiEmbedUrl", entry.apiEmbedUrl ?: "")
                            put("lastWatchedTimestamp", entry.lastWatchedTimestamp)
                        }
                    )
                }
                prefs.edit().putString("vimeus_history_json", array.toString()).apply()
            } catch (_: Throwable) {
            }
        }
    }

    private fun loadUnlimplay() {
        _unlimplayWatched.value = prefs.getStringSet("watched_unlimplay_keys", emptySet()) ?: emptySet()
        val raw = prefs.getString("unlimplay_history_json", null) ?: return
        try {
            val array = JSONArray(raw)
            val list = mutableListOf<UnlimplayHistoryItem>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optLong("id", 0L)
                if (id <= 0L) continue
                val type = try {
                    UnlimplayType.valueOf(obj.optString("type", UnlimplayType.MOVIE.path).uppercase())
                } catch (_: Exception) {
                    UnlimplayType.MOVIE
                }
                list.add(
                    UnlimplayHistoryItem(
                        id = id,
                        type = type,
                        title = obj.optString("title").ifBlank { id.toString() },
                        posterUrl = obj.optString("posterUrl").takeIf { it.isNotBlank() },
                        year = obj.optString("year").takeIf { it.isNotBlank() },
                        lastWatchedTimestamp = obj.optLong("lastWatchedTimestamp", 0L)
                    )
                )
            }
            _unlimplayHistory.value = list.sortedByDescending { it.lastWatchedTimestamp }.take(30)
        } catch (_: Throwable) {
        }
    }

    private fun saveUnlimplayHistory(list: List<UnlimplayHistoryItem>) {
        repoScope.launch {
            try {
                val array = JSONArray()
                list.forEach { entry ->
                    array.put(
                        JSONObject().apply {
                            put("id", entry.id)
                            put("type", entry.type.path)
                            put("title", entry.title)
                            put("posterUrl", entry.posterUrl ?: "")
                            put("year", entry.year ?: "")
                            put("lastWatchedTimestamp", entry.lastWatchedTimestamp)
                        }
                    )
                }
                prefs.edit().putString("unlimplay_history_json", array.toString()).apply()
            } catch (_: Throwable) {
            }
        }
    }

    private fun loadNsrHistory() {
        val raw = prefs.getString("nsr_history_json", null)
        if (raw.isNullOrBlank()) return
        try {
            val array = JSONArray(raw)
            val list = mutableListOf<NsrHistoryItem>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val slug = obj.optString("slug")
                if (slug.isBlank()) continue
                val type = try {
                    NsrMediaType.valueOf(obj.optString("type", NsrMediaType.MOVIE.apiValue).uppercase())
                } catch (_: Exception) {
                    NsrMediaType.MOVIE
                }
                list.add(
                    NsrHistoryItem(
                        slug = slug,
                        type = type,
                        title = obj.optString("title").ifBlank { slug },
                        posterUrl = obj.optString("posterUrl").takeIf { it.isNotBlank() },
                        year = obj.optString("year").takeIf { it.isNotBlank() },
                        lastWatchedTimestamp = obj.optLong("lastWatchedTimestamp", 0L)
                    )
                )
            }
            _nsrHistory.value = list.sortedByDescending { it.lastWatchedTimestamp }.take(30)
        } catch (_: Throwable) {
        }
    }

    private fun saveNsrHistory(list: List<NsrHistoryItem>) {
        repoScope.launch {
            try {
                val array = JSONArray()
                list.forEach { entry ->
                    val obj = JSONObject().apply {
                        put("slug", entry.slug)
                        put("type", entry.type.apiValue)
                        put("title", entry.title)
                        put("posterUrl", entry.posterUrl ?: "")
                        put("year", entry.year ?: "")
                        put("lastWatchedTimestamp", entry.lastWatchedTimestamp)
                    }
                    array.put(obj)
                }
                prefs.edit().putString("nsr_history_json", array.toString()).apply()
            } catch (_: Throwable) {
            }
        }
    }

    private fun loadWatchedNsr() {
        _watchedNsr.value = prefs.getStringSet("watched_nsr_keys", emptySet()) ?: emptySet()
    }

    private fun loadSettings() {
        val pin = prefs.getString("parental_pin", "0000") ?: "0000"
        _parentalPin.value = pin
        _blockGamblingAds.value = prefs.getBoolean("block_gambling_ads", true)
        _tvLauncherSyncEnabled.value = prefs.getBoolean("tv_launcher_sync_enabled", true)
        _tvLauncherLiveRowEnabled.value = prefs.getBoolean("tv_launcher_live_row_enabled", false)
        _tvLauncherFavoritesRowEnabled.value =
            prefs.getBoolean("tv_launcher_favorites_row_enabled", true)
        _playerMode.value = prefs.getString("player_mode", "auto") ?: "auto"
        _ambilightFix.value = com.example.data.player.AmbilightFix.isEnabled(context)
        _nativeMaxQuality.value = prefs.getBoolean(
            com.example.data.player.PlaybackTuning.PREF_NATIVE_MAX_QUALITY,
            false
        )
        _videoFitMode.value = com.example.data.model.VideoFitMode.fromId(
            prefs.getString("video_fit_mode", "auto")
        )
        val savedHomeProvider = prefs.getString("home_provider", "tukiplay") ?: "tukiplay"
        // NSRPlay is no longer a source: migrate installs that had it selected
        // as the primary source back to the default provider.
        val cleanHomeProvider = if (savedHomeProvider == "nsr") "tukiplay" else savedHomeProvider
        _homeProvider.value = cleanHomeProvider
        if (cleanHomeProvider != savedHomeProvider) {
            prefs.edit().putString("home_provider", cleanHomeProvider).apply()
        }
        loadVideoSources()

        val locked = prefs.getStringSet("locked_categories", setOf("Adultos", "18+", "XXX")) ?: emptySet()
        _lockedCategories.value = locked

        val themeName = prefs.getString("theme_accent", ThemeAccent.NEON_LIME.name)
        _themeAccent.value = try {
            ThemeAccent.valueOf(themeName ?: ThemeAccent.NEON_LIME.name)
        } catch (_: Exception) {
            ThemeAccent.NEON_LIME
        }

        val bufferName = prefs.getString("buffer_mode", BufferMode.SMOOTH_LOW_SPEED.name)
        _bufferMode.value = try {
            BufferMode.valueOf(bufferName ?: BufferMode.SMOOTH_LOW_SPEED.name)
        } catch (_: Exception) {
            BufferMode.SMOOTH_LOW_SPEED
        }
        _searchPosterScale.value = prefs.getFloat("search_poster_scale", 0.5f)
            .coerceIn(0f, 1f)
    }

    private fun loadFavorites() {
        val favs = prefs.getStringSet("favorite_ids", emptySet()) ?: emptySet()
        _favorites.value = favs
    }

    private fun loadHistory() {
        val json = prefs.getString("watch_history_json", null)
        if (!json.isNullOrBlank()) {
            try {
                val array = JSONArray(json)
                val list = mutableListOf<WatchHistoryItem>()
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    list.add(
                        WatchHistoryItem(
                            id = obj.getString("id"),
                            itemId = obj.getString("itemId"),
                            title = obj.getString("title"),
                            streamUrl = obj.getString("streamUrl"),
                            posterUrl = obj.optString("posterUrl").takeIf { it.isNotBlank() },
                            category = obj.optString("category", ""),
                            type = try { ItemType.valueOf(obj.getString("type")) } catch (_: Exception) { ItemType.MOVIE },
                            positionMs = obj.optLong("positionMs", 0L),
                            durationMs = obj.optLong("durationMs", 0L),
                            lastWatchedTimestamp = obj.optLong("lastWatchedTimestamp", 0L),
                            isEmbed = obj.optBoolean("isEmbed", false)
                        )
                    )
                }
                _history.value = dedupeSeriesHistory(
                    list.sortedByDescending { it.lastWatchedTimestamp }
                )
                return
            } catch (_: Throwable) {}
        }

        _history.value = emptyList()
    }

    private fun dedupeSeriesHistory(list: List<WatchHistoryItem>): List<WatchHistoryItem> {
        val seenSeries = mutableSetOf<String>()
        return list.sortedByDescending { it.lastWatchedTimestamp }.filter { entry ->
            if (entry.type != ItemType.SERIES) {
                true
            } else {
                val key = com.example.data.iptv.IptvSeriesGrouping.seriesKeyFromName(entry.title)
                    .ifBlank { entry.title.lowercase() }
                seenSeries.add(key)
            }
        }
    }

    private fun getPlaylistsFile(): File = File(context.filesDir, "user_playlists.json")
    private fun getChannelsFile(): File = File(context.filesDir, "user_channels.json")

    private fun loadItems() {
        val userPlaylists = mutableListOf<PlaylistSource>()

        // 1. Restore saved playlists from disk
        val plFile = getPlaylistsFile()
        if (plFile.exists() && plFile.length() > 0L) {
            try {
                val json = plFile.readText()
                if (json.isNotBlank()) {
                    val array = JSONArray(json)
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        val catArray = obj.optJSONArray("selectedCategories") ?: JSONArray()
                        val cats = mutableSetOf<String>()
                        for (c in 0 until catArray.length()) cats.add(catArray.getString(c))

                        val typeStr = obj.getString("type")
                        if (typeStr == SourceType.DEMO.name) continue

                        val source = PlaylistSource(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            type = SourceType.valueOf(typeStr),
                            url = obj.optString("url", ""),
                            username = obj.optString("username", ""),
                            password = obj.optString("password", ""),
                            selectedCategories = cats,
                            totalChannels = obj.optInt("totalChannels", 0),
                            addedAt = obj.optLong("addedAt", System.currentTimeMillis()),
                            isHidden = obj.optBoolean("isHidden", false)
                        )
                        userPlaylists.add(source)
                    }
                }
            } catch (t: Throwable) {
                t.printStackTrace()
            }
        }
        val mergedPlaylists = (userPlaylists + _playlists.value).distinctBy { it.id }
        _playlists.value = mergedPlaylists

        // 2. Stream restore saved user channels from disk
        val userChannels = loadChannelsFromDisk()
        _items.value = (userChannels + _items.value).distinctBy { it.id }

        // Adult entries from older versions lost the type they had before the
        // editor locked them as ADULT. Backfill it once so the adult tab can
        // separate live channels from movies/series.
        val adultBackfilled = _items.value.map { item ->
            if (item.type == ItemType.ADULT && item.originalType == null) {
                item.copy(originalType = item.contentKind)
            } else {
                item
            }
        }
        if (adultBackfilled != _items.value) {
            _items.value = adultBackfilled
            persistChannelsToDisk()
        }

        // Older imports classified episode names such as "1x01" as live TV.
        // Re-run the improved detector once so those episodes move to Series.
        if (!prefs.getBoolean("series_detection_v2", false)) {
            val migrated = _items.value.map { item ->
                if (item.type == ItemType.LIVE || item.type == ItemType.MOVIE) {
                    val detected = com.example.data.parser.M3uParser.detectType(
                        name = item.name,
                        category = item.category,
                        url = item.streamUrl
                    )
                    if (detected == ItemType.SERIES) item.copy(type = ItemType.SERIES) else item
                } else {
                    item
                }
            }
            if (migrated != _items.value) {
                _items.value = migrated
                persistChannelsToDisk()
            }
            prefs.edit().putBoolean("series_detection_v2", true).apply()
        }
    }

    private fun loadChannelsFromDisk(): List<PlaylistItem> {
        val chFile = getChannelsFile()
        if (!chFile.exists() || chFile.length() == 0L) return emptyList()

        val list = mutableListOf<PlaylistItem>()
        try {
            chFile.bufferedReader(Charsets.UTF_8).use { fileReader ->
                val reader = JsonReader(fileReader)
                reader.isLenient = true

                if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        reader.beginObject()
                        var id = ""
                        var name = ""
                        var streamUrl = ""
                        var logoUrl: String? = null
                        var category = "General"
                        var channelNumber: Int? = null
                        var type = ItemType.LIVE
                        var groupTitle: String? = null
                        var tvgId: String? = null
                        var overview: String? = null
                        var durationMs = 0L
                        var sourceId = "user"
                        var isHidden = false
                        var originalCategory: String? = null
                        var originalType: ItemType? = null
                        var isEmbed = false

                        while (reader.hasNext()) {
                            val key = reader.nextName()
                            when (key) {
                                "id" -> id = reader.nextString()
                                "name" -> name = reader.nextString()
                                "streamUrl" -> streamUrl = reader.nextString()
                                "logoUrl" -> {
                                    if (reader.peek() != JsonToken.NULL) {
                                        logoUrl = reader.nextString().takeIf { it.isNotBlank() }
                                    } else {
                                        reader.nextNull()
                                    }
                                }
                                "category" -> category = reader.nextString()
                                "channelNumber" -> {
                                    if (reader.peek() == JsonToken.NUMBER) {
                                        channelNumber = reader.nextInt()
                                    } else {
                                        reader.skipValue()
                                    }
                                }
                                "type" -> {
                                    val typeStr = reader.nextString()
                                    type = try { ItemType.valueOf(typeStr) } catch (_: Exception) { ItemType.LIVE }
                                }
                                "groupTitle" -> {
                                    if (reader.peek() != JsonToken.NULL) {
                                        groupTitle = reader.nextString().takeIf { it.isNotBlank() }
                                    } else {
                                        reader.nextNull()
                                    }
                                }
                                "tvgId" -> {
                                    if (reader.peek() != JsonToken.NULL) {
                                        tvgId = reader.nextString().takeIf { it.isNotBlank() }
                                    } else {
                                        reader.nextNull()
                                    }
                                }
                                "overview" -> {
                                    if (reader.peek() != JsonToken.NULL) {
                                        overview = reader.nextString().takeIf { it.isNotBlank() }
                                    } else {
                                        reader.nextNull()
                                    }
                                }
                                "durationMs" -> durationMs = reader.nextLong()
                                "sourceId" -> sourceId = reader.nextString()
                                "isHidden" -> isHidden = reader.nextBoolean()
                                "originalCategory" -> {
                                    if (reader.peek() != JsonToken.NULL) {
                                        originalCategory = reader.nextString().takeIf { it.isNotBlank() }
                                    } else {
                                        reader.nextNull()
                                    }
                                }
                                "isEmbed" -> isEmbed = reader.nextBoolean()
                                "originalType" -> {
                                    if (reader.peek() != JsonToken.NULL) {
                                        val typeStr = reader.nextString()
                                        originalType = try {
                                            ItemType.valueOf(typeStr).takeIf { it != ItemType.ADULT }
                                        } catch (_: Exception) {
                                            null
                                        }
                                    } else {
                                        reader.nextNull()
                                    }
                                }
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()

                        if (sourceId != "default_demo" && streamUrl.isNotBlank()) {
                            list.add(
                                PlaylistItem(
                                    id = if (id.isNotBlank()) id else UUID.randomUUID().toString(),
                                    name = if (name.isNotBlank()) name else "Canal",
                                    streamUrl = streamUrl,
                                    logoUrl = logoUrl,
                                    category = if (category.isNotBlank()) category else "General",
                                    channelNumber = channelNumber,
                                    type = type,
                                    groupTitle = groupTitle,
                                    tvgId = tvgId,
                                    isFavorite = _favorites.value.contains(id),
                                    isLocked = _lockedCategories.value.contains(category),
                                    overview = overview,
                                    durationMs = durationMs,
                                    sourceId = sourceId,
                                    isHidden = isHidden,
                                    originalCategory = originalCategory,
                                    originalType = originalType,
                                    isEmbed = isEmbed
                                )
                            )
                        }
                    }
                    reader.endArray()
                }
            }
        } catch (t: Throwable) {
            t.printStackTrace()
        }

        return list
    }

    private fun persistPlaylistsToDisk() {
        try {
            val userPlaylists = _playlists.value.filter { it.type != SourceType.DEMO }
            val array = JSONArray()
            userPlaylists.forEach { pl ->
                val obj = JSONObject().apply {
                    put("id", pl.id)
                    put("name", pl.name)
                    put("type", pl.type.name)
                    put("url", pl.url)
                    put("username", pl.username)
                    put("password", pl.password)
                    put("totalChannels", pl.totalChannels)
                    put("addedAt", pl.addedAt)
                    put("isHidden", pl.isHidden)
                    val catArr = JSONArray()
                    pl.selectedCategories.forEach { catArr.put(it) }
                    put("selectedCategories", catArr)
                }
                array.put(obj)
            }
            getPlaylistsFile().writeText(array.toString())
        } catch (t: Throwable) {
            t.printStackTrace()
        }
    }

    private fun persistChannelsToDisk() {
        val targetFile = getChannelsFile()
        val tempFile = File(context.filesDir, "user_channels.json.tmp")
        try {
            val userChannels = _items.value.filter { it.sourceId != "default_demo" }
            tempFile.bufferedWriter(Charsets.UTF_8).use { bufferedWriter ->
                val jsonWriter = JsonWriter(bufferedWriter)
                jsonWriter.beginArray()
                userChannels.forEach { ch ->
                    jsonWriter.beginObject()
                    jsonWriter.name("id").value(ch.id)
                    jsonWriter.name("name").value(ch.name)
                    jsonWriter.name("streamUrl").value(ch.streamUrl)
                    if (ch.logoUrl != null) jsonWriter.name("logoUrl").value(ch.logoUrl) else jsonWriter.name("logoUrl").nullValue()
                    jsonWriter.name("category").value(ch.category)
                    if (ch.channelNumber != null) jsonWriter.name("channelNumber").value(ch.channelNumber.toLong()) else jsonWriter.name("channelNumber").nullValue()
                    jsonWriter.name("type").value(ch.type.name)
                    if (ch.groupTitle != null) jsonWriter.name("groupTitle").value(ch.groupTitle) else jsonWriter.name("groupTitle").nullValue()
                    if (ch.tvgId != null) jsonWriter.name("tvgId").value(ch.tvgId) else jsonWriter.name("tvgId").nullValue()
                    if (ch.overview != null) jsonWriter.name("overview").value(ch.overview) else jsonWriter.name("overview").nullValue()
                    jsonWriter.name("durationMs").value(ch.durationMs)
                    jsonWriter.name("sourceId").value(ch.sourceId)
                    jsonWriter.name("isHidden").value(ch.isHidden)
                    if (ch.originalCategory != null) {
                        jsonWriter.name("originalCategory").value(ch.originalCategory)
                    } else {
                        jsonWriter.name("originalCategory").nullValue()
                    }
                    jsonWriter.name("isEmbed").value(ch.isEmbed)
                    if (ch.originalType != null) {
                        jsonWriter.name("originalType").value(ch.originalType.name)
                    } else {
                        jsonWriter.name("originalType").nullValue()
                    }
                    jsonWriter.endObject()
                }
                jsonWriter.endArray()
                jsonWriter.flush()
            }
            if (tempFile.exists() && tempFile.length() > 0L) {
                if (targetFile.exists()) targetFile.delete()
                tempFile.renameTo(targetFile)
            }
        } catch (t: Throwable) {
            t.printStackTrace()
            if (tempFile.exists()) tempFile.delete()
        }
    }

    fun addPlaylistItems(source: PlaylistSource, newItems: List<PlaylistItem>) {
        val currentPlaylists = _playlists.value.toMutableList()
        currentPlaylists.removeAll { it.id == source.id }
        currentPlaylists.add(source.copy(totalChannels = newItems.size))
        _playlists.value = currentPlaylists

        val current = _items.value.toMutableList()
        current.removeAll { it.sourceId == source.id }
        current.addAll(newItems)
        _items.value = current

        // Persist on background thread to keep UI completely responsive
        repoScope.launch {
            persistPlaylistsToDisk()
            persistChannelsToDisk()
        }
    }

    fun removePlaylist(sourceId: String) {
        _playlists.value = _playlists.value.filter { it.id != sourceId }
        _items.value = _items.value.filter { it.sourceId != sourceId }

        repoScope.launch {
            persistPlaylistsToDisk()
            persistChannelsToDisk()
        }
    }

    fun renamePlaylist(sourceId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isBlank()) return
        _playlists.value = _playlists.value.map {
            if (it.id == sourceId) it.copy(name = clean) else it
        }
        repoScope.launch { persistPlaylistsToDisk() }
    }

    fun setPlaylistHidden(sourceId: String, hidden: Boolean) {
        var changed = false
        _playlists.value = _playlists.value.map {
            if (it.id == sourceId && it.isHidden != hidden) {
                changed = true
                it.copy(isHidden = hidden)
            } else {
                it
            }
        }
        if (changed) repoScope.launch { persistPlaylistsToDisk() }
    }

    fun setPlaylistItemsType(sourceId: String, type: ItemType) {
        var changed = false
        _items.value = _items.value.map { item ->
            if (item.sourceId == sourceId && item.type != type) {
                changed = true
                item.copy(
                    type = type,
                    // Remember what the entry was before entering the adult tab
                    // so its live/VOD split is not lost.
                    originalType = when {
                        type == ItemType.ADULT ->
                            item.originalType ?: item.type.takeIf { it != ItemType.ADULT }
                        else -> null
                    }
                )
            } else {
                item
            }
        }
        if (changed) persistChannelsDebounced()
    }

    fun setCategoryType(sourceId: String, category: String, type: ItemType) {
        var changed = false
        _items.value = _items.value.map { item ->
            if (item.sourceId == sourceId && item.category == category && item.type != type) {
                changed = true
                item.copy(
                    type = type,
                    originalType = when {
                        type == ItemType.ADULT ->
                            item.originalType ?: item.type.takeIf { it != ItemType.ADULT }
                        else -> null
                    }
                )
            } else {
                item
            }
        }
        if (changed) persistChannelsDebounced()
    }

    fun setCategoryHidden(sourceId: String, category: String, hidden: Boolean) {
        var changed = false
        _items.value = _items.value.map { item ->
            if (item.sourceId == sourceId && item.category == category && item.isHidden != hidden) {
                changed = true
                item.copy(isHidden = hidden)
            } else {
                item
            }
        }
        if (changed) persistChannelsDebounced()
    }

    fun renameCategory(sourceId: String, oldName: String, newName: String) {
        val clean = newName.trim()
        if (clean.isBlank() || clean == oldName) return
        var changed = false
        _items.value = _items.value.map { item ->
            if (item.sourceId == sourceId && item.category == oldName) {
                changed = true
                item.copy(
                    category = clean,
                    originalCategory = item.originalCategory ?: oldName
                )
            } else {
                item
            }
        }
        if (changed) persistChannelsDebounced()
    }

    fun playlistLink(source: PlaylistSource): String {
        return when (source.type) {
            SourceType.XTREAM -> {
                val base = source.url.trimEnd('/')
                val user = java.net.URLEncoder.encode(source.username, "UTF-8")
                val pass = java.net.URLEncoder.encode(source.password, "UTF-8")
                "$base/get.php?username=$user&password=$pass&type=m3u_plus&output=ts"
            }
            else -> source.url
        }
    }

    private fun persistChannelsDebounced() {
        channelPersistJob?.cancel()
        channelPersistJob = repoScope.launch {
            delay(350)
            persistChannelsToDisk()
        }
    }

    fun toggleFavorite(itemId: String) {
        val current = _favorites.value.toMutableSet()
        if (current.contains(itemId)) {
            current.remove(itemId)
        } else {
            current.add(itemId)
        }
        _favorites.value = current
        prefs.edit().putStringSet("favorite_ids", current).apply()

        _items.value = _items.value.map {
            if (it.id == itemId) it.copy(isFavorite = current.contains(itemId)) else it
        }
    }

    fun setFavorites(ids: Set<String>) {
        _favorites.value = ids
        prefs.edit().putStringSet("favorite_ids", ids).apply()
        _items.value = _items.value.map { it.copy(isFavorite = ids.contains(it.id)) }
    }

    fun setLockedCategories(categories: Set<String>) {
        _lockedCategories.value = categories
        prefs.edit().putStringSet("locked_categories", categories).apply()
    }

    fun recordWatchHistory(item: PlaylistItem, positionMs: Long, durationMs: Long) {
        val currentList = _history.value.toMutableList()
        currentList.removeAll { it.itemId == item.id }
        if (item.type == ItemType.SERIES) {
            val key = com.example.data.iptv.IptvSeriesGrouping.seriesKeyFromName(item.name)
            currentList.removeAll {
                it.type == ItemType.SERIES &&
                    com.example.data.iptv.IptvSeriesGrouping.seriesKeyFromName(it.title) == key
            }
            if (key.isNotBlank()) {
                val updated = _watchedEpisodeIds.value + item.id
                _watchedEpisodeIds.value = updated
                prefs.edit().putStringSet("watched_episode_ids", updated).apply()
            }
        }

        val newEntry = WatchHistoryItem(
            itemId = item.id,
            title = item.name,
            streamUrl = item.streamUrl,
            posterUrl = item.logoUrl,
            category = item.category,
            type = item.type,
            positionMs = positionMs,
            durationMs = durationMs,
            lastWatchedTimestamp = System.currentTimeMillis(),
            isEmbed = item.isEmbed
        )
        currentList.add(0, newEntry)

        val trimmed = dedupeSeriesHistory(currentList).take(50)
        _history.value = trimmed

        repoScope.launch {
            try {
                val array = JSONArray()
                trimmed.forEach { entry ->
                    val obj = JSONObject().apply {
                        put("id", entry.id)
                        put("itemId", entry.itemId)
                        put("title", entry.title)
                        put("streamUrl", entry.streamUrl)
                        put("posterUrl", entry.posterUrl ?: "")
                        put("category", entry.category)
                        put("type", entry.type.name)
                        put("positionMs", entry.positionMs)
                        put("durationMs", entry.durationMs)
                        put("lastWatchedTimestamp", entry.lastWatchedTimestamp)
                        put("isEmbed", entry.isEmbed)
                    }
                    array.put(obj)
                }
                prefs.edit().putString("watch_history_json", array.toString()).apply()
            } catch (_: Throwable) {}
        }
    }

    fun markNsrWatched(media: NsrMedia) {
        val key = media.watchKey()
        if (!_watchedNsr.value.contains(key)) {
            val updated = _watchedNsr.value + key
            _watchedNsr.value = updated
            prefs.edit().putStringSet("watched_nsr_keys", updated).apply()
        }

        val entry = NsrHistoryItem(
            slug = media.slug,
            type = media.type,
            title = media.title,
            posterUrl = media.poster,
            year = media.year,
            lastWatchedTimestamp = System.currentTimeMillis()
        )
        val updatedHistory = (_nsrHistory.value.filterNot { it.watchKey == key } + entry)
            .sortedByDescending { it.lastWatchedTimestamp }
            .take(30)
        _nsrHistory.value = updatedHistory
        saveNsrHistory(updatedHistory)
    }

    fun isNsrWatched(media: NsrMedia): Boolean = _watchedNsr.value.contains(media.watchKey())

    fun markVimeusWatched(media: VimeusMedia) {
        val key = media.watchKey()
        if (!_vimeusWatched.value.contains(key)) {
            val updated = _vimeusWatched.value + key
            _vimeusWatched.value = updated
            prefs.edit().putStringSet("watched_vimeus_keys", updated).apply()
        }
        val entry = VimeusHistoryItem(
            id = media.id,
            type = media.type,
            title = media.title,
            posterUrl = media.posterUrl,
            year = media.year,
            apiEmbedUrl = media.apiEmbedUrl,
            lastWatchedTimestamp = System.currentTimeMillis()
        )
        val updatedHistory = (_vimeusHistory.value.filterNot { it.watchKey == key } + entry)
            .sortedByDescending { it.lastWatchedTimestamp }
            .take(30)
        _vimeusHistory.value = updatedHistory
        saveVimeusHistory(updatedHistory)
    }

    fun isVimeusWatched(media: VimeusMedia): Boolean =
        _vimeusWatched.value.contains(media.watchKey())

    fun markUnlimplayWatched(media: UnlimplayMedia) {
        val key = media.watchKey()
        if (!_unlimplayWatched.value.contains(key)) {
            val updated = _unlimplayWatched.value + key
            _unlimplayWatched.value = updated
            prefs.edit().putStringSet("watched_unlimplay_keys", updated).apply()
        }
        val entry = UnlimplayHistoryItem(
            id = media.id,
            type = media.type,
            title = media.title,
            posterUrl = media.posterUrl,
            year = media.year,
            lastWatchedTimestamp = System.currentTimeMillis()
        )
        val updatedHistory = (_unlimplayHistory.value.filterNot { it.watchKey == key } + entry)
            .sortedByDescending { it.lastWatchedTimestamp }
            .take(30)
        _unlimplayHistory.value = updatedHistory
        saveUnlimplayHistory(updatedHistory)
    }

    fun isUnlimplayWatched(media: UnlimplayMedia): Boolean =
        _unlimplayWatched.value.contains(media.watchKey())

    fun clearHistory() {
        _history.value = emptyList()
        _watchedEpisodeIds.value = emptySet()
        _watchedNsr.value = emptySet()
        _nsrHistory.value = emptyList()
        _vimeusWatched.value = emptySet()
        _vimeusHistory.value = emptyList()
        _unlimplayWatched.value = emptySet()
        _unlimplayHistory.value = emptyList()
        WebEpisodeWatchStore.clear(context)
        prefs.edit()
            .remove("watch_history_json")
            .remove("watched_episode_ids")
            .remove("watched_nsr_keys")
            .remove("nsr_history_json")
            .remove("watched_vimeus_keys")
            .remove("vimeus_history_json")
            .remove("watched_unlimplay_keys")
            .remove("unlimplay_history_json")
            .apply()
    }

    fun setParentalPin(pin: String) {
        _parentalPin.value = pin
        _adultUnlocked.value = false
        prefs.edit().putString("parental_pin", pin).apply()
    }

    fun unlockAdultContent() {
        _adultUnlocked.value = true
    }

    fun lockAdultContent() {
        _adultUnlocked.value = false
    }

    fun toggleCategoryLock(category: String) {
        val set = _lockedCategories.value.toMutableSet()
        if (set.contains(category)) {
            set.remove(category)
        } else {
            set.add(category)
        }
        _lockedCategories.value = set
        prefs.edit().putStringSet("locked_categories", set).apply()

        _items.value = _items.value.map {
            it.copy(isLocked = set.contains(it.category))
        }
    }

    fun setThemeAccent(theme: ThemeAccent) {
        _themeAccent.value = theme
        prefs.edit().putString("theme_accent", theme.name).apply()
    }

    fun setBufferMode(mode: BufferMode) {
        _bufferMode.value = mode
        prefs.edit().putString("buffer_mode", mode.name).apply()
    }

    private fun loadSearchHistory() {
        val raw = prefs.getString("search_history", null).orEmpty()
        _searchHistory.value = raw
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(10)
    }

    fun addSearchHistory(query: String) {
        val clean = query.trim()
        if (clean.length < 2) return
        val updated = (listOf(clean) + _searchHistory.value.filterNot {
            it.equals(clean, ignoreCase = true)
        }).take(10)
        _searchHistory.value = updated
        prefs.edit().putString("search_history", updated.joinToString("\n")).apply()
    }

    fun removeSearchHistory(query: String) {
        val updated = _searchHistory.value.filterNot {
            it.equals(query, ignoreCase = true)
        }
        _searchHistory.value = updated
        prefs.edit().putString("search_history", updated.joinToString("\n")).apply()
    }

    fun clearSearchHistory() {
        _searchHistory.value = emptyList()
        prefs.edit().remove("search_history").apply()
    }

    fun setSearchPosterScale(scale: Float) {
        val clean = scale.coerceIn(0f, 1f)
        _searchPosterScale.value = clean
        prefs.edit().putFloat("search_poster_scale", clean).apply()
    }

    fun setBlockGamblingAds(enabled: Boolean) {
        _blockGamblingAds.value = enabled
        prefs.edit().putBoolean("block_gambling_ads", enabled).apply()
    }

    fun setTvLauncherSyncEnabled(enabled: Boolean) {
        _tvLauncherSyncEnabled.value = enabled
        prefs.edit().putBoolean("tv_launcher_sync_enabled", enabled).apply()
    }

    fun setTvLauncherLiveRowEnabled(enabled: Boolean) {
        _tvLauncherLiveRowEnabled.value = enabled
        prefs.edit().putBoolean("tv_launcher_live_row_enabled", enabled).apply()
    }

    fun setTvLauncherFavoritesRowEnabled(enabled: Boolean) {
        _tvLauncherFavoritesRowEnabled.value = enabled
        prefs.edit().putBoolean("tv_launcher_favorites_row_enabled", enabled).apply()
    }

    fun setPlayerMode(mode: String) {
        val clean = mode.takeIf { it == "tv" || it == "phone" } ?: "auto"
        _playerMode.value = clean
        prefs.edit().putString("player_mode", clean).apply()
    }

    fun setAmbilightFix(enabled: Boolean) {
        val effective = enabled && com.example.data.player.AmbilightFix.isSupported()
        _ambilightFix.value = effective
        prefs.edit().putBoolean("ambilight_fix", effective).apply()
    }

    fun setNativeMaxQuality(enabled: Boolean) {
        _nativeMaxQuality.value = enabled
        prefs.edit().putBoolean(
            com.example.data.player.PlaybackTuning.PREF_NATIVE_MAX_QUALITY,
            enabled
        ).apply()
    }

    fun setVideoFitMode(mode: com.example.data.model.VideoFitMode) {
        _videoFitMode.value = mode
        prefs.edit().putString("video_fit_mode", mode.id).apply()
    }

    fun setHomeProvider(provider: String) {
        val clean = provider.takeIf {
            it in setOf("tukiplay", "moviemaster", "vimeus", "unlimplay", "novatv", "none")
        } ?: "tukiplay"
        _homeProvider.value = clean
        prefs.edit().putString("home_provider", clean).apply()
    }

    private fun loadVideoSources() {
        val known = DEFAULT_VIDEO_SOURCES.associateBy { it.id }
        val order = prefs.getString("video_source_order", null)
            ?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }
            ?.ifEmpty { null }
            ?: DEFAULT_VIDEO_SOURCES.map { it.id }
        val disabled = prefs.getStringSet("video_source_disabled", emptySet()) ?: emptySet()
        val ordered = order.mapNotNull { known[it] }
        val missing = DEFAULT_VIDEO_SOURCES.filter { it.id !in order }
        _videoSources.value = (ordered + missing).map {
            it.copy(enabled = !disabled.contains(it.id))
        }
        // Drop removed providers (such as the legacy "nsr" entry) from the
        // persisted order/disabled sets.
        if (order.any { it !in known } || disabled.any { it !in known }) {
            persistVideoSources()
        }
    }

    private fun persistVideoSources() {
        prefs.edit()
            .putString("video_source_order", _videoSources.value.joinToString(",") { it.id })
            .putStringSet(
                "video_source_disabled",
                _videoSources.value.filter { !it.enabled }.map { it.id }.toSet()
            )
            .apply()
    }

    fun setVideoSourceEnabled(id: String, enabled: Boolean) {
        _videoSources.value = _videoSources.value.map {
            if (it.id == id) it.copy(enabled = enabled) else it
        }
        persistVideoSources()
    }

    fun moveVideoSource(id: String, direction: Int) {
        val list = _videoSources.value.toMutableList()
        val index = list.indexOfFirst { it.id == id }
        val target = index + direction
        if (index < 0 || target !in list.indices) return
        val item = list.removeAt(index)
        list.add(target, item)
        _videoSources.value = list
        persistVideoSources()
    }

    fun rememberTvChannel(item: PlaylistItem, category: String? = null) {
        if (item.type != ItemType.LIVE) return
        lastTvChannelId = item.id
        lastTvCategory = category ?: item.category
        prefs.edit()
            .putString("last_tv_channel_id", lastTvChannelId)
            .putString("last_tv_category", lastTvCategory)
            .apply()
    }
}

