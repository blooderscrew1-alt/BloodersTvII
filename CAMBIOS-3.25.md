# 3.25 — NSRPlay eliminado de la lista de fuentes

## Cambios
- **Fuentes de video**: `nsr` ya no forma parte de `DEFAULT_VIDEO_SOURCES`.
  Las instalaciones existentes limpian automáticamente la entrada `nsr` del
  orden y de la lista de deshabilitadas persistidas.
- **Fuente principal**: NSRPlay ya no aparece entre las opciones de la fuente
  principal. Si un equipo la tenía seleccionada, se migra a TukiPlay.
  `setHomeProvider("nsr")` (por ejemplo desde una copia de seguridad antigua)
  también cae a TukiPlay.
- **Ajustes**: se quitó la sección de configuración de NSRPlay y su etiqueta
  en la lista de fuentes.
- **Búsqueda**: NSRPlay ya no se muestra porque la búsqueda solo usa fuentes
  habilitadas de la lista; se actualizó el texto de ayuda.
- Se actualizaron los textos de Películas, Series y Vimeus que mencionaban
  NSRPlay.
- Pruebas nuevas (`VideoSourceListTest`) verifican que NSRPlay no esté en las
  fuentes por defecto, que se limpie de preferencias antiguas y que no pueda
  elegirse como fuente principal.
- Se corrigió una condición de carrera en `WatchedContentTest` (esperar la
  carga inicial antes de fijar el tamaño del póster de búsqueda).

## Archivos
- `app/src/main/java/com/example/data/repository/IptvRepository.kt`
- `app/src/main/java/com/example/ui/screens/SettingsScreen.kt`
- `app/src/main/java/com/example/ui/screens/SearchScreen.kt`
- `app/src/main/java/com/example/ui/screens/MoviesScreen.kt`
- `app/src/main/java/com/example/ui/screens/SeriesScreen.kt`
- `app/src/main/java/com/example/ui/screens/VimeusSettings.kt`
- `app/src/test/java/com/example/VideoSourceListTest.kt`
- `app/src/test/java/com/example/WatchedContentTest.kt`
- `app/build.gradle.kts` (`versionCode = 128`, `versionName = "3.25"`)

## Verificación
- `testDebugUnitTest`: **BUILD SUCCESSFUL** (incluye `VideoSourceListTest`).
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK copiado a `dist/BloodersTv-II-v3.25.apk` (12 837 394 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 128`,
  `versionName = "3.25"`.
- SHA-256 del APK:
  `A05FB154DB46141D3D221DCE7E759CEB81F62BAA54C168F2A8F00408668D657A`.
