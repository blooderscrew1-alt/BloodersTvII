package com.example.data.tv

import android.content.ComponentName
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import android.util.Log
import androidx.tvprovider.media.tv.Channel
import androidx.tvprovider.media.tv.ChannelLogoUtils
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import com.example.MainActivity
import com.example.R
import com.example.data.model.PlaylistItem
import com.example.data.model.WatchHistoryItem
import java.util.Collections

data class TvLauncherSyncOptions(
    val enabled: Boolean,
    val liveRowEnabled: Boolean,
    /** Row with the user's favourite live channels. */
    val favoritesRowEnabled: Boolean = true
)

data class TvLauncherSyncResult(
    val supported: Boolean,
    val watchNextCount: Int = 0,
    val recommendationCount: Int = 0,
    val liveCount: Int = 0,
    val favoritesCount: Int = 0,
    val message: String? = null
)

/**
 * Bridge between the app data and Android TV's TvProvider.
 *
 * TvProvider lives in the system, so a missing/broken provider must never
 * stop the app: every resolver call is wrapped, no WHERE clause is used (the
 * provider rejects them) and rows are reconciled by our own internal id.
 */
object TvLauncherSync {

    private const val TAG = "TvLauncherSync"
    private const val RECOMMENDATIONS_KEY = "recommendations"
    private const val LIVE_KEY = "live"
    private const val FAVORITES_KEY = "favorites"
    private const val CHANNEL_PREFIX = "${TvLauncherContent.ID_PREFIX}channel|"
    // Single source of truth: these are the exact ids TvLauncherContent writes.
    private const val WATCH_PREFIX = TvLauncherContent.CONTINUE_PREFIX
    private const val LEGACY_WATCH_PREFIX = "${TvLauncherContent.ID_PREFIX}watch|"
    private const val NEXT_PREFIX = TvLauncherContent.NEXT_PREFIX
    private const val RECOMMENDATION_PREFIX = TvLauncherContent.RECOMMENDATION_PREFIX
    private const val LIVE_PREFIX = "${TvLauncherContent.ID_PREFIX}live|"
    private const val FAVORITE_PREFIX = TvLauncherContent.FAVORITE_PREFIX
    private const val RECOMMENDATIONS_NAME = "Blooders TV · Recomendaciones"
    private const val LIVE_NAME = "Blooders TV · Canales en vivo"
    private const val FAVORITES_NAME = "Blooders TV · Canales favoritos"

    /**
     * Channels are created non-browsable (TvProvider default), so they only
     * appear on the home screen after requestChannelBrowsable(). The request is
     * a background system broadcast: ask once per channel and process to avoid
     * spamming the launcher on every content change.
     */
    private val browsableRequests = Collections.synchronizedSet(HashSet<Long>())

    /** Checked before any write. Cheap TV boxes may not ship TvProvider at all. */
    fun isSupported(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return try {
            context.contentResolver
                .query(TvContractCompat.Channels.CONTENT_URI, null, null, null, null)
                ?.use { true } ?: false
        } catch (t: Throwable) {
            Log.d(TAG, "TvProvider unavailable: ${t.message}")
            false
        }
    }

