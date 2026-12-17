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

## Requisitos

- macOS en Apple Silicon (probado en un Mac de 8 núcleos y 8 GB), JDK 17 y `brew install mpv`.
  Sin mpv la app lo explica y muestra `brew install mpv`.
- Una app de Trakt propia y las claves de TMDB/Real-Debrid, que se escriben dentro de Bambi.

## Compilar e instalar

```bash
export JAVA_HOME=<tu JDK 17>
bash ./gradlew -p desktop createDistributable
```

Genera `desktop/build/compose/binaries/main/app/Bambi.app` (identificador `io.github.raulfdeztdo.bambi`,
`-Xmx1g`, sin firma de Apple). Para instalarla, copia el `.app` a `/Applications`
(`cp -R desktop/build/compose/binaries/main/app/Bambi.app /Applications/`). La primera vez, clic derecho,
Abrir (macOS avisa porque no está firmada). Los datos viven en `~/Library/Application Support/Bambi/`,
las cachés en `~/Library/Caches/Bambi/` y las claves en el llavero (elemento «Bambi»).

## Trakt

1. En https://developer.trakt.tv/apps crea una app de tipo «Development» (solo entráis tú y hasta 16 personas que añadas). Como Redirect URI vale cualquier dirección
   `https://` tuya, por ejemplo `https://github.com/raulfdeztdo/bambi` (Bambi enlaza con un código, no la abre).
2. Apunta el Client ID y esa misma dirección en `local.properties`, sin espacios ni comentarios detrás del valor:

```properties
traktClientId=...
traktRedirectUri=https://github.com/raulfdeztdo/bambi
```

Si Trakt te da también un secreto, es opcional: `traktClientSecret=...` en otra línea.
Después, reinicia Bambi y entra en Administrar perfiles, tu perfil, «Conectar con Trakt».

Con `gradle run` se lee `../local.properties` (la raíz del proyecto). Con `Bambi.app` se lee
`~/Library/Application Support/Bambi/local.properties` (o la ruta de `-Dbambi.localProperties`).
Enlaza cada perfil con la misma cuenta de Trakt que en la tele: el progreso va con la cuenta, no con el Client ID.

## Atajos

Esc o ⌘[ vuelven atrás, ⌘F busca, ⌘, abre ajustes, ⌃⌘F pantalla completa, ⌘Q sale (guarda el minuto y avisa a Trakt).
En el reproductor: espacio pausa, ←/→ ±10 s, ↑/↓ volumen, F pantalla completa, M silencio, doble clic pantalla completa.

## Límites conocidos

- El HDR se ve como SDR (mpv hace tone-mapping de PQ a SDR); no hay HDR real en pantalla.
- Las descargas no están disponibles.
- Vídeo 4K 60 fps: se renderiza a 1920 px de ancho, con alrededor de un 3,7 % de fotogramas perdidos en la prueba.
- Sin firma ni notarización: macOS pedirá confirmar la primera apertura.

## Qué comprobar tú (necesita tus claves)

- [ ] Metes las claves, cierras con ⌘Q, reabres y siguen ahí (y el llavero no pide permiso de nuevo).
- [ ] Película dejada a medias en la tele: aparece en «Seguir viendo» en el Mac y se reanuda en su minuto; y al revés.
- [ ] 30 minutos de 4K sin cortes ni subida continua de memoria (Monitor de Actividad).
- [ ] Sin conexión la ventana abre y ofrece reintentar.

## Archivos copiados que revisar al traer cambios

Estos archivos de `desktop/src/main/kotlin/bambi/desktop/replace/` sustituyen a los originales (que se excluyen
al compilar). Si upstream cambia el original, hay que llevar el cambio a mano:
`AppRestart.kt`, `CatalogCard.kt`, `DeviceCapabilityDetector.kt`, `DownloadsRepositoryDesktop.kt`,
`HomePreloader.kt`, `MainScreen.kt`, `PlaybackPolicyProvider.kt`, `SearchScreen.kt`, `SoftBackdrop.kt`,
`Texts.kt`, `TokenStore.kt`, `TrailerPreview.kt`, `TvFocus.kt`, `UpdateRepositoryImpl.kt`.
`MainScreen`, `SearchScreen` y `CatalogCard` son los más probables de cambiar: compara con `git diff` tras cada merge.

## Traer mejoras de upstream

```bash
git fetch upstream && git merge upstream/main && bash ./gradlew -p desktop test
```

`git diff upstream/main -- app core feature` debe salir vacío: nada de eso se toca.
