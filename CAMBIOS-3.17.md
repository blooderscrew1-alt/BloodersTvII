# 3.17 — Máxima calidad y cambio automático de servidor en el reproductor nativo

## Calidad
- Nuevo ajuste en Ajustes: **«Máxima calidad en el reproductor nativo»**,
  activado por defecto (`native_max_quality`).
  - Activado: `PlaybackTuning.maxQualityLimits()` permite hasta 8K / 500 Mbps /
    120 fps, de modo que el resolvedor elige la variante más alta que ofrece
    realmente el máster HLS, aunque el equipo no sea 4K.
  - Desactivado: se vuelve al tope por dispositivo anterior (1080p / 16 Mbps en
    equipos sin 4K o con poca RAM).
- Si el decodificador rechaza la variante máxima, `NativeHlsActivity` sigue
  bajando automáticamente a 1080p y después a software.
- El ajuste se guarda en preferencias y en la copia de seguridad de ajustes.

## Failover automático de fuentes/enlaces
- Nuevo `NativeStreamCandidate` (Serializable) con `url`, `referer`,
  `userAgent` y `label`.
- `NativeHlsActivity` recibe la lista completa de candidatos:
  - reintenta el enlace actual con cabeceras alternas;
  - si sigue fallando, pasa automáticamente al siguiente servidor/enlace
    conservando la posición de reproducción;
  - solo muestra error cuando se agotan todos los candidatos.
- `NativeHlsActivity.launch(...)` unifica la apertura desde todos los puntos de
  entrada (PlayerWebActivity y TmdbEmbedDetailScreen).
- **Unlimplay** (`UnlimplayResolver.resolveCandidates`): devuelve todos los
  servidores jugables, ordenados por idioma (Latino/ES/sub) y dentro de cada
  idioma por calidad real ofrecida (resolución/bitrate del máster); la sonda se
  ejecuta en paralelo.
- **Vimeus y fuentes genéricas** (`NativeHlsResolver.resolveAll`): todos los
  enlaces encontrados; el fallback Vimeus → Unlimplay también pasa la lista
  completa.
- **TukiPlay**: se conservan el proxy `stream_url` y el `cdn_url` como respaldo;
  el fallback legacy acumula todos los idiomas/enlaces en lugar del primero.
- **FacilitoPlay, MovieMaster y demás fuentes TMDB**
  (`NativeHlsResolver.resolveTmdbEmbedAll`): todos los candidatos se envían al
  reproductor nativo.
- NSRPlay permanece en modo embed (no expone enlaces directos) e IPTV mantiene
  su failover propio en `SmartPlayerManager`.

## Archivos
- `app/src/main/java/com/example/data/nativeplayer/NativeStreamCandidate.kt` (nuevo)
- `app/src/main/java/com/example/data/nativeplayer/NativeHlsResolver.kt`
- `app/src/main/java/com/example/data/nativeplayer/UnlimplayResolver.kt`
- `app/src/main/java/com/example/player/NativeHlsActivity.kt`
- `app/src/main/java/com/example/data/player/PlaybackTuning.kt`
- `app/src/main/java/com/example/webplayer/PlayerWebActivity.kt`
- `app/src/main/java/com/example/ui/screens/TmdbEmbedDetailScreen.kt`
- `app/src/main/java/com/example/ui/screens/SettingsScreen.kt`
- `app/src/main/java/com/example/data/repository/IptvRepository.kt`
- `app/src/main/java/com/example/data/backup/SettingsBackupManager.kt`
- `app/src/test/java/com/example/data/nativeplayer/NativePlayerFailoverTest.kt` (nuevo)
- `app/build.gradle.kts` (`versionCode = 120`, `versionName = "3.17"`)

## Verificación
- `testDebugUnitTest`: **BUILD SUCCESSFUL** (incluye 5 pruebas nuevas de
   resolución 4K/1080p, respaldo proxy+CDN de TukiPlay y serialización de
  candidatos).
- `assembleDebug`: **BUILD SUCCESSFUL**.
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK copiado a `dist/BloodersTv-II-v3.17.apk` (12 821 022 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 120`,
  `versionName = "3.17"`.
- SHA-256 del APK:
  `D930A5DBF677551315340CC7A4F7FA17F1CEE66D396E025B9357637BB54EB97C`.
