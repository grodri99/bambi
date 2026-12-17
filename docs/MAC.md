# Bambi para macOS

## Motor de vídeo: mpv (libmpv)

Decisión: **mpv**. VLC no hizo falta. `brew install mpv` instala `libmpv` en `/opt/homebrew/lib`.

Medición con `bash ./gradlew -p desktop probe -Pmedia=<hdr.mkv> -Psecs=120 -Pout=<carpeta>`
(`EngineProbe`): HEVC 10 bits, 3840x2160, 24 fps, BT.2020/PQ, `hwdec=videotoolbox`
(confirmado `hwdec-current=videotoolbox`), renderizado a 2560x1440, Mac de 8 núcleos y 8 GB.

Cambios respecto al plan: se midió **2 minutos** en vez de 5 (presupuesto), y el vídeo se
renderiza a 2560x1440 sin abrir una ventana (la sonda no pasa por Compose; incluye el
FBO, la lectura de píxeles y la conversión a `ImageBitmap`).

| Criterio | Umbral | Medido (120 s) |
|---|---|---|
| Fotogramas perdidos | < 1 % | 4 de 2883 (0,14 %), todos al arrancar y en un par de momentos sueltos |
| CPU | < 150 % (de 800 %) | media 29 %, máx. 55 % |
| Memoria del proceso | < 1,5 GB | RSS máx. 304 MB |
| Color | no lavado | Saturado y vivo en la captura (tone-mapping PQ a SDR de mpv) |

Notas de afinado:
- La primera versión leía con `glReadPixels` bloqueante: 37 ms por fotograma, 8,7 % de pérdidas a
  los 2 min y picos de 1,7 GB. Con dos PBO (lectura asíncrona, un fotograma de retraso) quedó en lo de la tabla.
- `FLIP_Y` de mpv debe ir a 0 para que la fila 0 del búfer sea la de arriba (comprobado en captura).
- El vídeo de prueba es sintético (`testsrc2` etiquetado PQ): el color se juzgó por saturación,
  no contra una película real.
