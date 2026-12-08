package com.example.data.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Secondary player chosen by the user (XPlayer, VLC, MX Player, Kodi...).
 *
 * The app never launches a video while the user is only *choosing* an app: the
 * picker in Ajustes lists installed players and stores the selection. The
 * stream is opened later, from the "Otra app" button of the player.
 *
 * The old implementation used Android's chooser with a sample URL, which both
 * launched that fake video when the user picked an app and hid players that do
 * not declare HTTP support. This version queries the installed apps directly.
 */
object ExternalPlayerManager {

    data class SelectedPlayer(
        val packageName: String,
        val label: String,
        /** Flattened ComponentName of the video activity, when known. */
        val component: String? = null,
        /**
         * True when the app must only be used from the explicit "Otra app"
         * button. Automatic fallbacks (MP2 audio, source errors) stay in-app.
         */
        val manualOnly: Boolean = false
    )

    private const val PREFS = "blooders_tv_prefs"
    private const val KEY_PACKAGE = "external_player_package"
    private const val KEY_LABEL = "external_player_label"
    private const val KEY_COMPONENT = "external_player_component"
    private const val KEY_MANUAL_ONLY = "external_player_manual_only"

    /**
     * Players that are frequently installed on TV boxes. They are added to the
     * list even when their manifest does not advertise a video MIME for HTTP
     * (XPlayer, for example, is sometimes only listed for content/file URIs).
     */
    private val KNOWN_PLAYER_PACKAGES = listOf(
        "video.player.videoplayer",
        "org.videolan.vlc",
        "com.mxtech.videoplayer.ad",
        "com.mxtech.videoplayer.pro",
        "com.brouken.player",
        "is.xyz.mpv",
        "org.xbmc.kodi",
        "com.kmplayer",
        "com.google.android.videos"
    )

    private val _selection = MutableStateFlow<SelectedPlayer?>(null)
    private var loaded = false

    /** Flow used by Settings so the card updates as soon as an app is picked. */
    fun selection(context: Context): StateFlow<SelectedPlayer?> {
        if (!loaded) {
            synchronized(this) {
                if (!loaded) {
                    _selection.value = read(context.applicationContext)
                    loaded = true
                }
            }
        }
        return _selection.asStateFlow()
    }

    fun displayName(context: Context): String {
        val selected = selection(context).value ?: return "Preguntar siempre"
        return if (selected.manualOnly) "${selected.label} (manual)" else selected.label
    }

    fun hasSavedPlayer(context: Context): Boolean = selection(context).value != null

