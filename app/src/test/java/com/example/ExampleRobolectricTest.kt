package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("BloodersTv II", appName)
  }

  @Test
  fun `launch MainActivity`() {
    val controller = org.robolectric.Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      org.junit.Assert.assertNotNull(controller.get())
    } finally {
      // Destroy the activity so its Compose/effect coroutines do not leak into
      // the next Robolectric tests (they keep the main looper busy and break
      // Compose UI tests that wait for idle).
      controller.pause().stop().destroy()
    }
  }

  @Test
  fun `repository starts empty without default channels or playlists`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = com.example.data.repository.IptvRepository(context)
    assertEquals(0, repo.playlists.value.size)
    assertEquals(0, repo.items.value.size)
    assertEquals(0, repo.history.value.size)
  }
}
