package com.example.data.update

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.example.BuildConfig
import com.example.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UpdateLogicTest {

    // ---------------------------------------------------------------- manifest

    @Test
    fun `manifest parses a published version`() {
        val json = """
            {
              "versionCode": 134,
              "versionName": "3.31",
              "apkUrl": "https://github.com/blooderscrew1-alt/BloodersTvII/raw/main/dist/BloodersTv-II-v3.31.apk",
              "sha256": "0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF",
              "sizeBytes": 12850000,
              "notes": "Mejoras de fluidez"
            }
        """.trimIndent()

        val info = UpdateLogic.parseManifest(json)

        assertNotNull(info)
        assertEquals(134L, info!!.versionCode)
        assertEquals("3.31", info.versionName)
        assertEquals(12850000L, info.sizeBytes)
        assertEquals(64, info.sha256.length)
        assertEquals(info.sha256.lowercase(), info.sha256)
        assertEquals("Mejoras de fluidez", info.notes)
    }

    @Test
    fun `manifest resolves relative and blob urls to raw github`() {
        val relative = UpdateLogic.parseManifest(
            """
            {"versionCode":134,"versionName":"3.31","apkUrl":"dist/BloodersTv-II-v3.31.apk",
             "sha256":"${"a".repeat(64)}"}
            """.trimIndent()
        )
        assertNotNull(relative)
        assertEquals(
            "https://raw.githubusercontent.com/blooderscrew1-alt/BloodersTvII/main/dist/BloodersTv-II-v3.31.apk",
            relative!!.apkUrl
        )

        val blob = UpdateLogic.parseManifest(
            """
            {"versionCode":134,"versionName":"3.31",
             "apkUrl":"https://github.com/blooderscrew1-alt/BloodersTvII/blob/main/dist/BloodersTv-II-v3.31.apk",
             "sha256":"${"b".repeat(64)}"}
            """.trimIndent()
        )
        assertNotNull(blob)
        assertEquals(
            "https://raw.githubusercontent.com/blooderscrew1-alt/BloodersTvII/main/dist/BloodersTv-II-v3.31.apk",
            blob!!.apkUrl
        )
    }

    @Test
    fun `manifest without hash or with broken json is rejected`() {
        assertNull(
            UpdateLogic.parseManifest(
                """{"versionCode":134,"versionName":"3.31","apkUrl":"dist/a.apk"}"""
            )
        )
        assertNull(
            UpdateLogic.parseManifest(
                """{"versionCode":134,"versionName":"3.31","apkUrl":"dist/a.apk","sha256":"abc"}"""
            )
        )
        assertNull(UpdateLogic.parseManifest("no es json"))
        assertNull(UpdateLogic.parseManifest(""))
    }

    // ----------------------------------------------------------------- release

    @Test
    fun `release fallback uses apk asset and its sha256 digest`() {
        val json = """
            {
              "tag_name": "v3.31",
              "body": "Notas de la release",
              "assets": [
                {"name": "BloodersTv-II-v3.31.apk", "browser_download_url": "https://github.com/blooderscrew1-alt/BloodersTvII/releases/download/v3.31/BloodersTv-II-v3.31.apk", "digest": "sha256:${"c".repeat(64)}", "size": 12850000}
              ]
            }
        """.trimIndent()

        val info = UpdateLogic.parseRelease(json)

        assertNotNull(info)
        assertEquals("3.31", info!!.versionName)
        assertEquals("c".repeat(64), info.sha256)
        assertEquals(12850000L, info.sizeBytes)
        assertEquals("Notas de la release", info.notes)
    }

    @Test
    fun `release fallback skips apk assets without digest`() {
        val json = """
            {
              "tag_name": "v3.31",
              "assets": [
                {"name": "BloodersTv-II-v3.31.apk", "browser_download_url": "https://example.com/a.apk", "size": 10},
                {"name": "BloodersTv-II-v3.31.apk.sha256", "browser_download_url": "https://example.com/a.sha256", "digest": "sha256:${"d".repeat(64)}"}
              ]
            }
        """.trimIndent()

        assertNull(UpdateLogic.parseRelease(json))
    }

    // ---------------------------------------------------------------- versions

    @Test
    fun `version comparison is numeric and falls back to version code`() {
        assertTrue(UpdateLogic.isNewer("3.30", 133, "3.29", 132))
        assertTrue(UpdateLogic.isNewer("3.100", 0, "3.99", 0))
        assertFalse(UpdateLogic.isNewer("3.29", 132, "3.29", 132))
        assertFalse(UpdateLogic.isNewer("3.28", 131, "3.29", 132))
        // Mismo nombre de versión: decide el versionCode.
        assertTrue(UpdateLogic.isNewer("3.30", 134, "3.30", 133))
        assertFalse(UpdateLogic.isNewer("3.30", 132, "3.30", 133))
        assertTrue(UpdateLogic.isNewer("v3.30", 0, "3.29", 0))
    }

    @Test
    fun `compare version names handles missing components`() {
        assertEquals(0, UpdateLogic.compareVersionNames("3.30", "3.30.0"))
        assertTrue(UpdateLogic.compareVersionNames("3.30.1", "3.30") > 0)
        assertTrue(UpdateLogic.compareVersionNames("3.9", "3.10") < 0)
    }

    // ---------------------------------------------------------- file provider

    @Test
    fun `file provider is registered private with the update paths metadata`() {
        // FileProvider.getUriForFile usa '/' internamente y no es fiable en
        // pruebas JVM sobre Windows; aquí se valida el manifiesto fusionado y
        // que el recurso XML de rutas esté enlazado al provider.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val authority = "${BuildConfig.APPLICATION_ID}.fileprovider"
        val info = context.packageManager.resolveContentProvider(
            authority,
            PackageManager.GET_META_DATA
        )

        assertNotNull(info)
        assertEquals(authority, info!!.authority)
        assertFalse(info.exported)
        assertTrue(info.grantUriPermissions)
        assertEquals(
            R.xml.file_paths,
            info.metaData?.getInt("android.support.FILE_PROVIDER_PATHS")
        )
    }
}
