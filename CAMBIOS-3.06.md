# 3.06 — Launcher con favoritos y flechas del reproductor

## Launcher de Android TV

### Canales favoritos
- Nueva fila **«Blooders TV · Canales favoritos»** que publica únicamente los
  canales de TV marcados con el corazón en la app.
- Usa su propio espacio de identificadores (`blooders|favorite|…`) para no
  chocar con la fila «Canales en vivo», que se mantiene sin cambios.
- Se ordena por número de canal y nombre, igual que la pestaña Televisión.
- Activa por defecto; se puede desactivar con el nuevo interruptor
  **«Fila de canales favoritos»** en Ajustes → General.
- La preferencia se guarda (`tv_launcher_favorites_row_enabled`) y el botón
  «Sincronizar ahora» informa cuántos favoritos se publicaron.

### Sugerencias = Seguir viendo
- La fila de recomendaciones ya no muestra el catálogo completo ni prioriza
  favoritos: ahora se construye con el **historial de reproducción**
  (películas y series que ya empezaste), de la más reciente a la más antigua.
- Cada tarjeta indica **Película** o **Serie** en la descripción.
- Se excluyen canales en vivo, contenido adulto, bloqueado u oculto.
- Si el historial está vacío, la fila queda vacía; el launcher la oculta sola.

## Reproductor en pantalla completa

- En el reproductor nativo, **Arriba/Abajo ya no cambian de contenido** en
  películas ni series: abren el menú de controles para navegar por sus
  botones. El zapeo con Arriba/Abajo queda reservado a los canales en vivo.
- En el reproductor web, Arriba/Abajo también muestran la barra de controles
  en lugar de navegar por el contenido.
- Los botones de media (siguiente/anterior) siguen cambiando de episodio o
  canal, como antes.

## Verificación
- Pruebas actualizadas: sugerencias derivadas del historial, exclusión de
  vivos/adultos/ocultos, fila de favoritos solo con favoritos, orden por
  número de canal y ausencia de colisiones de identificadores entre filas.
- `testDebugUnitTest` y `assembleRelease` ejecutados.
- APK firmado solo v2 con el mismo certificado que 2.95–3.05.
