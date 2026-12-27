# 3.36 - Magis más rápido: resultados y portadas en la búsqueda unificada

## Resultados de Magis sin esperas

- **Búsqueda unificada**: antes Magis se lanzaba el último, 900 ms después de
  NSRPlay (retrasos de 300 ms + 300 ms + 300 ms). Ahora los cuatro
  proveedores arrancan a la vez y Magis es el primero en salir.
- **Magis primero, resto de NovaTV después**: al buscar se pide primero solo
  Magis (`Novatv.searchMagis` → `ConnectorHub "searchMagis"` →
  `MagisConnector.search`) y sus resultados se pintan en cuanto responde el
  portal. Después llega el resto de conectores NovaTV (catálogo empaquetado,
  MovieZone, Xtream, API, addons, Archive) y se fusionan. Antes había que
  esperar a que terminaran todos, en serie, dentro de `ConnectorHub "search"`.
- **Conectores secundarios en paralelo**: `ConnectorHub "search"` consulta
  empaquetado, MovieZone, Xtream, API y addons a la vez, con un presupuesto
  común de 7 s; el que no llegue a tiempo no retiene la respuesta. Archive
  solo se consulta si aún hay menos de 5 resultados.
- **Caché de búsqueda de Magis**: la segunda petición de la misma consulta
  (la de la búsqueda completa, justo después de la rápida) ya no vuelve a
  llamar al portal (caché de 60 s, 16 consultas).
- **Semillas y sesión de Magis**:
  - las semillas válidas se guardan en disco (`Store.cachedMagisSeeds`) y se
    cargan al instante en la siguiente apertura;
  - la descarga de semillas baja de 14 s a 6 s de timeout;
  - `Novatv.warmUp()` se ejecuta en segundo plano al abrir la app
    (`MainActivity.onCreate`) para que la primera búsqueda no pague la
    descarga de semillas ni la activación.
- **Rotación de hosts**: si el host actual falla por red, los demás se prueban
  en paralelo y gana la primera respuesta válida (antes se encadenaban hasta
  10 hosts con 12 s de timeout cada uno y un tope de 32 s).

## Portadas de Magis

- **Hosts caídos**: una parte de las portadas de Magis apunta a dominios que ya
  no resuelven (medido: ~15 % en una búsqueda real) o que tardan en conectar.
  El cliente de imágenes de Coil ahora usa timeouts cortos (conexión 4 s,
  lectura 8 s) para que una portada caída falle rápido en vez de dejar la
  tarjeta cargando.
- **Inicial inmediata**: las tarjetas del carrusel de búsqueda y las fuentes
  de la ficha unificada muestran siempre la inicial del título debajo del
  póster; si la imagen tarda o falla, la tarjeta nunca queda vacía.
- **Precarga**: al llegar los resultados de Magis se calientan en segundo
  plano (disco/memoria) las primeras 10 portadas para que el carrusel no
  espere a la red al desplazarse.
- **URLs normalizadas**: `http://` y URLs relativas al protocolo pasan a
  `https://` en los pósters y artes de Magis.

## Verificación

- Pruebas nuevas `MagisSearchFastTest`: `searchMagis` respeta el interruptor
  de Magis, `searchMagis` del hub no toca la red con Magis desactivado,
  `search` con todos los conectores desactivados responde vacío y rápido, y
  las consultas vacías no salen a la red.
- Medición real (JVM, red del equipo): `searchMagis("avatar")` 666 ms en frío
  (incluye descarga de semillas), 4 ms cacheada, consulta nueva 199 ms;
  `search("avatar")` completo 782 ms (antes ~830 ms solo Magis+MovieZone en
  serie, más 900 ms de retraso en la búsqueda unificada).
