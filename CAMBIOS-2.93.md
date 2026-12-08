# BloodersTv II 2.93 - Todas las fuentes de video en una sola pestaña

## Qué cambia

### Ajustes: de 7 pestañas a 4

La pantalla de **Ajustes** tenía siete pestañas: `General`, `Vimeus`,
`Unlimplay`, `Fuentes`, `Extensiones`, `Respaldo` y `NSRPlay`. Para ahorrar
espacio en pantalla (especialmente en TV Box con control remoto), se agruparon
en cuatro:

- **General**
- **Fuentes de video**
- **Extensiones**
- **Respaldo**

### Nueva pestaña «Fuentes de video»

Se movieron desde **General** las tarjetas **Fuentes de video** (activar,
desactivar y cambiar el orden) y **Fuente principal** (TukiPlay, MovieMaster,
Vimeus, Unlimplay, Ninguna, NSRPlay), y se integraron con la configuración de
cada proveedor, en este orden:

1. **Vimeus** — API Key, View Key y modo de reproductor.
2. **Unlimplay** — API Key, base URL y modo de reproductor.
3. **Fuentes adicionales** — FacilitoPlay, MovieMaster y TukiPlay (embeds de TMDB).
4. **NSRPlay** — API Key, URL base y privacidad. **Se mantiene al final**, como antes.

Cada bloque lleva un título de sección con el color de acento para que sea
fácil localizarlo al desplazarse con el D-pad.

### Scroll sin anidamientos

Los contenidos de Vimeus, Unlimplay, fuentes TMDB y NSRPlay aceptan ahora
`embedded = true`. En ese modo dibujan un `Column` normal dentro del
`LazyColumn` de la pestaña, en lugar de abrir su propio `LazyColumn`. Así se
evita el desplazamiento anidado, que hacía que el control remoto se quedara
«atascado» dentro de un proveedor. Fuera de Ajustes, cada pantalla conserva su
comportamiento original.

## Archivos principales

- `ui/screens/SettingsScreen.kt`
- `ui/screens/VimeusSettings.kt`
- `ui/screens/UnlimplaySettings.kt`
- `ui/screens/TmdbEmbedSourcesSettings.kt`
- `ui/screens/NsrPlaySettings.kt`
- `app/build.gradle.kts` (versión 2.93, versionCode 96)
