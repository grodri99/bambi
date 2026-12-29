<div align="center">

<img src="docs/logo.png" alt="Bambi" width="180" />

# Bambi

**Tu propio Netflix para Android TV.**
Catálogo de TMDB, fuentes de Torrentio y compañía, reproducción a máxima calidad con Real-Debrid, TorBox y otros
servicios debrid, y una interfaz pensada para el mando: perfiles, descargas, "Seguir viendo" sincronizado con Trakt,
4K HDR10 y Dolby Vision.

[![Versión](https://img.shields.io/github/v/release/grodri99/bambi?label=versi%C3%B3n&color=E50914)](../../releases/latest)
![Android TV](https://img.shields.io/badge/Android%20TV-5.0%2B-76B900?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-TV-4285F4?logo=jetpackcompose&logoColor=white)
![Media3](https://img.shields.io/badge/Media3-1.6-3DDC84?logo=android&logoColor=white)
![Licencia](https://img.shields.io/badge/licencia-GPL--3.0-blue)

**[Descargar la última versión](../../releases/latest)**

<img src="docs/screenshots/02-inicio.jpg" alt="Inicio de Bambi" width="900" />

</div>

---

## Índice

- [Qué es Bambi](#qué-es-bambi)
- [Funciones](#funciones)
  - [Inicio](#inicio)
  - [Fichas de películas y series](#fichas-de-películas-y-series)
  - [Fuentes y servicios debrid](#fuentes-y-servicios-debrid)
  - [Reproductor](#reproductor)
  - [Subtítulos](#subtítulos)
  - [Sonido](#sonido)
  - [Descargas](#descargas)
  - [Perfiles](#perfiles)
  - [Trakt](#trakt)
  - [Episodios y estrenos](#episodios-y-estrenos)
  - [Buscar](#buscar)
  - [El móvil: mando y configuración](#el-móvil-mando-y-configuración)
  - [Temas y ajustes](#temas-y-ajustes)
- [Instalación](#instalación)
- [Primer arranque: qué necesitas](#primer-arranque-qué-necesitas)
- [Cómo se usa con el mando](#cómo-se-usa-con-el-mando)
- [Compilar desde el código](#compilar-desde-el-código)
- [Cómo está hecho](#cómo-está-hecho)
- [Créditos](#créditos)
- [Licencia](#licencia)
- [Aviso legal](#aviso-legal)

---

## Qué es Bambi

Bambi nació para sustituir a Kodi en una NVIDIA Shield: Kodi iba lento y era incómodo con el mando. Bambi es
una app **nativa** de Android TV (Kotlin + Jetpack Compose para TV + Media3) que:

- muestra el catálogo de **TMDB** con portadas, sinopsis, temporadas, edades y logos en tu idioma;
- busca **fuentes** en varios sitios a la vez: Torrentio, Peerflix, The Pirate Bay, Comet, tus addons de Stremio…;
- las reproduce al instante a través de tu **servicio debrid**, en **4K, HDR10 y Dolby Vision**, o las **descarga**
  para verlas sin conexión;
- recuerda por dónde vas en cada perfil y lo **sincroniza con Trakt** entre todas tus teles.

Lo nuevo de cada versión está en [CHANGELOG.md](CHANGELOG.md) y en [Releases](../../releases). Lo que viene, en
[docs/ROADMAP.md](docs/ROADMAP.md).

---

## Funciones

### Inicio

<table>
<tr>
<td width="50%"><img src="docs/screenshots/02-inicio.jpg" alt="Portada" /></td>
<td width="50%"><img src="docs/screenshots/03-filas.jpg" alt="Una fila de Inicio con el fondo, el logo y la sinopsis del título enfocado" /></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/13-categorias.jpg" alt="Categorías y filas de recomendaciones" /></td>
<td width="50%"><img src="docs/screenshots/22-que-vemos.jpg" alt="¿Qué vemos?" /></td>
</tr>
</table>

- **Una sola página**: portada, filas y categorías seguidas, con carátulas horizontales y el menú siempre arriba.
- **Portada** con el logo de cada título, edad recomendada, nota y etiquetas ("Recién llegada", "La serie del momento"…).
  Al quedarte en ella se reproduce el **tráiler sin sonido**; se puede desactivar.
- **Al pasar por una carátula** ves su fondo a pantalla completa, su logo, sinopsis, nota, **edad recomendada**, duración o temporadas y géneros.
- **Seguir viendo** con lo que te queda ("T1:E6 · 14 min") y **A continuación** con el capítulo que toca.
- Filas de **Top 10**, tendencias, **Porque viste…**, recomendaciones y listas de Trakt, lo más visto del mes y muchas más.
- **Ordena y oculta las filas** a tu gusto, en cada perfil.
- **Catálogo infinito** (opcional): las filas siguen cargando títulos al llegar al final.
- **Categorías**: dramas, thrillers, aclamadas, clásicas, **por años**… Eliges cuáles se ven.
- **¿Qué vemos?** Eliges qué apetece, cuánto rato hay y quién está, y propone títulos que aún no has visto.
- **Tu año en Bambi**, en diciembre y enero: horas, serie, película, géneros y rachas, con una tarjeta para guardar en el móvil.
- **Reproduce algo** elige lo siguiente que toca sin tener que buscar. En los perfiles infantiles está **Sorpréndeme**, un título del catálogo.
- **Solo lo que ya se puede ver**: lo que está sin estrenar o solo en cines queda fuera de las portadas.
- **Mi lista**, con su propia pestaña, y **Seguir viendo** también en la pantalla de inicio de Android TV.

### Fichas de películas y series

<table>
<tr>
<td width="50%"><img src="docs/screenshots/04-ficha.jpg" alt="Ficha de película" /></td>
<td width="50%"><img src="docs/screenshots/07-serie.jpg" alt="Ficha de serie con sus temporadas" /></td>
</tr>
</table>

- Edad recomendada, duración, géneros, dirección, reparto, y la **calidad real** de lo que hay disponible (4K, HDR10, Dolby Vision).
- **Nota de IMDb** sin configurar nada y, con una clave gratuita de MDBList, también **Rotten Tomatoes, Metacritic y Letterboxd**.
- **A qué hora termina** si le das ahora.
- **Reanudar** donde lo dejaste o empezar **desde el inicio**.
- Temporadas y episodios con su nota, ticks de vistos y barra de progreso. Mantén OK en un episodio para más opciones.
- **Más como esto**, el resto de la **saga**, y la ficha de cada actor con sus títulos.
- **Tráiler**: primero el de castellano y, si no hay, con subtítulos.
- **Ocultar spoilers**: difumina las imágenes de los capítulos que no has visto.
- **Marcar como visto** una película, un episodio o una temporada entera, y puntuar en Trakt.

### Fuentes y servicios debrid

<p align="center"><img src="docs/screenshots/05-fuentes.jpg" alt="Elegir fuente" width="820" /></p>

- Varios buscadores **a la vez**. Se ven todas las fuentes juntas o las de cada uno, según van respondiendo:
  - **Torrentio**, el de siempre en Stremio;
  - **Peerflix**, con mucho contenido en castellano;
  - **The Pirate Bay**, que agrupa los buscadores propios: The Pirate Bay, Knaben y Nyaa (anime);
  - **Comet**;
  - **Addons de Stremio**: todos los que quieras (AIOStreams, Nebula…) pegando la URL de su manifiesto. También
    puedes usar **solo** tus addons.
- **Una por línea** con su calidad, idiomas, imagen, sonido y tamaño; la elegida se abre con todos sus datos.
- **"Reproducir" elige solo** la mejor fuente que tu tele puede ver y, si falla, pasa a la siguiente. O elige tú.
- **⚡ = lista en tu debrid**: se reproduce al instante.
- **Castellano primero** o **solo en español**, y exclusiones por calidad, HDR o códec de audio.
- **Packs de temporada**: abre el capítulo correcto de dentro del pack.
- **Misma fuente en cada capítulo** si está disponible.
- **Fuente rota**: mantén OK sobre ella y no vuelve a salir.
- Si el **enlace caduca** a mitad de la película, pide otro y sigue en el mismo punto.
- Aguanta los bloqueos de algunas operadoras: si una IP no responde, prueba otra.

**Servicios debrid**: **Real-Debrid**, **TorBox** y **AllDebrid** con conexión directa; **Premiumize**, **Debrid-Link** y
**Offcloud** a través de Torrentio. Puedes poner uno **de reserva**: si el principal falla con una fuente, se la pide al otro.

### Reproductor

<table>
<tr>
<td width="50%"><img src="docs/screenshots/08-reproductor.jpg" alt="El reproductor en pausa" /></td>
<td width="50%"><img src="docs/screenshots/09-miniaturas.jpg" alt="Búsqueda con miniaturas" /></td>
</tr>
</table>

- **Media3 (ExoPlayer)** afinado para la Shield: **4K HDR10, Dolby Vision** (incluido el perfil 7 de los remux de
  Blu-ray) y **AV1** por software.
- **Avanzar con miniaturas** del punto elegido, que se preparan mientras ves el vídeo, o a saltos de 10 s en aparatos más justos.
- **Al pausar**, el logo y la sinopsis de lo que estás viendo.
- **Aviso de escena en los créditos**, en la ficha y al llegar a ellos.
- **Pasar a otra tele** de casa lo que estás viendo, en el mismo segundo y con la misma fuente.
- **Capítulos** del propio archivo, **omitir intro y resumen**, y **siguiente episodio** automático.
- **Frecuencia de la tele** igualada a la del vídeo, velocidad de 0,75x a 2x y formato de imagen (original, ampliar o estirar).
- **Temporizador de apagado**: por minutos o al terminar el episodio.
- Al reanudar, **retrocede unos segundos** para coger el hilo.
- Aguanta cortes de red y archivos MKV algo defectuosos.
- **Abrir en otra app** (VLC, MX Player, Kodi…) guardando el progreso al volver.

<p align="center"><img src="docs/screenshots/10-audio-subtitulos.jpg" alt="Audio, subtítulos y reproducción" width="820" /></p>

### Subtítulos

- **Externos** de **OpenSubtitles** y **SubDL**, además de los del propio archivo. Si no hay en tu idioma, los busca solo.
- **Sincronización automática**: los cuadra con los subtítulos del vídeo o con el propio audio. También a mano, en milisegundos.
- Con la clave de OpenSubtitles.com se marcan los hechos para **tu misma versión** del archivo.
- Tamaño, color, fuente, borde y posición por perfil, con **brillo aparte en HDR** y opción de ponerlos en la franja negra.
- El elegido se recuerda para toda la serie.

### Sonido

- **Realzar voces** para oír los diálogos sin subir el volumen, y **ecualizador** con ajustes listos: voces claras,
  noche, más graves y más agudos.
- **Dolby y DTS directos** al amplificador, o decodificados por software en aparatos que no los admiten.
- **Retardo del audio** en pasos de 25 ms para cuadrarlo con barras de sonido y amplificadores.

### Descargas

<p align="center"><img src="docs/screenshots/17-descargas.jpg" alt="Descargas" width="820" /></p>

- Descarga películas, episodios o **temporadas enteras** para verlas sin conexión, eligiendo tú la fuente.
- **Cola** con velocidad, tiempo que falta y espacio libre. Pausa y sigue por donde iba.
- A la memoria interna o a un **USB**, avisando antes si no cabe.

### Perfiles

<p align="center"><img src="docs/screenshots/01-perfiles.jpg" alt="¿Quién está viendo?" width="820" /></p>

- Hasta **5 perfiles**, cada uno con su progreso, su lista, su cuenta de Trakt, su color y sus subtítulos.
- Iconos de Bambi y muchos más, o **tu propia foto** subida desde el móvil con un QR.
- **PIN de 4 cifras** por perfil.
- **Perfil infantil** con **edad máxima**: todos los públicos, 7, 12 o 16 años.
- **Peticiones familiares**: un perfil pide un título y un adulto lo aprueba desde Ajustes.

### Trakt

<table>
<tr>
<td width="50%"><img src="docs/screenshots/14-trakt.jpg" alt="Conectar con Trakt" /></td>
<td width="50%"><img src="docs/screenshots/19-puntuar.jpg" alt="Puntuar en Trakt al terminar" /></td>
</tr>
</table>

Cada perfil puede enlazar **su propia cuenta de [Trakt](https://trakt.tv)** con un código o un QR.

- **Lo que ves se apunta solo**, y los vistos van y vienen entre Bambi y Trakt.
- **"Seguir viendo" igual en todas tus teles**: déjala a medias en el salón y retómala en el dormitorio.
- **Mi lista** es tu *watchlist*, y tus **listas personales** salen en Inicio.
- **Puntúa** películas, series y episodios. Si quieres, te lo pregunta al terminar.
- Recomendaciones hechas a tu medida.
- Si Trakt no responde, Bambi sigue funcionando con su progreso local.

### Episodios y estrenos

- Pestaña **Episodios** con lo que ha salido y lo que sale en los **próximos 30 días** de las series que sigues.
- Aviso de capítulos nuevos en las carátulas y, si quieres, **notificaciones** en la tele.

### Buscar

<p align="center"><img src="docs/screenshots/11-buscar.jpg" alt="Buscar" width="820" /></p>

Teclado en pantalla para el mando (ABC o QWERTY, con Ñ), **búsqueda por voz**, búsquedas recientes y resultados al
momento: con «los mi» ya sale *Los Minions*.

### El móvil: mando y configuración

<table>
<tr>
<td width="34%"><img src="docs/screenshots/20-mando-movil.jpg" alt="El móvil como mando" /></td>
<td>

- **Móvil como mando**: escanea el QR y maneja Bambi desde el navegador, con cruceta, reproducción y búsquedas. No
  hay que instalar nada.
- **Configurar desde el móvil**: pon las claves, los addons y las preferencias sin escribir con el mando.
- **Llevar Bambi a otro dispositivo**: pasa ajustes, perfiles, claves y progreso de una tele a otra por la red de
  casa, cifrado con un código de 6 cifras.

Todo va por tu red local, sin pasar por ningún servidor.

</td>
</tr>
</table>

### Temas y ajustes

<table>
<tr>
<td width="50%"><img src="docs/screenshots/21-ajustes.jpg" alt="Ajustes de apariencia" /></td>
<td width="50%"><img src="docs/screenshots/18-salvapantallas.jpg" alt="Salvapantallas" /></td>
</tr>
</table>

- **Cuatro temas**: Bambi, **OLED** (negro puro), **Cristal** y **Clásico**, el diseño de antes con carátulas
  verticales. Además, cada perfil elige su color. Casi todas las
  capturas son con Cristal.
- **Ajustes** con las secciones a la izquierda, sus opciones a la derecha y la explicación de cada una.
- **Salvapantallas** con fondos de películas y series, su logo y la hora.
- **Español o inglés**: menús, títulos, sinopsis y audio preferido.
- **Interfaz ligera** y optimización automática para aparatos con menos potencia.
- Claves guardadas **cifradas** en el aparato y comprobadas al ponerlas.
- Funciona también en **tablets y móviles** con uso táctil básico.

---

## Instalación

1. Descarga el APK de la última versión en [**Releases**](../../releases/latest) (`Bambi-X.Y.Z.apk`).
2. Instálalo en la Shield, o en cualquier Android TV con Android 5.0 o superior:
   - con una app tipo *Downloader* o *Send Files to TV*;
   - o con **adb**: `adb connect IP_DE_LA_TELE` y luego `adb install Bambi-X.Y.Z.apk`.
3. Ábrelo: la **guía de configuración** te lleva paso a paso, también desde el móvil.

### Actualizaciones

Bambi mira sola si hay una versión nueva (o a mano en Ajustes → "Buscar actualizaciones"). Si la hay, avisa con las
novedades y se descarga e instala desde el propio aviso, sin perder perfiles, claves ni progreso. La primera vez
Android pide permitir "Instalar apps desconocidas" para Bambi: el aviso lleva a esa pantalla.

> Recomendado: una **NVIDIA Shield TV** (2019 o Pro). Es donde se prueba todo, incluido Dolby Vision.

### Otras plataformas

- **Windows** (beta): el instalador está en [Releases](../../releases).
- **macOS**: versión de escritorio en la rama [`macos`](../../tree/macos).

---

## Primer arranque: qué necesitas

| Servicio | ¿Obligatorio? | Para qué | Dónde se saca |
|---|---|---|---|
| **TMDB** | Sí | Catálogo, portadas, sinopsis, temporadas, edades | [themoviedb.org/settings/api](https://www.themoviedb.org/settings/api) (gratis) |
| **Servicio debrid** | Sí* | Reproducir y descargar las fuentes | [Real-Debrid](https://real-debrid.com/apitoken), [TorBox](https://torbox.app/settings) u otro de los compatibles |
| **Trakt** | No | Sincronizar "Seguir viendo", vistos y listas | Se enlaza en cada perfil con un código |
| **Addons de Stremio** | No | Más fuentes | La URL del manifiesto de cada addon |
| **SubDL** | No | Más subtítulos externos | [subdl.com/panel/api](https://subdl.com/panel/api) (gratis) |
| **OpenSubtitles.com** | No | Más resultados y los de tu misma versión | [opensubtitles.com/consumers](https://www.opensubtitles.com/consumers) (gratis) |
| **MDBList** | No | Notas de Rotten Tomatoes, Metacritic y Letterboxd | [mdblist.com/preferences](https://mdblist.com/preferences/) (gratis) |

\* Salvo que uses solo addons de Stremio que den enlaces directos.

Torrentio y la búsqueda básica de OpenSubtitles no necesitan clave.

---

## Cómo se usa con el mando

| Dónde | Botón | Qué hace |
|---|---|---|
| Inicio | **Atrás** | Sube a la portada y al menú superior |
| Seguir viendo | **Mantener OK** | Ver la ficha, marcar como visto o quitar |
| Ficha | **OK** en un episodio | Lo reproduce (elige la mejor fuente solo) |
| Ficha | **Mantener OK** en un episodio | Descargar, marcar como visto… |
| Ficha | **Fuentes** | Elegir tú la fuente |
| Fuentes | **Mantener OK** | Descartar una fuente rota |
| Reproductor | **OK** | Pausa / sigue |
| Reproductor | **◀ ▶** | Buscar con miniaturas (OK salta, Atrás vuelve) |
| Reproductor | **▼** | Audio, subtítulos y reproducción |
| Ajustes | **OK** | Cambiar una opción o ver sus respuestas |

---

## Compilar desde el código

Necesitas **JDK 17** y el **Android SDK** (API 37; Gradle 9 y AGP 9). El decodificador AV1 de Media3 ya va precompilado en
`app/libs/`, igual que las librerías nativas de dav1d y la de las miniaturas (se rehace con `tools/thumbs/build.sh`).

1. Crea `local.properties` en la raíz del proyecto, con la ruta del SDK y, si quieres, tus claves como valores
   iniciales (se guardan cifradas en la primera ejecución y desde ahí mandan los Ajustes):

   ```properties
   sdk.dir=/ruta/al/android-sdk

   # Opcionales: valores iniciales de las claves (si no, se ponen en la guía de configuración)
   tmdbApiKey=...
   rdToken=...
   subdlApiKey=...

   # Trakt: crea una app en https://developer.trakt.tv/apps (tipo "Production").
   # Desde oct-2026 Trakt solo da Client ID; el secreto es opcional.
   traktClientId=...
   traktRedirectUri=https://...       # la misma que pusiste al crear la app

   # seedKeys=true → incluye tus claves en el APK (solo para tu APK privado; por defecto NO se incluyen)
   # seedKeys=true

   # Firma de la release (si no, usa la clave de depuración)
   releaseStoreFile=keystore/bambi.keystore
   releaseStorePassword=...
   releaseKeyAlias=...
   releaseKeyPassword=...
   ```

2. Compila:

   ```bash
   ./gradlew assembleBenchmark # "Bambi (pruebas)": se instala al lado de la normal, con sus propios datos, y va igual de rápida
   ./gradlew assembleDebug     # La misma, para depurar (en la tele va bastante más lenta)
   ./gradlew assembleRelease   # "Bambi"
   ```

3. Instala y, para que vaya fluida desde el primer momento, precompila con el perfil de arranque:

   ```bash
   adb install -r app/build/outputs/apk/release/app-release.apk
   adb shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE \
       com.shieldstream.tv/androidx.profileinstaller.ProfileInstallReceiver
   adb shell cmd package compile -m speed-profile -f com.shieldstream.tv
   ```

---

## Cómo está hecho

```mermaid
flowchart LR
    subgraph feature
        home[home<br/>Inicio · Buscar]
        details[details<br/>Fichas · Fuentes]
        player[player<br/>Reproductor · Subtítulos]
        settings[settings<br/>Ajustes · Guía · Perfiles · Trakt]
    end
    subgraph core
        ui[ui<br/>componentes TV]
        domain[domain<br/>casos de uso · contratos]
        data[data<br/>repositorios · Trakt · debrid]
        network[network<br/>Retrofit · OkHttp · DNS]
        media[media<br/>Media3 · DV · AV1 · MKV]
        model[model]
    end
    app --> feature
    feature --> ui & domain
    player --> media
    data --> domain & network
    domain --> model
```

- **Arquitectura**: multi-módulo, *clean* (domain sin Android), **Hilt** para la inyección, estado de cada pantalla
  con `StateFlow` + `sealed interface UiState`.
- **UI**: Jetpack Compose + Compose for TV, foco gestionado a mano para que el mando nunca se pierda.
- **Red**: Retrofit + OkHttp + kotlinx.serialization; DNS propio que esquiva IPs bloqueadas.
- **Reproducción**: Media3 1.6 con renderer propio para Dolby Vision perfil 7, AV1 (libgav1 / dav1d), audio por
  software con FFmpeg y un lector de MKV tolerante.
- **Datos**: claves cifradas con `EncryptedSharedPreferences`; progreso por perfil; Trakt con *device auth*.

---

## Créditos

- Catálogo e imágenes: **[TMDB](https://www.themoviedb.org)**. *This product uses the TMDB API but is not
  endorsed or certified by TMDB.*
- Sincronización: **[Trakt](https://trakt.tv)**.
- Fuentes: **Torrentio**, **Peerflix**, **Comet**, **AIOStreams** y los buscadores públicos citados.
- Saltar intro y créditos: **[IntroDB](https://introdb.app)** (base de datos colaborativa).
- Ideas y lógica de varias funciones (saltar intro, siguiente episodio…) inspiradas en
  **[NuvioTV](https://github.com/NuvioMedia/NuvioTV)** (GPL-3.0).
- Subtítulos: **OpenSubtitles** y **SubDL**. Notas: **MDBList**.
- Muchas funciones de la 1.0.7 vienen de **[Franklix](https://github.com/javiermolinar/franklix)** (GPL-3.0),
  el fork de Bambi de Javier Molina.
- Colaboradores: **[raulfdeztdo](https://github.com/raulfdeztdo)** (versión de escritorio para macOS, en la rama
  `macos`, y mejoras en los próximos estrenos), **[jchicano](https://github.com/jchicano)** (búsqueda por voz y tráiler de portada) y
  **[uxio90](https://github.com/uxio90)** (arreglo de AllDebrid). ¡Gracias!
- Reproducción: **[AndroidX Media3](https://github.com/androidx/media)** y **[dav1d](https://code.videolan.org/videolan/dav1d)**.
  Las miniaturas al buscar se decodifican con **[FFmpeg](https://ffmpeg.org)** (LGPL 2.1 o posterior).
  El lector de MKV tolerante es una copia modificada de `MatroskaExtractor` de Media3 (Apache 2.0).

---

## Licencia

Bambi es **software libre**: puedes usarlo, estudiarlo, modificarlo y compartirlo bajo los términos de la
**GNU General Public License v3.0** ([LICENSE](LICENSE)). Si distribuyes una versión modificada, tiene que seguir
siendo GPL-3.0 y con su código disponible. Las partes de terceros conservan su licencia (el lector de MKV basado en
Media3 es Apache 2.0, compatible con la GPL-3.0).

---

## Aviso legal

Bambi **no aloja, no sube y no distribuye contenido**. Es un cliente que consulta servicios de terceros que
configura cada usuario con sus propias cuentas y claves. Eres responsable de cumplir las leyes de tu país y las
condiciones de los servicios que uses. Bambi no tiene relación con TMDB, Trakt, Real-Debrid, TorBox ni ninguno de los
servicios mencionados, y el nombre "Bambi" no tiene relación con ninguna marca registrada.
