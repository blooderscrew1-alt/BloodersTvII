# 3.33 - Teclado solo al pulsar el cuadro de texto

## Problema

Con el mando (D-pad), al moverse por un formulario el foco caía en cualquier
`OutlinedTextField` y el campo iniciaba la sesión de escritura en cuanto
recibía el foco, abriendo el teclado del sistema sin querer. En TV box eso tapa
la pantalla y obliga a cerrar el teclado cada vez que se pasa por encima de un
cuadro de texto (búsqueda, PIN, ajustes, listas, NovaTV, etc.).

## Solución

- `app/src/main/java/com/example/ui/components/TvOutlinedTextField.kt` (nuevo):
  envoltorio de `OutlinedTextField` con la misma firma (todos los argumentos se
  reenvían tal cual) que aplaza el teclado hasta un clic real:
  - Mientras está inactivo, el campo real lleva
    `Modifier.focusProperties { canFocus = false }`, así que el foco del mando
    nunca entra en el campo ni se inicia la sesión de texto (el teclado no
    aparece). En su lugar, una capa transparente superpuesta recibe el foco y
    dibuja el borde de foco con el color del campo. No es un elemento nuevo de
    la interfaz: no se añade ningún botón ni texto.
  - Al pulsar OK/Enter con el mando o tocar con el dedo/ratón sobre el cuadro,
    el campo real pasa a ser enfocable, recibe el foco y el teclado del sistema
    se abre como siempre. Desde ese momento se escribe, se mueve el cursor y se
    usan los iconos del campo (limpiar, ver clave, buscar) con normalidad.
  - Al salir el foco del campo (pasar a otro elemento con el mando, cerrar la
    barra de búsqueda, etc.) vuelve a quedar inactivo: el teclado solo se abre
    otra vez si se pulsa de nuevo el cuadro.
  - Los campos deshabilitados no reciben foco ni clic.
- Se sustituye `OutlinedTextField` por `TvOutlinedTextField` en todos los
  cuadros de texto de la app (22 en 9 pantallas/diálogos): búsqueda, PIN,
  ajustes de Vimeus, Unlimplay, NovaTV y NSRPlay, playlists, editor de lista
  (nombre y renombrar categoría) y selector de reproductor externo.
- Búsqueda (`SearchScreen`): el `FocusRequester` que enfoca la barra al
  reabrirla ahora apunta a la capa de foco, de modo que la barra queda
  seleccionada pero el teclado no se abre hasta pulsarla.

## Archivos

- `app/src/main/java/com/example/ui/components/TvOutlinedTextField.kt` (nuevo)
- `app/src/main/java/com/example/ui/screens/SearchScreen.kt`
- `app/src/main/java/com/example/ui/screens/SettingsScreen.kt`
- `app/src/main/java/com/example/ui/screens/PlaylistsScreen.kt`
- `app/src/main/java/com/example/ui/screens/NovatvSettings.kt`
- `app/src/main/java/com/example/ui/screens/NsrPlaySettings.kt`
- `app/src/main/java/com/example/ui/screens/VimeusSettings.kt`
- `app/src/main/java/com/example/ui/screens/UnlimplaySettings.kt`
- `app/src/main/java/com/example/ui/components/PlaylistEditorDialog.kt`
- `app/src/main/java/com/example/ui/components/ExternalPlayerPickerDialog.kt`
- `app/src/test/java/com/example/TvOutlinedTextFieldTest.kt` (nuevo)
- `app/src/test/java/com/example/ExampleRobolectricTest.kt` (cierre limpio de
  `MainActivity` al terminar, para no dejar su looper ocupado en las pruebas
  Compose siguientes)
- `app/build.gradle.kts` (`versionCode = 136`, `versionName = "3.33"`)

## Verificación

- `TvOutlinedTextFieldTest` (Robolectric + Compose UI, 4 pruebas):
  - mover el foco con el D-pad hasta el cuadro no enfoca el campo real;
  - clic/toque activa el campo y permite escribir;
  - Enter sobre el cuadro enfocado activa el campo real;
  - al salir y volver a entrar con el D-pad hace falta un nuevo clic.
- `gradlew :app:testDebugUnitTest`: **BUILD SUCCESSFUL** (23 suites, 148
  pruebas, 0 fallos).
- `gradlew :app:assemblePerf`: **BUILD SUCCESSFUL**.
- APK de prueba en `app/build/outputs/apk/perf/app-perf.apk` (versionCode 136,
  versionName 3.33, firmado con `debug.keystore`, 12 886 978 bytes, SHA-256
  `835d67325f75e1f61a5c0587f7f277323203483350a129e9d9f9c85918b29421`).
  Publicado en `dist/BloodersTv-II-v3.33.apk` con `dist/update.json`
  actualizado (versionCode 136).
- Sin TV box ni emulador conectado: queda pendiente comprobar en el dispositivo
  con el mando real que el teclado del sistema no aparece al pasar por encima
  de los campos y sí aparece al pulsar OK/Enter o tocar.
