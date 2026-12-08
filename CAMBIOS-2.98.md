# BloodersTv II — versión 2.98

## Objetivo
Corregir el error «se produjo un error durante el análisis del paquete» que aparecía al instalar la versión 2.97 en cajas Android TV, sin quitar ninguna función.

## Cambios respecto a 2.97
- `versionCode` actualizado de 100 a **101** y `versionName` a **2.98** para que el instalador trate el APK como una actualización nueva.
- La firma del release ahora usa **v1 (JAR) + v2 + v3** (`enableV1Signing`, `enableV2Signing`, `enableV3Signing` en `app/build.gradle.kts`). La firma v1 es la que entienden los instaladores/gestores de archivos más antiguos de algunas cajas TV; antes solo se generaba la firma v2 y esos instaladores rechazaban el APK durante el análisis.
- Se conserva **exactamente la misma clave de firma** (`upload` en `my-upload-key.jks`) y la misma configuración de AI Studio; por tanto, el APK sigue siendo actualizable sobre las versiones anteriores.
- No se ha eliminado ni desactivado ninguna función: se mantienen vistas previas web, división adulto, navegación por mando, agrupación de fuentes en ajustes, ocultar listas, corrección de reanudación, listas de episodios, mejoras de rendimiento, reproductor secundario externo y etiquetas de tipo de contenido.

## Verificación realizada
- `assembleRelease`: compilación correcta (`BUILD SUCCESSFUL`).
- `testDebugUnitTest`: **38 pruebas, 0 fallos**.
- `aapt2 dump badging`: paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode=101`, `versionName=2.98`.
- `apksigner verify --verbose --print-certs`: APK válido con **v1: true, v2: true, v3: true**; una sola firma con huella SHA-256 `D1:74:D0:83:CD:09:88:57:CA:34:32:D7:4D:DC:50:FE:71:A8:91:69:DB:FD:41:A6:CB:A0:90:20:D5:1F:03:22` (idéntica a la de 2.97).
- El APK entregado en la raíz del workspace es byte-a-byte igual al generado por Gradle (SHA-256 `3E62CE9C36BFBB314CFDF8121351F103C00D572DCF6AC86A7D555CA9E7262EC9`).

## Archivo entregado
`BloodersTvII-2.98.apk` (15.219.705 bytes) en la raíz del workspace.
