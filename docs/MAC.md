# Bambi para macOS

## Motor de vídeo: mpv (libmpv)

Decisión: **mpv**. VLC no hizo falta. `brew install mpv` instala `libmpv` en `/opt/homebrew/lib`.

Medición con `bash ./gradlew -p mac probe -Pmedia=<hdr.mkv> -Psecs=120 -Pout=<carpeta>`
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

## Instalar una versión publicada

Las versiones para Mac se publican en las releases de GitHub con la etiqueta `mac-X.Y.Z` (fichero
`Bambi-Mac-X.Y.Z.zip`). Solo Apple Silicon (M1 o posterior).

1. Instala mpv: `brew install mpv` en Terminal. Sin mpv, Bambi abre pero el reproductor explica que falta.
2. Descomprime el zip y arrastra Bambi a Aplicaciones.
3. La primera vez macOS la bloquea porque no lleva firma de Apple: ábrela, ve a Ajustes del Sistema → Privacidad y
   seguridad y pulsa «Abrir igualmente». Hay que repetirlo con cada versión descargada.

Los datos viven en `~/Library/Application Support/Bambi/`, las cachés en `~/Library/Caches/Bambi/` y las claves en el
llavero (elemento «Bambi»). Sustituir la app no los toca.

## Actualizaciones

Al abrirse (como mucho cada 6 horas) Bambi mira las releases de `grodri99/bambi` y, si hay una `mac-X.Y.Z` más nueva
con su zip, la avisa con el mismo diálogo que la tele. «Actualizar» abre la página de la release: se descarga y se
arrastra a Aplicaciones como la primera vez. No se instala sola porque, sin firma ni notarización de Apple, macOS no
deja sustituir la app así. También se puede mirar a mano en Ajustes → Actualizaciones.

Las compilaciones locales también avisan (su versión es la de `bambiMacVersion`).

## Trakt

**Con una versión publicada no hay que crear nada:** lleva la app de Trakt del proyecto, como el APK de la tele.
Entra en Administrar perfiles, tu perfil, «Conectar con Trakt», y escribe el código en trakt.tv/activate.

**Si compilas tú la app** no lleva esa app de Trakt, así que necesitas una propia:

1. En https://developer.trakt.tv/apps crea una app (la de tipo «Development» basta: entráis tú y hasta 16 personas).
   Como Redirect URI vale cualquier dirección `https://`, por ejemplo `https://github.com/grodri99/bambi`.
2. Pon el Client ID y esa dirección en `~/Library/Application Support/Bambi/local.properties` (con `gradle run`,
   en `local.properties` de la raíz del proyecto), sin comentarios detrás del valor:

```properties
traktClientId=...
traktRedirectUri=https://github.com/grodri99/bambi
```

   Si Trakt te da también un secreto, es opcional: `traktClientSecret=...` en otra línea.
3. Reinicia Bambi y conecta el perfil como arriba.

Si `local.properties` tiene `traktClientId`, manda sobre la app del proyecto. Enlaza cada perfil con la misma cuenta
de Trakt que en la tele: el progreso va con la cuenta, no con la app.

## Compilar

Requisitos: Apple Silicon, JDK 17 y `brew install mpv`.

```bash
export JAVA_HOME=<tu JDK 17>
bash ./gradlew -p mac createDistributable
```

Genera `mac/build/compose/binaries/main/app/Bambi.app` (identificador `com.shieldstream.tv.mac`, `-Xmx1g`, firma
ad hoc). Para instalarla: `cp -R mac/build/compose/binaries/main/app/Bambi.app /Applications/`. Al no venir de
internet, macOS no la bloquea.

## Publicar una versión (mantenimiento)

1. Sube `bambiMacVersion` en `mac/gradle.properties` y añade su sección `## [X.Y.Z]` en `mac/CHANGELOG.md`
   (es la nota de la release).
2. Crea y sube la etiqueta: `git tag mac-X.Y.Z && git push origin mac-X.Y.Z`.
3. En Actions, ejecuta «Publish Mac release» con esa etiqueta.

El flujo (`.github/workflows/mac-release.yml`, en `macos-15`) comprueba que la etiqueta coincide con la versión,
pasa las pruebas, compila con las variables `TRAKT_CLIENT_ID` y `TRAKT_REDIRECT_URI` del repositorio (las mismas del
APK) y publica el zip como **pre-release y nunca como «latest»**: el actualizador de la tele mira «latest» y no debe ver
la versión de Mac. Opcional en el futuro: con una cuenta de desarrollador de Apple (99 $/año) se podría firmar y
notarizar, y entonces sí cabría instalar las actualizaciones solas.

