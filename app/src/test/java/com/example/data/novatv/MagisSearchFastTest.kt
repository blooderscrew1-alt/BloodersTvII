package com.example.data.novatv

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.novatv.connectors.ConnectorHub
import com.example.data.novatv.connectors.MagisConnector
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Búsqueda rápida de Magis: interruptores respetados y búsqueda "search"
 * (resto de conectores desactivados) sin bloqueos ni esperas de red.
 */
@RunWith(RobolectricTestRunner::class)
class MagisSearchFastTest {
    private lateinit var store: NovatvConfigStore

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Novatv.init(app)
        store = Novatv.config(app)
        store.setConnectorEnabled("magis", true)
    }

    @After
    fun tearDown() {
        store.setConnectorEnabled("magis", true)
        MagisConnector.resetForTests()
    }

    private fun allOff(): JSONObject = JSONObject().apply {
        for (id in listOf("magis", "bundled", "moviezone", "archive", "xtream", "api", "addon")) {
            put(id, false)
        }
    }

    @Test
    fun searchMagisRespectsDisabledSwitch() {
        store.setConnectorEnabled("magis", false)
        assertTrue(Novatv.searchMagis("avatar").isEmpty())
    }

    @Test
    fun searchMagisHubRespectsDisabledSwitch() {
        val payload = JSONObject().put("query", "avatar").put("connectors", allOff())
        val res = ConnectorHub.call("searchMagis", payload)
        assertEquals(0, res.getJSONArray("items").length())
    }

    @Test
    fun fullSearchWithConnectorsOffReturnsEmptyFast() {
        val payload = JSONObject()
            .put("query", "avatar")
            .put("value", "avatar")
            .put("connectors", allOff())
        val t0 = System.currentTimeMillis()
        val res = ConnectorHub.call("search", payload)
        val ms = System.currentTimeMillis() - t0
        assertEquals(0, res.getJSONArray("items").length())
        assertTrue("search tardó ${ms}ms", ms < 3000)
    }

    @Test
    fun emptyQueryDoesNotHitNetwork() {
        assertTrue(Novatv.searchMagis("").isEmpty())
        assertTrue(Novatv.search("a").isEmpty())
        val res = MagisConnector.search("   ")
        assertEquals(0, res.getJSONArray("items").length())
    }
}
