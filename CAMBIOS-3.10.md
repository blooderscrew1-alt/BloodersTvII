# 3.10 — Modo “Manualmente” para el reproductor externo

## Nuevo
En **Ajustes → Reproductor externo secundario** ahora hay tres opciones:

| Opción | Comportamiento |
|---|---|
| **Elegir reproductor** | La app guardada se usa de forma automática, también cuando el reproductor interno falla (audio MP2 o error de fuente). |
| **Manualmente** | La app guardada **solo** se abre al pulsar **«Otra app»** en la pantalla completa. Los fallos automáticos se quedan dentro de la app. |
| **Preguntar siempre** | Se muestra el menú de apps en cada apertura; no se guarda ninguna. |

El estado se muestra bajo los botones:
- `XPlayer · automático`
- `XPlayer · solo al pulsar «Otra app»`
- `Preguntar siempre`

## Implementación
- `SelectedPlayer` guarda `manualOnly` (`external_player_manual_only`).
- `ExternalPlayerManager.open(..., manual: Boolean = false)`:
  - si la selección es manual y la llamada **no** es manual, no lanza nada
    (fallback automático de `SmartPlayerManager` / audio MP2);
  - si es manual y la llamada viene del botón, abre la app guardada.
- El selector de apps reutiliza el diálogo existente, con un aviso amarillo
  cuando se está eligiendo para el modo manual.
- Las aperturas explícitas pasan `manual = true`:
  - botón «Otra app» de `FullscreenPlayerScreen`;
  - botón externo y diálogo de compartir de `NativeHlsActivity`;
  - «Abrir en otra app» del panel de error;
  - `VideoShareDialog`.
- El fallback automático de audio MP2/errores no cambia: sigue usando la app
  solo en modo automático.

## Verificación
- 2 pruebas nuevas del modo manual/automático (persistencia y etiqueta).
- `testDebugUnitTest` y `assembleRelease` ejecutados.
- APK firmado solo v2 con el mismo certificado que 2.95–3.09.