    /** Called from a background thread after content has been loaded. */
    fun sync(
        context: Context,
        history: List<WatchHistoryItem>,
        items: List<PlaylistItem>,
        favorites: Set<String>,
        options: TvLauncherSyncOptions,
        /** Vimeus/Unlimplay history, so web sources also reach the launcher. */
        webHistory: List<TvWebEntry> = emptyList(),
        /** Manual sync from Settings: ask the system again for every row. */
        forceChannelRequest: Boolean = false
    ): TvLauncherSyncResult = try {
        val app = context.applicationContext
        if (forceChannelRequest) {
            browsableRequests.clear()
            syncedDigests.clear()
        }
        if (!options.enabled) {
            syncedDigests.clear()
            clear(app)
            TvLauncherSyncResult(supported = isSupported(app), message = "Sincronización desactivada")
        } else if (!isSupported(app)) {
            TvLauncherSyncResult(supported = false, message = "Este dispositivo no expone TvProvider")
        } else {
            val recommendationsId = ensureChannel(
                app,
                RECOMMENDATIONS_KEY,
                RECOMMENDATIONS_NAME,
                "Películas, series y canales de Blooders TV"
            ) ?: throw IllegalStateException("No se pudo crear el canal de recomendaciones")
            val liveId = if (options.liveRowEnabled) {
                ensureChannel(
                    app,
                    LIVE_KEY,
                    LIVE_NAME,
                    "Canales en vivo de Blooders TV"
                )
            } else null
            val favoritesId = if (options.favoritesRowEnabled) {
                ensureChannel(
                    app,
                    FAVORITES_KEY,
                    FAVORITES_NAME,
                    "Tus canales de TV favoritos"
                )
            } else null

            val watchNext = linkedMapOf<String, ContentValues>()
            (TvLauncherContent.watchNext(history, items) +
                TvLauncherContent.webWatchNext(webHistory))
                .distinctBy { it.itemId }
                .forEach { draft ->
                    watchNextValues(app, draft)?.let { watchNext[draft.internalId] = it }
                }
            val recommendations = linkedMapOf<String, ContentValues>()
            (TvLauncherContent.recommendations(items, history) +
                TvLauncherContent.webRecommendations(webHistory))
                .distinctBy { it.itemId }
                .forEachIndexed { index, draft ->
                    previewValues(app, recommendationsId, draft, index)?.let {
                        recommendations[draft.internalId] = it
                    }
                }
            val live = linkedMapOf<String, ContentValues>()
            if (liveId != null) {
                TvLauncherContent.liveChannels(items).forEachIndexed { index, draft ->
                    previewValues(app, liveId, draft, index)?.let { live[draft.internalId] = it }
                }
            }
            val favoritePrograms = linkedMapOf<String, ContentValues>()
            if (favoritesId != null) {
                TvLauncherContent.favoriteLiveChannels(items, favorites)
                    .forEachIndexed { index, draft ->
                        previewValues(app, favoritesId, draft, index)?.let {
                            favoritePrograms[draft.internalId] = it
                        }
                    }
            }

            val resolver = app.contentResolver
            // Each table is reconciled only when its desired rows differ from
            // the last successful sync in this process. Toggling one setting
            // or a history update used to rewrite every recommendation, live
            // channel and favourite row even when their values were identical.
            val watchNextCount = reconcileIfChanged(
                cacheKey = "watch_next",
                scopeKey = null,
                desired = watchNext
            ) {
                reconcilePrograms(
                    context = app,
                    uri = TvContractCompat.WatchNextPrograms.CONTENT_URI,
                    internalIdColumn = TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
                    browsableColumn = TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE,
                    rowUri = { TvContractCompat.buildWatchNextProgramUri(it) },
                    desired = watchNext,
                    acceptedPrefixes = listOf(WATCH_PREFIX, LEGACY_WATCH_PREFIX, NEXT_PREFIX)
                ) { true }
            }
            val recommendationCount = reconcileIfChanged(
                cacheKey = "recommendations",
                scopeKey = recommendationsId,
                desired = recommendations
            ) {
                reconcilePrograms(
                    context = app,
                    uri = TvContractCompat.PreviewPrograms.CONTENT_URI,
                    internalIdColumn = TvContractCompat.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID,
                    browsableColumn = TvContractCompat.PreviewPrograms.COLUMN_BROWSABLE,
                    rowUri = { TvContractCompat.buildPreviewProgramUri(it) },
                    desired = recommendations,
                    acceptedPrefixes = listOf(RECOMMENDATION_PREFIX)
                ) { cursor ->
                    val channelIdx = cursor.getColumnIndex(TvContractCompat.PreviewPrograms.COLUMN_CHANNEL_ID)
                    channelIdx < 0 || cursor.getLong(channelIdx) == recommendationsId
                }
            }
            val liveCount = reconcileIfChanged(
                cacheKey = "live",
                scopeKey = liveId,
                desired = live
            ) {
                reconcilePrograms(
                    context = app,
                    uri = TvContractCompat.PreviewPrograms.CONTENT_URI,
                    internalIdColumn = TvContractCompat.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID,
                    browsableColumn = TvContractCompat.PreviewPrograms.COLUMN_BROWSABLE,
                    rowUri = { TvContractCompat.buildPreviewProgramUri(it) },
                    desired = live,
                    acceptedPrefixes = listOf(LIVE_PREFIX)
                ) { cursor ->
                    val channelIdx = cursor.getColumnIndex(TvContractCompat.PreviewPrograms.COLUMN_CHANNEL_ID)
                    channelIdx >= 0 && liveId != null && cursor.getLong(channelIdx) == liveId
                }
            }
            // If the live row was turned off, remove the rows we published before.
            if (liveId == null) pruneLiveRows(resolver)
            val favoritesCount = reconcileIfChanged(
                cacheKey = "favorites",
                scopeKey = favoritesId,
                desired = favoritePrograms
            ) {
                reconcilePrograms(
                    context = app,
                    uri = TvContractCompat.PreviewPrograms.CONTENT_URI,
                    internalIdColumn = TvContractCompat.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID,
                    browsableColumn = TvContractCompat.PreviewPrograms.COLUMN_BROWSABLE,
                    rowUri = { TvContractCompat.buildPreviewProgramUri(it) },
                    desired = favoritePrograms,
                    acceptedPrefixes = listOf(FAVORITE_PREFIX)
                ) { cursor ->
                    val channelIdx = cursor.getColumnIndex(TvContractCompat.PreviewPrograms.COLUMN_CHANNEL_ID)
                    channelIdx >= 0 && favoritesId != null && cursor.getLong(channelIdx) == favoritesId
                }
            }
            if (favoritesId == null) pruneRows(resolver, listOf(FAVORITE_PREFIX))
            Log.i(
                TAG,
                "Launcher sync: seguir viendo=$watchNextCount, " +
                    "recomendaciones=$recommendationCount, canales=$liveCount, " +
                    "favoritos=$favoritesCount"
            )

            TvLauncherSyncResult(
                supported = true,
                watchNextCount = watchNextCount,
                recommendationCount = recommendationCount,
                liveCount = liveCount,
                favoritesCount = favoritesCount,
                message = "Launcher actualizado"
            )
        }
    } catch (t: Throwable) {
        Log.w(TAG, "Sync failed: ${t.message}")
        TvLauncherSyncResult(supported = isSupported(context), message = "No se pudo sincronizar")
    }

