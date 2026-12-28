# 3.38 - Corrección del cierre espontáneo del reproductor nativo en Android 14+

## Causa encontrada en el box RK3576 (Android 14)

- Con el ajuste **Fix Ambilight / Captura de Pantalla** activado
  (`ambilight_fix=true`), el reproductor nativo (`NativeHlsActivity`) y el
  reproductor Compose (Magis/NovaTV) dibujaban el video con `TextureView`.
- En Android 14 el decodificador por hardware (`c2.rk.avc.decoder`) entrega al
  `SurfaceTexture` del `TextureView` buffers YUV (`AHardwareBuffer_Format=21`,
  `YCbCr_420_888`). HWUI con backend OpenGL aborta el proceso con:
  `Fatal signal 6 (SIGABRT) in RenderThread ... Invalid GrBackendFormat.
  GrBackendApi==1, AHardwareBuffer_Format==21.`
  (`AutoBackendTextureRelease::AutoBackendTextureRelease` ←
  `DeferredLayerUpdater::apply()` ← `DrawFrameTask::postAndWait()`).
- En el dispositivo se reprodujo de forma constante: al abrir
  `NativeHlsActivity` (Unlimplay y Vimeus) el proceso moría a los ~3,5 s y
  Android volvía a `MainActivity`, lo que se percibía como que la app se
  cerraba sola. Con `SurfaceView` el video no pasa por HWUI y el fallo
  desaparece; además se elimina la pantalla en negro que dejaba el
  `TextureView` detrás de diálogos y controles.

## Cambios

- Nuevo `AmbilightFix` (`com.example.data.player`):
  - `isSupported()` = `Build.VERSION.SDK_INT < 34`.
  - `isEnabled(context)` devuelve `false` siempre en Android 14 o superior.
  - `migrateIfUnsupported(context)` borra un `ambilight_fix=true` guardado
    por versiones anteriores en Android 14+.
- `NativeHlsActivity`, `VideoPlayerView` y `SmartPlayerManager` usan
  `AmbilightFix.isEnabled(...)`; en Android 14+ los dos reproductores usan
  siempre `SurfaceView` (ExoPlayer `surface_type=surface_view`).
- `IptvRepository`: ejecuta la migración al iniciarse, lee el estado efectivo
  en `loadSettings()` y `setAmbilightFix()` no permite activarlo en Android
  14+ (el estado del repositorio y las preferencias quedan sincronizados).
- `SettingsScreen`: en Android 14+ el interruptor de Fix Ambilight aparece
  desactivado y explica que los reproductores usan `SurfaceView` para evitar
  el cierre espontáneo. En Android 13 o inferior no cambia nada.
- Las copias de seguridad de ajustes (`SettingsBackupManager`) siguen
  pasando por `setAmbilightFix`, así que restaurar un respaldo con
  `ambilightFix=true` tampoco reactiva `TextureView` en Android 14+.

## Verificación

- Nueva prueba `AmbilightFixTest` (Robolectric): en Android 13 el ajuste se
  mantiene; en Android 14 `isSupported()`/`isEnabled()` son `false` y la
  migración borra el `true` almacenado.
- Suites unitarias: 27 suites, 169 pruebas, 0 fallos. APK `perf` compilada.
- Box RK3576 (`192.168.1.130`, Android 14): instalada la 3.38 con
  `ambilight_fix=true` en preferencias, la migración lo dejó en `false` y la
  reproducción nativa (Deadpool por Vimeo → `NativeHlsActivity`) se mantuvo
  más de 70 s estable, sin `SIGABRT`, sin cierres y con video visible.
- BlueStacks: 3.38 (versionCode 141) instalada correctamente.
