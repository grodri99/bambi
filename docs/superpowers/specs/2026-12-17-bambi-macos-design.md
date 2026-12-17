# Bambi para macOS: diseño

Fecha: 17-12-2026 · Estado: enfoque aprobado en la conversación («Adapta el original») · Rama: `macos`

## Para qué

Tener en el Mac el mismo Bambi de la tele, y poder seguir en uno lo que se deja a medias en el otro (a través de Trakt).

## Qué incluye la primera versión

- App de Mac normal (`Bambi.app`), con ventana y pantalla completa, con el aspecto de Bambi.
- Guía inicial, perfiles, Inicio, «Seguir viendo», Mi lista, búsqueda, fichas, fuentes, Trakt y ajustes.
- Reproductor dentro de la app: audio, subtítulos (del archivo y externos), reanudar, saltar intro, siguiente episodio.
- Ratón y teclado en todas las pantallas.
- Claves y sesiones de Trakt en el llavero de macOS.

## Qué queda fuera por ahora

- Descargas, miniaturas al avanzar, avisos de episodios nuevos, tráiler dentro de la portada, animación de entrada,
  actualización automática y sincronización automática de subtítulos (el ajuste manual del desfase sí entra).
- Salida HDR o Dolby Vision real: el vídeo HDR se ve convertido a SDR con el color corregido.
- Repartir la app a otras personas: no va firmada por Apple y usa el `mpv` instalado con Homebrew.

## Qué la haría un fracaso

- Que traer mejoras del Bambi original obligue a rehacer trabajo.
- Que la versión de Android deje de compilar o cambie.
- Que se pierda el progreso o haya que volver a meter las claves.

## Límites

- Licencia GPL-3.0; el repositorio del fork es público: ninguna clave entra en git.
- Equipo de referencia: MacBook Air M1, 8 GB, macOS 27, monitor de 2560×1440.
- Las carpetas `app/`, `core/` y `feature/` no se modifican.

## Enfoques considerados

1. **Partir de la versión de peporuiz.** Lo más rápido, pero abre el vídeo en VLC/IINA y no tiene perfiles, Trakt ni
   minuto de reanudación. Descartado: no cumple el objetivo.
2. **Adaptar el original (elegido).** Más trabajo inicial; conserva todas las reglas de Bambi.
3. **Emulador de Android.** Pesado para 8 GB de memoria e incómodo para vídeo. Descartado.

Dentro del 2 había dos formas de hacerlo:

- **Convertir los módulos a Kotlin Multiplatform.** Más ortodoxo, pero toca casi todos los archivos y cada mejora del
  original daría conflictos.
- **Proyecto aparte en `desktop/` que compila los archivos originales (elegido).** Una capa pequeña imita las pocas
  piezas de Android que usan, y los archivos muy atados a Android se sustituyen por una versión propia.

Comprobado el 17-12-2026 compilando en el Mac: la capa de lógica (`core/model`, `domain`, `network`, `data`) solo
necesitó imitar unas pocas clases. En las pantallas quedaban 290 errores, la mayoría en ocho archivos. Es una
comprobación de compilación: todavía no se ha ejecutado nada.

## Cómo queda por dentro

- **Compatibilidad:** preferencias en archivos JSON, carpetas de datos, textos en español e inglés, imágenes.
- **Llavero:** una sola entrada con todas las claves, para que macOS pida permiso una vez y no una por clave.
- **Escala:** las pantallas están dibujadas para 960×540 puntos; se escalan al tamaño de la ventana.
- **Ratón:** pasar por encima enfoca sin mover la lista; clic es OK; clic derecho es «mantener OK»; hay botón de volver.
- **Reproductor:** `libmpv` decodifica y corrige el color en la gráfica, y la imagen se pinta dentro de la ventana.
  Es lo primero que se prueba. Si no cumple los criterios del plan, se usa el motor de VLC con los mismos controles.

## Decisiones mías, por si quieres cambiarlas

- El identificador de Trakt se pone en `local.properties` (archivo que git ignora), igual que en el original.
- La opción «Descargar» sigue apareciendo en las fichas y avisará de que no hay almacenamiento: ocultarla obligaría a
  mantener una copia propia de esa pantalla.
- «Tráiler» abre YouTube en el navegador.
- La configuración desde el móvil, que iba a quedar para más adelante, entra ya: reutiliza las pantallas originales.