    /**
     * Digest of the desired rows of each table as of the last successful sync
     * in this process, so an unchanged table is not reconciled again. Purely
     * in-memory: a new process always reconciles against the provider once.
     */
    private val syncedDigests = Collections.synchronizedMap(HashMap<String, String>())

    /**
     * Runs [reconcile] only when [desired] differs from the last synced rows
     * for [cacheKey] (scoped by [scopeKey], e.g. the channel id the rows belong
     * to). Returns the number of rows written, or 0 when the table was skipped.
     */
    private fun reconcileIfChanged(
        cacheKey: String,
        scopeKey: Any?,
        desired: Map<String, ContentValues>,
        reconcile: () -> Int
    ): Int {
        val digest = digestRows(scopeKey, desired)
        synchronized(syncedDigests) {
            if (syncedDigests[cacheKey] == digest) return 0
        }
        val written = reconcile()
        // A negative count means the provider query failed: keep the cache
        // empty so the next sync retries instead of assuming rows are fresh.
        if (written >= 0) {
            synchronized(syncedDigests) { syncedDigests[cacheKey] = digest }
        }
        return written.coerceAtLeast(0)
    }

    private fun digestRows(scopeKey: Any?, desired: Map<String, ContentValues>): String {
        val sb = StringBuilder(64 + desired.size * 48)
        sb.append(scopeKey).append('|').append(desired.size).append('|')
        for (id in desired.keys.sorted()) {
            sb.append(id).append('=')
            val values = desired.getValue(id)
            for (key in values.keySet().sorted()) {
                sb.append(key).append(':').append(values.get(key)).append(';')
            }
            sb.append('\n')
        }
        return sb.toString()
    }

    /** Removes every program we published, without touching other apps' rows. */
    fun clear(context: Context) {
        val app = context.applicationContext
        syncedDigests.clear()
        clearTable(
            resolver = app.contentResolver,
            uri = TvContractCompat.WatchNextPrograms.CONTENT_URI,
            internalIdColumn = TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
            rowUri = { TvContractCompat.buildWatchNextProgramUri(it) }
        )
        clearTable(
            resolver = app.contentResolver,
            uri = TvContractCompat.PreviewPrograms.CONTENT_URI,
            internalIdColumn = TvContractCompat.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID,
            rowUri = { TvContractCompat.buildPreviewProgramUri(it) }
        )
    }