## Atajos

Esc o ⌘[ vuelven atrás, ⌘F busca, ⌘, abre ajustes, ⌃⌘F pantalla completa, ⌘Q sale (guarda el minuto y avisa a Trakt).
En el reproductor: espacio pausa, ←/→ eligen el punto (abajo), ↑/↓ volumen, F pantalla completa, M silencio, doble clic
pantalla completa.

## Miniaturas al avanzar

Con Ajustes → Búsqueda en el reproductor → Miniaturas (lo normal), ←/→ pausan y enseñan las del punto elegido: Intro o
espacio van ahí, Esc vuelve, y un clic en una miniatura va a ella. Con el ratón encima de la barra sale la de ese momento
sin parar el vídeo. Con «Saltos de 10 s», ←/→ saltan ±10 s al momento y no hay miniaturas.

Las saca un segundo mpv sin sonido (`MpvThumbnailer`), que abre su propia conexión a la fuente solo mientras se piden y la
cierra a los 20 s. No se guardan en disco. Si el vídeo se queda sin reserva, espera.

## Pasar lo que ves entre la tele y el Mac

En el reproductor, Reproducción → Pasar a otra tele. El Mac aparece en la lista de las teles de casa mientras su
ventana está abierta y sin minimizar, y al revés. Hacen falta la misma red y las mismas claves en los dos. La primera
vez macOS pregunta si Bambi puede buscar dispositivos en la red local: si dices que no, se cambia en Ajustes del
Sistema → Privacidad y seguridad → Red local.

## Límites conocidos

- El HDR se ve como SDR (mpv hace tone-mapping de PQ a SDR); no hay HDR real en pantalla.
- Las descargas no están disponibles.
- Tampoco la búsqueda por voz ni el brillo de los subtítulos en HDR.
- Vídeo 4K 60 fps: se renderiza a 1920 px de ancho, con alrededor de un 3,7 % de fotogramas perdidos en la prueba.
- Sin firma ni notarización: macOS pide «Abrir igualmente» la primera vez y con cada versión descargada.
- Solo Apple Silicon; mpv se instala aparte con Homebrew.

## Qué comprobar tú (necesita tus claves)

- [ ] Metes las claves, cierras con ⌘Q, reabres y siguen ahí (y el llavero no pide permiso de nuevo).
- [ ] Película dejada a medias en la tele: aparece en «Seguir viendo» en el Mac y se reanuda en su minuto; y al revés.
- [ ] 30 minutos de 4K sin cortes ni subida continua de memoria (Monitor de Actividad).
- [ ] Sin conexión la ventana abre y ofrece reintentar.

## Archivos copiados que revisar al traer cambios

Estos archivos de `mac/src/main/kotlin/bambi/desktop/replace/` sustituyen a los originales (que se excluyen
al compilar). Si upstream cambia el original, hay que llevar el cambio a mano:
`AppRestart.kt`, `CatalogCard.kt`, `DeviceCapabilityDetector.kt`, `DownloadsRepositoryDesktop.kt`,
`HomePreloader.kt`, `MainScreen.kt`, `PlaybackPolicyProvider.kt`, `SearchScreen.kt`, `SoftBackdrop.kt`,
`Texts.kt`, `TokenStore.kt`, `TrailerPreview.kt`, `TvFocus.kt`, `UpdateRepositoryImpl.kt`.
`MainScreen`, `SearchScreen` y `CatalogCard` son los más probables de cambiar: compara con `git diff` tras cada merge.

El reproductor (`mac/src/main/kotlin/bambi/desktop/player/`) es propio, así que lo que cambie en `PlayerScreen`,
`PlayerViewModel` y `SourceFailoverController` también se lleva a mano. De `feature/player`, `core/media` y `app` solo se
copian los archivos sueltos que nombra `stageCore` en `mac/build.gradle.kts` (el panel de «Pasar a otra tele», la
información en pausa…): si uno nuevo no depende de Android, basta con añadirlo ahí.

## Traer mejoras de upstream

```bash
git fetch upstream && git merge upstream/main && bash ./gradlew -p mac test
```

`git diff upstream/main -- app core feature` debe salir vacío: nada de eso se toca.
