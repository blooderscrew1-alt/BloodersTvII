package com.example.data.player

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class AmbilightFixTest {

    @Test
    @Config(sdk = [33])
    fun `android 13 keeps the texture fix available`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("blooders_tv_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean("ambilight_fix", true).commit()
        assertTrue(AmbilightFix.isSupported())
        assertTrue(AmbilightFix.isEnabled(context))
        AmbilightFix.migrateIfUnsupported(context)
        assertTrue(AmbilightFix.isEnabled(context))
    }

    @Test
    @Config(sdk = [34])
    fun `android 14 disables the texture fix and clears a stored true`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("blooders_tv_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("ambilight_fix", true).commit()
        assertFalse(AmbilightFix.isSupported())
        assertFalse(AmbilightFix.isEnabled(context))
        AmbilightFix.migrateIfUnsupported(context)
        assertFalse(prefs.getBoolean("ambilight_fix", false))
        assertFalse(AmbilightFix.isEnabled(context))
    }
}
