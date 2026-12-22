# 3.13 — Bloqueo real de la redirección de Pin-Up (diagnóstico en BlueStacks)

## Por qué 3.12 seguía mostrando el casino
Se reprodujo el fallo en **BlueStacks App Player** (Android 7.1.1, WebView
119) con **Elysium desde Unlimplay**. La pantalla mostraba el logo rojo de
Pin-Up dentro de `PlayerWebActivity`. Al instrumentar los frames reales del
WebView, el anuncio no era `pin-up.world`: era una landing de afiliado en un
dominio rotativo:

```
https://burth.p91up4672.com/gGL/?form_email=...&landing_id=3502&pc=30&s1=...
&s2=unlimplay.com&s3=pinup_preroll_kaiserscene15sec_mx_dinero&s4=MX
&source=unlimplay.com&trId=...
```

Esa URL sustituía a la página principal del reproductor (`top=true`). El
filtro anterior solo reconocía dominios de casino, y además Android WebView
no vuelve a llamar a `shouldInterceptRequest` para los destinos de una
redirección HTTP: solo para la URL inicial. Por eso el anuncio entraba aunque
`pin-up.world` ya estuviera en la lista negra.

## Solución
- **Bloqueo de la landing observada y de su patrón**:
  - se añade `p91up4672.com` (y sus subdominios) como host de Pin-Up;
  - se detectan landings de campaña en dominios rotativos cuando la URL tiene
    marcadores de afiliado (`landing_id`, `form_email`, `form_phone`, `trId`,
    `s1`…`s5`, `preroll`) y un token de marca de casino en cualquier parámetro
    (`s3=pinup_preroll_...`, `s3=mostbet_preroll_...`, etc.).
- **Política de navegación principal**:
  - el documento envoltorio (modo iframe) no puede navegar a ninguna URL
    HTTP(S) de nivel superior;
  - una página de proveedor directa solo puede permanecer en su propio host
    (o subdominios de `startUrl`/referer);
  - si una redirección de servidor/JS alcanza a iniciar la navegación, se
    detiene y se recarga el reproductor original. Si el proveedor reincide de
    inmediato, se muestra el panel de reintento en vez de dejar el WebView
    atrapado.
- **Guardián en todos los frames**:
  - cada frame comprueba su propia `location.href`; si es una landing de
    casino, se oculta/queda en blanco y avisa a su padre para que retire el
    iframe que lo contiene;
  - si la landing llega al frame principal, llama al puente nativo
    `BloodersShield.reportGamblingFrame(...)` y la app restaura la
    reproducción;
  - el iframe legítimo del proveedor se marca con `data-blooders-provider="1"`
    para que nunca sea confundido con publicidad.
- **Preroll propio de Unlimplay**:
  - no se toca su contenedor `#vast-preroll-overlay` ni sus videos (`video`,
    `source`, `track`, `#iarea`, `.outstream-slot`, `#outstream-player`,
    `#vpaid-container`);
  - si su preroll queda atascado en «Cargando anuncio…» con los servidores ya
    listos, se cierra con su propia función `_vastStop()` y se construye el
    reproductor con `buildPlayer()`, de modo que el video de la película
    empieza sin quedar en negro.
- **Vistas previas**: también protegen el iframe legítimo del proveedor y
  aplican el guardián en todos los frames.
- **Diagnóstico solo en depuración**: el APK `perf`/release no activa
  WebView debugging remoto ni los logs `[BHFRAME]`/`[BHSTATE]`.

## Archivos
- `app/src/main/java/com/example/webplayer/PlayerAdBlocker.kt`
- `app/src/main/java/com/example/webplayer/PlayerWebActivity.kt`
- `app/src/main/java/com/example/webplayer/EmbedPreviewView.kt`
- `app/src/test/java/com/example/PlayerAdBlockerTest.kt`
- `app/build.gradle.kts` (`versionCode = 116`, `versionName = "3.13"`)

## Verificación
- `testDebugUnitTest`: **82 pruebas, 0 fallos, 0 errores**.
- Navegador headless (Edge): PASAN los escenarios de overlay de Pin-Up,
  anuncios dinámicos, landing con dominio rotativo, auto-reporte del frame
  principal, eliminación del iframe publicitario por `postMessage`, protección
  del iframe proveedor y bypass del preroll atascado con `buildPlayer()`.
- **Prueba en vivo en BlueStacks** (Android 7.1.1, WebView 119):
  - antes: Elysium/Unlimplay abría
    `https://burth.p91up4672.com/gGL/?...s3=pinup_preroll_...` en el frame
    principal y quedaba tapado por el logo de Pin-Up;
  - después: los únicos frames son `https://unlimplay.com/` y
    `https://unlimplay.com/f/embed/movie/68724`; el preroll atascado se cierra
    y **Elysium se reproduce** (barra en `4:10 / 1:49:35`, selector LATINO y
    controles visibles), sin overlay de casino;
  - el APK final 3.13 se instaló en BlueStacks y se comprobó con la app
    actualizada.
- Captura de la reproducción real: `dist/captura-3.13-elysium-unlimplay.png`.
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK: `dist/BloodersTv-II-v3.13.apk` (12.8 MB), firmado solo v2 con el mismo
  certificado de 3.11/3.12.
- Paquete: `com.aistudio.blooderstv.kjmnqx`, `versionCode = 116`,
  `versionName = "3.13"`, `minSdk 24`, `targetSdk 36`.
- `zipalign -c 4`: correcto.
- SHA-256 del APK:
  `F8B92E2DC0CE45AD2F72CFBB612CE05230745ABB8D466A8B69C48942C45389CC`.
- Se comprobó en el DEX del APK que siguen presentes `reportGamblingFrame`,
  `__bloodersGamblingGuard`, `data-blooders-provider`, `p91up4672.com`,
  `_vastStop` y `buildPlayer`.
