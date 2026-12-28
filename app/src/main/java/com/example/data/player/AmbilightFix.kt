package com.example.data.player

import android.content.Context
import android.os.Build

/**
 * "Fix Ambilight / captura de pantalla": the players draw the video through a
 * TextureView so capture apps (Hyperion, Ambilight ESP32, Hue Stream...) can
 * read the image instead of a black rectangle.
 *
 * On Android 14+ (API 34+) HWUI's OpenGL backend aborts with
 * "Invalid GrBackendFormat. GrBackendApi==1, AHardwareBuffer_Format==21" when
 * the TextureView layer receives the hardware decoder's YUV hardware buffers
 * (reproduced on the RK3576 / H96 Max M9S Android 14 box: the app closed
 * itself a few seconds after starting native playback, and the video went
 * black behind dialogs). SurfaceView does not go through HWUI, so the fix is
 * limited to Android 13 and older and the players always use SurfaceView on
 * Android 14+.
 */
object AmbilightFix {
    private const val PREFS = "blooders_tv_prefs"
    private const val KEY = "ambilight_fix"

    /** TextureView playback is only safe before Android 14. */
    fun isSupported(): Boolean = Build.VERSION.SDK_INT < 34

    /** Effective state used by the players: never true on Android 14+. */
    fun isEnabled(context: Context): Boolean =
        isSupported() && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY, false)

    /**
     * Turns off a "true" saved by older versions on Android 14+, so the
     * settings screen and the players agree with what is really used.
     */
    fun migrateIfUnsupported(context: Context) {
        if (isSupported()) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY, false)) {
            prefs.edit().putBoolean(KEY, false).apply()
        }
    }
}