    /** Explicit user action: asks the launcher to show the live channels row. */
    fun requestLiveRowBrowsable(context: Context): Boolean = try {
        val app = context.applicationContext
        val id = ensureChannel(
            app,
            LIVE_KEY,
            LIVE_NAME,
            "Canales en vivo de Blooders TV"
        ) ?: return false
        // Force a new request even if this process already asked during sync.
        browsableRequests.remove(id)
        requestBrowsable(app, id)
        true
    } catch (t: Throwable) {
        Log.w(TAG, "Channel request failed: ${t.message}")
        false
    }

    private fun watchNextValues(context: Context, draft: TvProgramDraft): ContentValues? {
        val intentUri = playIntentUri(context, draft.itemId) ?: return null
        return try {
            // A card without artwork is invisible on most launchers, so fall
            // back to the app icon when the playlist entry has no poster.
            val art = posterArtUri(context, draft)
            val builder = WatchNextProgram.Builder()
                .setTitle(draft.title)
                .setType(watchNextType(draft))
                .setWatchNextType(
                    if (draft.kind == TvProgramDraft.Kind.NEXT) {
                        TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT
                    } else {
                        TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
                    }
                )
                .setLastEngagementTimeUtcMillis(
                    draft.lastEngagementMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                )
                .setIntentUri(intentUri)
                .setInternalProviderId(draft.internalId)
                .setPosterArtUri(art)
                .setThumbnailUri(art)
                .setPosterArtAspectRatio(TvContractCompat.PreviewProgramColumns.ASPECT_RATIO_MOVIE_POSTER)
                .setThumbnailAspectRatio(TvContractCompat.PreviewProgramColumns.ASPECT_RATIO_16_9)
            draft.description?.let { builder.setDescription(it) }
            draft.season?.let { builder.setSeasonNumber(it) }
            draft.episode?.let { builder.setEpisodeNumber(it) }
            if (draft.durationMs > 0L) builder.setDurationMillis(draft.durationMs.toIntMillis())
            if (draft.kind == TvProgramDraft.Kind.CONTINUE && draft.positionMs > 0L) {
                builder.setLastPlaybackPositionMillis(draft.positionMs.toIntMillis())
            }
            builder.build().toContentValues()
        } catch (t: Throwable) {
            Log.w(TAG, "Watch Next row skipped: ${t.message}")
            null
        }
    }

    private fun previewValues(
        context: Context,
        channelId: Long,
        draft: TvProgramDraft,
        weight: Int
    ): ContentValues? {
        val intentUri = playIntentUri(context, draft.itemId) ?: return null
        return try {
            val art = posterArtUri(context, draft)
            val builder = PreviewProgram.Builder()
                .setChannelId(channelId)
                .setType(previewType(draft))
                .setTitle(draft.title)
                .setIntentUri(intentUri)
                .setInternalProviderId(draft.internalId)
                .setWeight(weight)
                .setPosterArtUri(art)
                .setThumbnailUri(art)
                .setPosterArtAspectRatio(
                    if (draft.kind == TvProgramDraft.Kind.LIVE) {
                        TvContractCompat.PreviewProgramColumns.ASPECT_RATIO_16_9
                    } else {
                        TvContractCompat.PreviewProgramColumns.ASPECT_RATIO_MOVIE_POSTER
                    }
                )
                .setThumbnailAspectRatio(TvContractCompat.PreviewProgramColumns.ASPECT_RATIO_16_9)
            draft.description?.let { builder.setDescription(it) }
            if (draft.kind == TvProgramDraft.Kind.LIVE) builder.setLive(true)
            builder.build().toContentValues()
        } catch (t: Throwable) {
            Log.w(TAG, "Preview row skipped: ${t.message}")
            null
        }
    }

    /** TvProvider stores millisecond positions as 32-bit integers. */
    private fun Long.toIntMillis(): Int = coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

    private fun watchNextType(draft: TvProgramDraft): Int =
        if (draft.kind == TvProgramDraft.Kind.NEXT || draft.seriesId != null) {
            TvContractCompat.WatchNextPrograms.TYPE_TV_EPISODE
        } else {
            TvContractCompat.WatchNextPrograms.TYPE_MOVIE
        }

    private fun previewType(draft: TvProgramDraft): Int = when (draft.kind) {
        TvProgramDraft.Kind.LIVE -> TvContractCompat.PreviewPrograms.TYPE_CHANNEL
        else -> TvContractCompat.PreviewPrograms.TYPE_MOVIE
    }

