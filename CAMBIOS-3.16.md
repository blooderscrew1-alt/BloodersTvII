# 3.16 — Banner/sticker de Pin-Up (AdAngle) eliminado en las fuentes

## Por qué seguía apareciendo
En 3.13 se bloqueó la **redirección** de Pin-Up que sustituía al reproductor,
pero el embed de Unlimplay también inyecta publicidad propia dentro de la
página del reproductor. Al inspeccionar el HTML real de
`https://unlimplay.com/f/embed/movie/597` (Titanic) se encontró la red
**AdAngle** en su configuración `ADS`:

```
script: https://cvt-s2.agl003.com/o/s/114ceb8fd4b175d08f041c62576b2f82.js
pop:    https://cvt-s2.agl003.com/dr/...
```

Al pedir `/b/data` esa red devuelve un sticker fijo abajo (`_template: 2`):

- `_impression`: `https://amd-cdn-1.ffb7df5a878b59e42e257c042f54bed2.com/.../pinup_sticker_fortun_500x200_mx_dinero.jpg`
- `_click`/`_track`: `https://b-c.spix.agl003.com/pt/...`
- `_land`: `https://gopupnet.com/...?subId2=unlimplay.com&subId3=pinup_sticker_fortun_500x200_mx_dinero`

El DOM que crea es `<ins id="ins-...">` → `<div id="adangle-...">` →
`<div id="adangle-<uuid>" class="adangle_stiker">` con un `<img id="adangle-...-click1">`
y su botón de cerrar. El guardián anterior no lo detectaba porque:

1. `agl003.com`, `gopupnet.com` y el CDN de la creatividad no estaban en las
   listas de bloqueo;
2. el enlace de landing usa `subId2/subId3/subId4`, no `s1..s5`/`landing_id`,
   así que `AD_LANDING_MARKER` no lo reconocía como campaña de casino;
3. el guardián DOM protegía todo `#iarea` (el área del reproductor), donde se
   inyecta el sticker, y no conocía los nodos `adangle-*`/`ins-*`;
4. la creatividad es una imagen sin texto de marca en la URL del host.

## Solución
- **Red (`PlayerAdBlocker`)**:
  - se bloquean `agl003.com` (script, `/b/data`, pop y clic), `gopupnet.com`,
    el CDN observado `ffb7df5a878b59e42e257c042f54bed2.com` y los hosts VAST
    observados `bashirian.biz`, `servetraff.com` y `quickcore.fun`;
  - `agl003.com` y `gopupnet.com` entran también en la lista dura de Pin-Up,
    por lo que se bloquean aunque el interruptor opcional de casinos esté
    apagado y también en las vistas previas (`EmbedPreviewView`);
  - patrón `AD_ANGLE_HOST` para dominios rotativos `aglNNN.*` (`agl004.com`…);
  - `AD_LANDING_MARKER` y el `CAMPAIGN` del guardián JS aceptan
    `subId1..5`/`sub_id`, de modo que cualquier landing rotativa con
    `subId3=pinup_...` se detecta antes de cargar;
  - palabras clave `adangle` y `gopupnet`.
- **DOM (guardián en todos los frames)**:
  - `isAdNode`/`removeAdNode` reconocen `<ins id="ins-...">`, cualquier
    `id`/`class` con `adangle`, y `src`/`href` con `gopupnet.com`,
    `pinup_banner`, `pinup_sticker`, `pin-up_banner` o `pin-up_sticker`;
  - se eliminan antes que el bloqueo amplio de `#iarea`, así que el sticker
    inyectado dentro del área del reproductor también desaparece;
  - el `MutationObserver` y el barrido periódico incluyen esos selectores.
- **CSS cosmético** (`PlayerAdBlocker.AD_HIDING_CSS` y extensión integrada
  `ext_ublock_video`): ocultan `.adangle_stiker`, `[id^="adangle-"]`,
  `[class*="adangle"]`, `ins[id^="ins-"]`, enlaces/imágenes de `gopupnet` y
  creatividades `pinup_*`, además de iframes de `agl003`/`gopupnet`, en todos
  los frames desde el inicio del documento.

## Archivos
- `app/src/main/java/com/example/webplayer/PlayerAdBlocker.kt`
- `app/src/main/java/com/example/extensions/ExtensionEngine.kt`
- `app/src/test/java/com/example/PlayerAdBlockerTest.kt`
- `app/src/test/java/com/example/ExtensionEngineTest.kt`
- `app/build.gradle.kts` (`versionCode = 119`, `versionName = "3.16"`)

## Verificación
- `testDebugUnitTest`: **BUILD SUCCESSFUL** (87 pruebas, incluidas las nuevas
  de AdAngle/Pin-Up, `subId3=pinup_...`, dominio rotativo `agl004.com`, CDN
  legítimo no bloqueado y selectores cosméticos).
- Navegador headless (Edge) con el guardián real y el DOM del sticker
  AdAngle: el `<ins id="ins-...">` y el `adangle_stiker` se eliminan, también
  cuando se insertan dinámicamente (`MutationObserver`); el `<video>` y los
  controles del reproductor se conservan; un banner rotativo con
  `subId3=pinup_...` pierde su enlace.
- `assemblePerf`: **BUILD SUCCESSFUL**; APK copiado a
  `dist/BloodersTv-II-v3.16.apk` (12 804 638 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 119`,
  `versionName = "3.16"`.
- SHA-256 del APK:
  `B5D41F7CF0B069C4EB39494FE1E9EB532C9D1C61473386172DCB65E11F972C96`.
- Se comprobó en el DEX del APK que están presentes `adangle_stiker`,
  `agl003.com`, `gopupnet.com`, `AD_ANGLE_HOST`, `isAdNode`,
  `sub_?id` y `pinup_sticker`.
