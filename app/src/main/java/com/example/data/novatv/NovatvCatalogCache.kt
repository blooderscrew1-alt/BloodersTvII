package com.example.data.novatv

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Caché en memoria (5 min) de las filas del catálogo VOD de Magis. */
object NovatvCatalogCache {

    private const val TTL_MS = 5 * 60 * 1000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val states = mutableMapOf<String, MutableStateFlow<NovatvCatalogUiState>>()

    private fun flowFor(root: String): MutableStateFlow<NovatvCatalogUiState> =
        states.getOrPut(root) { MutableStateFlow(NovatvCatalogUiState()) }

    fun state(root: String): StateFlow<NovatvCatalogUiState> = flowFor(root).asStateFlow()

    @Synchronized
    fun ensureLoaded(context: Context, root: String, force: Boolean = false) {
        val app = context.applicationContext
        Novatv.init(app)
        val flow = flowFor(root)
        val fresh = System.currentTimeMillis() - flow.value.loadedAt < TTL_MS
        if (!force && fresh && flow.value.rows.isNotEmpty()) return
        if (flow.value.isLoading) return

        // Conserva las filas visibles mientras se refresca: vaciarlas obligaba
        // a recomponer toda la pantalla con esqueletos y, si la red fallaba,
        // el catálogo desaparecía hasta el siguiente intento.
        flow.value = flow.value.copy(
            rows = flow.value.rows,
            isLoading = true,
            error = null
        )

        scope.launch {
            try {
                val rows = Novatv.rows(root, 1)
                if (rows.isEmpty()) {
                    flow.value = flow.value.copy(
                        rows = emptyList(),
                        isLoading = false,
                        error = "Magis no devolvió contenido en este momento.",
                        loadedAt = System.currentTimeMillis()
                    )
                } else {
                    flow.value = NovatvCatalogUiState(
                        rows = rows,
                        isLoading = false,
                        error = null,
                        loadedAt = System.currentTimeMillis()
                    )
                }
            } catch (e: Throwable) {
                // No se toca loadedAt: si había filas en caché siguen siendo
                // válidas y el siguiente ensureLoaded reintenta el refresco.
                flow.value = flow.value.copy(
                    rows = flow.value.rows,
                    isLoading = false,
                    error = e.message?.takeIf { it.isNotBlank() }
                        ?: "No se pudo cargar el catálogo de Magis."
                )
            }
        }
    }

    @Synchronized
    fun invalidate() {
        states.values.forEach { it.value = NovatvCatalogUiState() }
    }
}