    private fun playIntentUri(context: Context, itemId: String): Uri? = try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(TvLauncherContent.playDeepLink(itemId)))
        intent.component = ComponentName(context, MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        Uri.parse(intent.toUri(Intent.URI_INTENT_SCHEME))
    } catch (t: Throwable) {
        Log.w(TAG, "Deep link skipped: ${t.message}")
        null
    }

    /**
     * Intent stored in the channel's app-link tile. It must open the app
     * normally: reusing an empty play deep link made the tile a dead end on
     * some launchers.
     */
    private fun appLinkIntentUri(context: Context): Uri? = try {
        val intent = Intent(Intent.ACTION_MAIN)
        intent.component = ComponentName(context, MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        Uri.parse(intent.toUri(Intent.URI_INTENT_SCHEME))
    } catch (t: Throwable) {
        Log.w(TAG, "App link skipped: ${t.message}")
        null
    }

    /**
     * Not every playlist entry has a logo. Launchers usually drop cards
     * without artwork, so the app icon is used as a last resort instead of
     * publishing an invisible row.
     */
    private fun posterArtUri(context: Context, draft: TvProgramDraft): Uri =
        safePosterUri(draft.posterUrl) ?: appIconUri(context)

    private fun appIconUri(context: Context): Uri =
        Uri.parse("android.resource://${context.packageName}/${R.mipmap.ic_launcher}")

    private fun safePosterUri(value: String?): Uri? {
        val url = value?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val valid = listOf("http://", "https://", "content://", "android.resource://", "file://")
            .any { url.startsWith(it, ignoreCase = true) }
        return if (valid) runCatching { Uri.parse(url) }.getOrNull() else null
    }

    /**
     * Makes a preview channel visible on the Android TV home screen.
     *
     * The TvProvider default for Channels.COLUMN_BROWSABLE is 0 and only
     * system apps may write that column, so this system request is the only
     * supported way for a normal app to publish a row.
     */
    private fun requestBrowsable(context: Context, channelId: Long) {
        if (!browsableRequests.add(channelId)) return
        try {
            TvContractCompat.requestChannelBrowsable(context, channelId)
            Log.i(TAG, "Requested browsable channel $channelId")
        } catch (t: Throwable) {
            browsableRequests.remove(channelId)
            Log.w(TAG, "Browsable request failed: ${t.message}")
        }
    }

    private fun ensureChannel(
        context: Context,
        key: String,
        displayName: String,
        description: String
    ): Long? {
        val resolver = context.contentResolver
        val internalId = "$CHANNEL_PREFIX$key"
        var existingId: Long? = null
        var existingBrowsable = false
        try {
            resolver.query(
                TvContractCompat.Channels.CONTENT_URI,
                arrayOf(
                    BaseColumns._ID,
                    TvContractCompat.Channels.COLUMN_INTERNAL_PROVIDER_ID,
                    TvContractCompat.Channels.COLUMN_BROWSABLE
                ),
                null,
                null,
                null
            )?.use { c ->
                val internalIdx = c.getColumnIndex(TvContractCompat.Channels.COLUMN_INTERNAL_PROVIDER_ID)
                val idIdx = c.getColumnIndex(BaseColumns._ID)
                val browsableIdx = c.getColumnIndex(TvContractCompat.Channels.COLUMN_BROWSABLE)
                if (internalIdx >= 0 && idIdx >= 0) {
                    while (c.moveToNext()) {
                        if (c.getString(internalIdx) == internalId) {
                            existingId = c.getLong(idIdx)
                            existingBrowsable = browsableIdx >= 0 && c.getInt(browsableIdx) != 0
                            break
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Channel query failed: ${t.message}")
        }
        // Channels from 3.01/3.02 still exist with browsable = 0: request the
        // system to show them instead of recreating them (that would lose the
        // user's launcher preferences).
        existingId?.let { id ->
            if (!existingBrowsable) requestBrowsable(context, id)
            return id
        }

        val appLink = appLinkIntentUri(context) ?: return null
        return try {
            val values = Channel.Builder()
                .setType(TvContractCompat.Channels.TYPE_PREVIEW)
                .setDisplayName(displayName)
                .setDescription(description)
                .setAppLinkText("Abrir Blooders TV")
                .setAppLinkIntentUri(appLink)
                .setInternalProviderId(internalId)
                .build()
                .toContentValues()
            val uri = resolver.insert(TvContractCompat.Channels.CONTENT_URI, values) ?: return null
            val id = ContentUris.parseId(uri)
            try {
                val icon = BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher)
                if (icon != null) ChannelLogoUtils.storeChannelLogo(context, id, icon)
            } catch (t: Throwable) {
                Log.d(TAG, "Channel logo skipped: ${t.message}")
            }
            requestBrowsable(context, id)
            id
        } catch (t: Throwable) {
            Log.w(TAG, "Channel insert failed: ${t.message}")
            null
        }
    }

    /**
     * TvProvider forbids WHERE clauses, so ownership and the "user hid this
     * card" flag are checked locally. Hidden cards are never rewritten: the
     * launcher removes them and the app must not put them back.
     */
    private fun reconcilePrograms(
        context: Context,
        uri: Uri,
        internalIdColumn: String,
        browsableColumn: String,
        rowUri: (Long) -> Uri,
        desired: Map<String, ContentValues>,
        acceptedPrefixes: List<String>,
        inScope: (Cursor) -> Boolean
    ): Int {
        val resolver = context.contentResolver
        val existing = LinkedHashMap<String, Uri>()
        val hidden = HashSet<String>()
        try {
            resolver.query(uri, null, null, null, null)?.use { c ->
                val internalIdx = c.getColumnIndex(internalIdColumn)
                val idIdx = c.getColumnIndex(BaseColumns._ID)
                val browsableIdx = c.getColumnIndex(browsableColumn)
                if (internalIdx < 0 || idIdx < 0) return@use
                while (c.moveToNext()) {
                    val internalId = c.getString(internalIdx) ?: continue
                    if (acceptedPrefixes.none { internalId.startsWith(it) }) continue
                    if (!inScope(c)) continue
                    if (browsableIdx >= 0 && c.getInt(browsableIdx) == 0) {
                        hidden += internalId
                        continue
                    }
                    existing[internalId] = rowUri(c.getLong(idIdx))
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Program query failed: ${t.message}")
            return 0
        }

        var count = 0
        for ((internalId, programUri) in existing) {
            val values = desired[internalId]
            if (values == null) {
                try { resolver.delete(programUri, null, null) } catch (_: Throwable) {}
            } else {
                try {
                    resolver.update(programUri, values, null, null)
                    count++
                } catch (t: Throwable) {
                    Log.w(TAG, "Program update failed: ${t.message}")
                }
            }
        }
        for ((internalId, values) in desired) {
            if (internalId in existing || internalId in hidden) continue
            try {
                resolver.insert(uri, values) ?: continue
                count++
            } catch (t: Throwable) {
                Log.w(TAG, "Program insert failed: ${t.message}")
            }
        }
        return count
    }

    private fun clearTable(
        resolver: ContentResolver,
        uri: Uri,
        internalIdColumn: String,
        rowUri: (Long) -> Uri,
        prefixes: List<String> = listOf(TvLauncherContent.ID_PREFIX)
    ) {
        val toDelete = ArrayList<Uri>()
        try {
            resolver.query(uri, null, null, null, null)?.use { c ->
                val internalIdx = c.getColumnIndex(internalIdColumn)
                val idIdx = c.getColumnIndex(BaseColumns._ID)
                if (internalIdx < 0 || idIdx < 0) return@use
                while (c.moveToNext()) {
                    val internalId = c.getString(internalIdx) ?: continue
                    if (prefixes.none { internalId.startsWith(it) }) continue
                    toDelete += rowUri(c.getLong(idIdx))
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Clear query failed: ${t.message}")
            return
        }
        toDelete.forEach { uri ->
            try { resolver.delete(uri, null, null) } catch (_: Throwable) {}
        }
    }

    private fun pruneRows(resolver: ContentResolver, prefixes: List<String>) = clearTable(
        resolver = resolver,
        uri = TvContractCompat.PreviewPrograms.CONTENT_URI,
        internalIdColumn = TvContractCompat.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID,
        rowUri = { TvContractCompat.buildPreviewProgramUri(it) },
        prefixes = prefixes
    )

    private fun pruneLiveRows(resolver: ContentResolver) = pruneRows(resolver, listOf(LIVE_PREFIX))
}
