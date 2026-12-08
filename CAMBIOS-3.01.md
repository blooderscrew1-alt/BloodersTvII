# Blooders TV II · 3.01

## Sincronización con el launcher de Android TV

- **Seguir viendo:** el historial se publica en el canal del sistema *Play Next* / *Watch Next* (`WatchNextPrograms`) con tipo `CONTINUE` y la posición real de reproducción.
- **Siguiente capítulo:** para las series, se añade una tarjeta `NEXT` con el siguiente episodio de la temporada, usando el agrupador ya existente de `IptvSeriesGrouping`.
- **Recomendaciones:** se crea el canal por defecto «Blooders TV · Recomendaciones» con hasta 20 títulos. Prioriza favoritos y títulos relacionados con series vistas recientemente; excluye contenido adulto, bloqueado u oculto.
- **Canales de TV:** opcionalmente se crea una segunda fila «Blooders TV · Canales en vivo» con hasta 20 canales ordenados por número. El botón *Añadir fila* pide al launcher que la muestre.
- **Deep links:** cada tarjeta abre la app con `blooderstv://play?id=...` dirigido explícitamente a `MainActivity`; la app espera a que cargue el historial y reproduce el elemento real (incluidos los embeds).

## Ajustes nuevos

- Ajustes → General → **Sincronización con launcher de TV**:
  - Activar/desactivar la sincronización (al desactivarla se retiran las tarjetas publicadas por la app).
  - Activar/desactivar la fila de canales de TV.
  - **Sincronizar ahora** y **Añadir fila**.

## Compatibilidad y seguridad

- `minSdk` sigue en 24; la sincronización solo se activa en Android TV con API 26+ y TvProvider disponible. En otros dispositivos no se escribe nada.
- Único permiso nuevo: `com.android.providers.tv.permission.WRITE_EPG_DATA`. Se eliminó el obsoleto `READ_EPG_DATA` que añadía la librería.
- No se añadieron activities, receivers, servicios ni intent-filters nuevos: se mantiene el manifiesto de la versión 2.99. Las tarjetas usan intents explícitos, por lo que no hace falta un filtro de URL.
- Firma idéntica a 2.99: solo v2, mismo certificado (`d174d083…f0322`). Sin v1 ni v3.
- Sin cambios en el reproductor, listas, proveedores, controles remotos ni interfaz existente.

## Verificación

- `testDebugUnitTest`: **45 pruebas, 0 fallos** (38 anteriores + 7 nuevas de selección de contenido del launcher).
- `assembleRelease`: correcto. `aapt2 dump badging`: `versionCode=104`, `versionName=3.01`, paquete `com.aistudio.blooderstv.kjmnqx`.
- `apksigner verify`: v2 = `true`, v1 = `false`, v3 = `false`.
- Componentes del manifiesto idénticos a 2.99 (3 activities, 1 provider, 1 receiver).

APK: `BloodersTvII-3.01.apk`
