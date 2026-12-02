# Bambi para móvil y tablet

El proyecto genera dos apps con el mismo código (sabores de Gradle `tv` y `mobile`):

| | Android TV | Móvil y tablet |
|---|---|---|
| Sabor | `tv` | `mobile` |
| `applicationId` | `com.shieldstream.tv` | `com.shieldstream.mobile` |
| Manejo | mando | pantalla táctil |
| Actualización automática | sí (asset `Bambi.apk`) | no (se instala a mano) |

Como tienen distinto `applicationId`, se instalan por separado y no comparten datos (perfiles, claves, progreso).
Las claves y la cuenta de Trakt/debrid se configuran de nuevo en la app móvil.

## Qué cambia en la app móvil

- **Manifiesto:** ya no exige Leanback ni mando, así que Android deja instalarla en móviles y tablets.
  Orientación horizontal en los dos sentidos; girar o cambiar el tamaño de la ventana no reinicia la reproducción.
- **Pantalla completa** (sin barras del sistema; se ven al deslizar desde el borde).
- **Escala de la interfaz:** la interfaz está dibujada para una tele (~540 dp de alto). En un móvil en horizontal
  se reduce la densidad para que quepa igual (`MobileScale.kt`); en una tablet no cambia nada.
- **Intro:** un toque la salta.
- **Reproductor** (`PlayerScreen.kt`, solo con `LocalTouchUi`):
  - un toque muestra u oculta los controles (y cierra el panel de audio/subtítulos si está abierto);
  - doble toque a la izquierda / derecha: −10 s / +10 s; doble toque en el centro: pausa o reanuda;
  - botones de atrás, ajustes (audio, subtítulos, velocidad…), −10 s, pausa/reproducir y +10 s;
  - barra de progreso que se toca o se arrastra (pausa, enseña la miniatura y salta al soltar);
  - los avisos «Siguiente episodio» y «Saltar» son botones.
- El resto de pantallas (inicio, fichas, búsqueda, ajustes) sigue siendo la interfaz de la tele, que ya admite
  toque (todo es pulsable y las filas se desplazan con el dedo).

La app de TV no cambia: los controles táctiles solo se activan en el sabor `mobile`.

## Cómo conseguir el APK

**Con GitHub Actions (sin instalar nada):** sube el proyecto a tu fork en GitHub. El workflow *Build* se ejecuta
solo al hacer push (o a mano desde la pestaña *Actions → Build → Run workflow*). Al terminar, en el resumen de la
ejecución, descarga el artefacto **Bambi-mobile-debug** (zip con el `.apk`). Está firmado con la clave de depuración,
vale para instalar directamente.

**En local** (Android Studio o línea de comandos, con JDK 17 y el SDK de Android):

```bash
./gradlew assembleMobileDebug
# app/build/outputs/apk/mobile/debug/app-mobile-debug.apk
```

Para instalarlo en el móvil o la tablet: copia el `.apk`, ábrelo y permite «instalar apps de origen desconocido»
si Android lo pide, o `adb install -r app-mobile-debug.apk`.

## Pendiente / límites conocidos

- **No se ha compilado ni probado en un dispositivo.** Se escribió sin poder ejecutar Gradle; la sintaxis está
  revisada, pero puede haber algún error de compilación o detalle visual que ajustar al primer build.
- Solo horizontal. Un diseño vertical para móvil (menú inferior, filas apiladas) sería una tarea aparte.
- La búsqueda tiene teclado propio y una opción de teclado del sistema (`SearchScreen.kt`); no se ha comprobado cuál va mejor con el dedo.
- Los textos pequeños de la interfaz de tele quedan algo justos en móviles pequeños (la escala tiene un mínimo de 0,62).