    private fun read(context: Context): SelectedPlayer? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pkg = prefs.getString(KEY_PACKAGE, null)?.takeIf { it.isNotBlank() }
            ?: return null
        if (!isInstalled(context, pkg)) {
            clear(context)
            return null
        }
        val label = prefs.getString(KEY_LABEL, null)?.takeIf { it.isNotBlank() }
            ?: resolvePackageLabel(context, pkg)
        return SelectedPlayer(
            packageName = pkg,
            label = label,
            component = prefs.getString(KEY_COMPONENT, null),
            manualOnly = prefs.getBoolean(KEY_MANUAL_ONLY, false)
        )
    }

    private fun isInstalled(context: Context, packageName: String): Boolean = try {
        context.packageManager.getApplicationInfo(packageName, 0)
        true
    } catch (_: Throwable) {
        false
    }

    fun save(context: Context, player: SelectedPlayer) {
        val appContext = context.applicationContext
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_PACKAGE, player.packageName)
            putString(KEY_LABEL, player.label)
            putBoolean(KEY_MANUAL_ONLY, player.manualOnly)
            if (player.component.isNullOrBlank()) {
                remove(KEY_COMPONENT)
            } else {
                putString(KEY_COMPONENT, player.component)
            }
        }
        _selection.value = player
        loaded = true
    }

    /**
     * Advanced path: the user types a package name that the picker did not
     * list. The label and the launch activity are resolved from the package.
     */
    fun savePackage(
        context: Context,
        packageName: String,
        manualOnly: Boolean = false
    ): SelectedPlayer? {
        val pkg = packageName.trim()
        if (pkg.isBlank() || !isInstalled(context, pkg)) return null
        val player = SelectedPlayer(
            packageName = pkg,
            label = resolvePackageLabel(context, pkg),
            component = launchComponent(context, pkg)?.flattenToString(),
            manualOnly = manualOnly
        )
        save(context, player)
        return player
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            remove(KEY_PACKAGE)
            remove(KEY_LABEL)
            remove(KEY_COMPONENT)
        }
        _selection.value = null
        loaded = true
    }

    /**
     * Installed apps that can open a video. The query is repeated with a few
     * intent shapes because some players only register a video MIME, others
     * only HTTP(s), others only content/file URIs.
     */
    fun installedPlayers(context: Context): List<SelectedPlayer> {
        val resolved = context.applicationContext
        val pm = resolved.packageManager
        val found = LinkedHashMap<String, SelectedPlayer>()

        val probes = listOf(
            Intent(Intent.ACTION_VIEW).apply { type = "video/*" },
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/video.mp4"))
                .apply { type = "video/*" },
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/live.m3u8"))
                .apply { type = "video/*" },
            Intent(Intent.ACTION_VIEW, Uri.parse("content://media/external/video/1"))
                .apply { type = "video/*" },
            Intent(Intent.ACTION_VIEW, Uri.parse("file:///sdcard/video.mp4"))
                .apply { type = "video/*" }
        )

        for (probe in probes) {
            val activities = try {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(probe, 0)
            } catch (_: Throwable) {
                emptyList()
            }
            for (info in activities) {
                val activity = info.activityInfo ?: continue
                val pkg = activity.packageName ?: continue
                if (pkg == resolved.packageName) continue
                if (found.containsKey(pkg)) continue
                val label = try {
                    info.loadLabel(pm).toString()
                } catch (_: Throwable) {
                    pkg
                }.ifBlank { pkg }
                found[pkg] = SelectedPlayer(
                    packageName = pkg,
                    label = label,
                    component = ComponentName(pkg, activity.name).flattenToString()
                )
            }
        }

        // Always offer known players that are installed, even when their
        // filters do not match any of the probes above.
        for (pkg in KNOWN_PLAYER_PACKAGES) {
            if (pkg == resolved.packageName || found.containsKey(pkg)) continue
            if (!isInstalled(resolved, pkg)) continue
            found[pkg] = SelectedPlayer(
                packageName = pkg,
                label = resolvePackageLabel(resolved, pkg),
                component = launchComponent(resolved, pkg)?.flattenToString()
            )
        }

        return found.values.sortedBy { it.label.lowercase() }
    }

    private fun resolvePackageLabel(context: Context, packageName: String): String {
        val pm = context.packageManager
        return try {
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        } catch (_: Throwable) {
            packageName.substringAfterLast('.')
        }
    }

    /**
     * An activity that can receive the stream. Prefers the activity that
     * handles ACTION_VIEW for video; falls back to the launcher activity.
     */
    private fun launchComponent(context: Context, packageName: String): ComponentName? {
        val pm = context.packageManager
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/video.mp4"))
            .apply { type = "video/*" }
        val activities = try {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(probe, 0)
        } catch (_: Throwable) {
            emptyList()
        }
        activities.firstOrNull { it.activityInfo?.packageName == packageName }
            ?.let { return ComponentName(packageName, it.activityInfo.name) }
        return try {
            pm.getLaunchIntentForPackage(packageName)?.component
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Opens the saved player.
     *
     * [manual] must be true only for an explicit user action ("Otra app",
     * "Abrir en otra app"). When the saved player is in manual mode, automatic
     * fallbacks (MP2 audio, source errors) stay inside the app instead of
     * jumping to the external player.
     *
     * Without a saved player, Android's chooser is shown (and nothing is
     * persisted: that is what the Settings picker is for). Each launch variant
     * is tried because some players only accept a concrete MIME, others only
     * the data URI.
     */
    fun open(
        context: Context,
        url: String,
        title: String = "Video",
        forceChooser: Boolean = false,
        manual: Boolean = false
    ) {
        if (url.isBlank()) return
        val selected = selection(context).value
        if (!forceChooser && selected != null) {
            if (selected.manualOnly && !manual) {
                // Manual-only mode: never launch the external app by itself.
                return
            }
            val attempts = buildAttempts(context, selected, url, title)
            for (attempt in attempts) {
                if (start(context, attempt)) return
            }
            Toast.makeText(
                context,
                "«${selected.label}» no puede abrir este enlace. Se mostrará el menú de apps.",
                Toast.LENGTH_LONG
            ).show()
        }
        chooser(context, url, title)
    }

    private fun buildAttempts(
        context: Context,
        player: SelectedPlayer,
        url: String,
        title: String
    ): List<Intent> {
        val attempts = ArrayList<Intent>(4)
        val component = player.component
            ?.let { runCatching { ComponentName.unflattenFromString(it) }.getOrNull() }
            ?: launchComponent(context, player.packageName)
        val mimes = listOf("video/*", null, "*/*")
        for (mime in mimes) {
            val intent = viewIntent(url, title, mime)
            if (component != null) {
                intent.component = component
            } else {
                intent.setPackage(player.packageName)
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            attempts += intent
        }
        return attempts
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: Throwable) {
        false
    }

    private fun chooser(context: Context, url: String, title: String) {
        val target = viewIntent(url, title, "video/*")
        val chooser = Intent.createChooser(target, "Abrir con")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(chooser)
        } catch (_: Throwable) {
            // Last resort: a data-only intent matches players that do not
            // publish a MIME type at all.
            val bare = viewIntent(url, title, null)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(Intent.createChooser(bare, "Abrir con")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Throwable) {
                Toast.makeText(
                    context,
                    "No hay reproductores instalados. Instala uno (XPlayer, VLC, MX Player...)",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun viewIntent(url: String, title: String, mimeType: String?): Intent {
        val uri = Uri.parse(url)
        return if (mimeType.isNullOrBlank()) {
            Intent(Intent.ACTION_VIEW, uri)
        } else {
            Intent(Intent.ACTION_VIEW).apply { setDataAndType(uri, mimeType) }
        }.apply {
            putExtra(Intent.EXTRA_TITLE, title)
            putExtra("title", title)
            putExtra("filename", title)
            clipData = android.content.ClipData.newRawUri(title, uri)
        }
    }
}
