# Bambi para macOS: plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** una app de Mac con el Bambi original, reproductor propio y progreso compartido con la tele por Trakt.

**Architecture:** un proyecto Gradle independiente en `desktop/` compila los `.kt` de `core/` y `feature/` con `srcDir`.
Una capa `compat` declara las clases de Android que usan, y `replace` contiene versiones propias de los archivos
excluidos. El reproductor es nuevo: `PlayerSession` (reglas) sobre `VideoEngine` (libmpv).

**Tech Stack:** Kotlin 2.1.21, Compose Multiplatform 1.8.2, KSP 2.1.21-2.0.1, Dagger 2.56.2, Coil 3.2.0, JNA, libmpv.

**Spec:** `docs/superpowers/specs/2026-12-17-bambi-macos-design.md`

## Global Constraints

- No modificar nada dentro de `app/`, `core/` ni `feature/`. `git diff upstream/main -- app core feature` debe salir vacío.
- JDK 17. Wrapper Gradle 9.6.0 de la raíz: `bash ./gradlew -p desktop <tarea>`.
- Textos visibles en español e inglés. Los nuevos van en `desktop/src/main/strings/{values,values-es}/desktop.xml`.
- Datos en `~/Library/Application Support/Bambi/`; cachés en `~/Library/Caches/Bambi/`.
- Ninguna clave en git, registros, pruebas ni capturas. Las pruebas usan carpetas temporales y un almacén en memoria.
- Memoria: JVM con `-Xmx1g`; búfer de mpv `demuxer-max-bytes=150MiB`.
- Los `exclude` de Gradle actúan por ruta sobre todos los `srcDir`. Por eso lo propio vive en
  `desktop/src/main/kotlin/bambi/desktop/{compat,replace}/`, aunque declare el paquete original.
- Versiones ya comprobadas: lifecycle 2.9.0, navigation-compose 2.9.0-beta03 (`org.jetbrains.androidx`), hilt-core
  2.56.2, retrofit 2.11.0, okhttp 4.12.0, nanohttpd 2.3.1, zxing 3.5.3, org.json 20240303.

## Review Focus

1. Cerrar la app (⌘Q) a mitad de un vídeo: el minuto queda guardado y Trakt recibe la pausa (tarea 7).
2. Archivo de preferencias a medio escribir o corrupto: se recupera la copia anterior, no se pierden perfiles (tarea 2).
3. Permiso del llavero denegado: se avisa y no se sobrescriben las claves guardadas (tarea 4).
4. Enlace que se corta a mitad: un reintento en el mismo minuto y, si falla, aviso claro (tarea 7).
5. Abrir sin conexión: la ventana abre y muestra el error con opción de reintentar (tarea 5).

## Mapa de archivos (`desktop/`)

| Ruta | Responsabilidad |
|---|---|
| `build.gradle.kts`, `settings.gradle.kts` | Proyecto, `srcDir`, exclusiones, generación de `R`, empaquetado |
| `.../compat/*.kt` | Clases de `android.*`, `androidx.*`, `coil.*` y `dagger.hilt.android.*` |
| `.../replace/*.kt` | Sustitutos de los archivos excluidos |
| `.../di/DesktopComponent.kt`, `di/ViewModels.kt` | Dagger y `hiltViewModel()` |
| `.../secrets/*.kt` | `SecretStore`, llavero |
| `.../engine/*.kt` | `VideoEngine`, `MpvEngine`, enlaces JNA y superficie de vídeo |
| `.../player/*.kt` | `PlayerSession`, pantalla y paneles |
| `.../Main.kt`, `DesktopNavHost.kt` | Ventana, escala, teclas globales y navegación |

(`...` = `src/main/kotlin/bambi/desktop`. Las pruebas, en `src/test/kotlin/bambi/desktop`.)

---

### Task 1: Motor de vídeo y decisión mpv/VLC

**Files:** Create `desktop/settings.gradle.kts`, `desktop/build.gradle.kts`, `engine/VideoEngine.kt`, `engine/Mpv.kt`,
`engine/MpvEngine.kt`, `engine/VideoSurface.kt`, `engine/EngineProbe.kt`; Test `engine/MpvEngineTest.kt`.

**Interfaces — Produces:**

```kotlin
data class MediaTrack(val id: Int, val kind: TrackKind, val language: String?, val title: String?, val codec: String?, val selected: Boolean)
enum class TrackKind { AUDIO, SUBTITLE }
data class EngineState(val positionMs: Long = 0, val durationMs: Long = 0, val paused: Boolean = true,
    val buffering: Boolean = false, val ready: Boolean = false, val ended: Boolean = false,
    val error: String? = null, val tracks: List<MediaTrack> = emptyList())
interface VideoEngine : AutoCloseable {
    val state: StateFlow<EngineState>
    val frame: StateFlow<ImageBitmap?>
    fun load(url: String, startMs: Long, audioLanguages: List<String>)
    fun setPaused(paused: Boolean); fun seekTo(positionMs: Long)
    fun setSpeed(speed: Float); fun setVolume(percent: Int)
    fun selectTrack(kind: TrackKind, id: Int?)
    fun addSubtitle(file: File); fun setSubtitleDelay(ms: Long)
    fun resize(widthPx: Int, heightPx: Int)
}
@Composable fun VideoSurface(engine: VideoEngine, fit: VideoFit, modifier: Modifier)
```

- [ ] **Step 1:** `brew install mpv` (trae `ffmpeg`). Generar en la carpeta temporal tres vídeos con `ffmpeg`:
  `sdr.mkv` (1080p H.264, 20 s, audio `spa` y `eng`, un SRT `spa`), `hdr.mkv` (3840×2160, HEVC 10 bits, 24 fps,
  BT.2020/PQ, 5 min) y `corto.mkv` (2 s).
- [ ] **Step 2:** Pruebas que fallan, etiquetadas `@Category(NeedsMpv::class)`, con espera máxima de 10 s:
  `load_reports_duration_and_tracks` (`durationMs` entre 19 500 y 20 500; 2 pistas de audio, 1 de subtítulos),
  `load_starts_at_position` (`startMs = 8000` → primera posición ≥ 7 500), `audio_language_is_selected`
  (`listOf("es","spa")` → seleccionada `spa`), `end_of_file_sets_ended`, `missing_url_sets_error`,
  `frame_has_requested_size` (`resize(1280,720)` → 1280×720).
- [ ] **Step 3:** Implementar. `Mpv.kt` carga `libmpv` desde `/opt/homebrew/lib` y, si no está, `/usr/local/lib`.
  Opciones: `vo=libmpv`, `hwdec=videotoolbox`, `config=no`, `ytdl=no`, `sub-auto=no`, `cache=yes`. Dibujo en un hilo
  propio: contexto CGL 3.2 sin ventana, FBO del tamaño de la superficie, `mpv_render_context_render`,
  `glReadPixels` en BGRA y copia a un `Bitmap` de Skia. Nunca se dibuja a más resolución que la superficie.
- [ ] **Step 4:** `bash ./gradlew -p desktop test` → PASS.
- [ ] **Step 5: Decisión.** `EngineProbe` reproduce `hdr.mkv` en una ventana de 2560×1440 durante 5 min y escribe
  fotogramas perdidos, CPU y memoria. Se acepta mpv si pierde < 1 % de fotogramas, usa < 150 % de CPU (de 800 %),
  el proceso queda < 1,5 GB y el color no sale lavado en una captura. Si no, implementar `VlcEngine` con vlcj sobre
  `/Applications/VLC.app`, con la misma interfaz y pruebas. Anotar cifras y elección en `docs/MAC.md` y avisar al usuario.
- [ ] **Step 6:** Commit `feat(mac): motor de vídeo`.

### Task 2: Compatibilidad con Android (datos)

**Files:** Create `compat/Content.kt`, `compat/JsonPreferences.kt`, `compat/Util.kt`, `compat/Net.kt`, `compat/Os.kt`,
`compat/HiltAnnotations.kt`; Test `compat/JsonPreferencesTest.kt`, `compat/UriTest.kt`.

**Interfaces — Produces:** `android.content.Context(dataDir: File, cacheRoot: File)` con `filesDir`, `cacheDir`,
`assets`, `applicationInfo`, `packageName`, `getSharedPreferences`, `deleteSharedPreferences`; `SharedPreferences` y
`Editor`; `android.net.Uri` (`parse`, `encode`, `fromFile`, `host`, `pathSegments`); `android.util.{Log,Base64}`;
`android.os.{Build,SystemClock}`; `@ApplicationContext`, `@HiltViewModel`.

- [ ] **Step 1:** Pruebas que fallan. Preferencias: `all_types_survive_reopen` (string, set, int, long, float,
  boolean conservan tipo y valor), `same_name_returns_same_instance`, `clear_then_put_keeps_only_new`,
  `corrupt_file_recovers_previous_copy` (truncar `profiles.json` → se lee `profiles.json.bak`),
  `concurrent_edits_are_not_lost` (8 hilos × 100 claves → 800). Uri: `encode("a b/ñ&+") == "a%20b%2F%C3%B1%26%2B"`;
  `parse` de una URL con espacios sin codificar no lanza excepción y `host` es el correcto.
- [ ] **Step 2:** Ejecutarlas → FAIL.
- [ ] **Step 3:** Implementar. Escritura atómica: archivo temporal, copia del anterior a `.bak` y `ATOMIC_MOVE`.
  `apply()` actualiza memoria al momento y guarda en un hilo; `Context.flush()` espera a que termine todo.
  `Log` escribe en `~/Library/Logs/Bambi/bambi.log` (5 MB, una rotación). `SDK_INT = 35`, `MODEL = "Mac"`.
- [ ] **Step 4:** Ejecutarlas → PASS. **Step 5:** Commit `feat(mac): compatibilidad de datos`.

### Task 3: Textos en español e inglés

**Files:** Create tarea `generateResources` en `build.gradle.kts`, `replace/Texts.kt`; Test `TextsTest.kt`.

**Interfaces — Produces:** `com.shieldstream.tv.strings.R.{string,plurals}`, `com.shieldstream.tv.ui.R.{drawable,font}`
y `DesktopTexts : Texts` con las mismas funciones públicas que `core/strings/.../Texts.kt`.

- [ ] **Step 1:** Pruebas que fallan: `every_id_has_both_languages` (las 930 cadenas y 2 plurales de hoy; compara los
  dos idiomas, no un número fijo), `format_arguments`, `plural_one_and_other`, `android_escapes` (`\'`, `\n`, `%%`
  y `<![CDATA[` salen como en Android), `language_change_applies` (cambiar `Lang.current` cambia el texto).
- [ ] **Step 2:** FAIL. **Step 3:** La tarea lee los XML de `core/strings` y `desktop/src/main/strings`, genera `R` y un
  JSON por idioma, y copia `core/ui/.../drawable-nodpi`, `font` y `feature/settings/src/main/assets` a los recursos.
- [ ] **Step 4:** PASS. **Step 5:** Commit `feat(mac): textos y recursos`.

### Task 4: Lógica original, llavero e inyección

**Files:** Create `secrets/SecretStore.kt`, `secrets/KeychainSecretStore.kt`, `replace/TokenStore.kt`,
`replace/UpdateRepositoryImpl.kt`, `replace/DownloadsRepositoryDesktop.kt`, `di/DesktopComponent.kt`,
`di/DesktopModule.kt`; Test `TokenStoreTest.kt`, `DesktopComponentTest.kt`.

**Interfaces — Produces:**

```kotlin
sealed interface SecretsResult { data class Loaded(val values: Map<String, String>) : SecretsResult; data object Denied : SecretsResult }
interface SecretStore { fun load(): SecretsResult; fun save(values: Map<String, String>): Boolean }
@Singleton @Component interface DesktopComponent { /* un getter por cada contrato de DataModule y SelectedContentHolder */ }
```

`TokenStore` conserva la API pública original y añade `val available: StateFlow<Boolean>`.

- [ ] **Step 1:** Pruebas que fallan: `secret_survives_reopen`, `seedOnce_does_not_overwrite`,
  `denied_keychain_never_saves` (con `Denied`, `setSecret` no llama a `save` y `available` es `false`),
  `component_builds_every_repository`. Añadir como `srcDir` de prueba `core/model/src/test` y `core/domain/src/test`.
- [ ] **Step 2:** FAIL. **Step 3:** Añadir los `srcDir` de `core/{model,domain,network,data,strings}` y excluir
  `**/data/update/**`, `**/data/security/TokenStore.kt`, `**/strings/Texts.kt`. Llavero: JNA sobre `Security.framework`,
  servicio `Bambi`, cuenta `secrets`, un JSON; no usar el comando `security`, que expone las claves en la lista de
  procesos. `UpdateState.Unsupported`; descargas sin almacenamiento (`NoStorage`). `TraktCredentials` sale de
  `local.properties` de la raíz (`traktClientId`, `traktClientSecret`, `traktRedirectUri`).
- [ ] **Step 4:** `test` → PASS, incluidas las pruebas originales de `model` y `domain`.
- [ ] **Step 5:** Commit `feat(mac): lógica original y llavero`.

### Task 5: Pantallas originales en una ventana

**Files:** Create `compat/{ComposeAndroid,Activity,Coil}.kt`, `di/ViewModels.kt`, `Main.kt`, `DesktopNavHost.kt` y en
`replace/`: `TrailerPreview`, `HomePreloader`, `SoftBackdrop`, `AppRestart`, `UiModule`, `DeviceCapabilityDetector`,
`PlaybackPolicyProvider` (estos dos, en el paquete `com.shieldstream.tv.media`), `ProfileIconPicker`,
`UpdateViewModel`, `EpisodeNotificationsCard` (con el resto de `SettingsHomeCards`), `ProfilePhotoServer`,
`DetailsExtras`; Test `ViewModelsTest.kt`, `ScaleTest.kt`, `OfflineStartTest.kt`.

**Interfaces — Produces:** `fun tvDensity(widthPx: Int, heightPx: Int): Float = min(widthPx / 960f, heightPx / 540f)`;
`hiltViewModel<VM>()` resuelto con un mapa Dagger `Map<Class<*>, Provider<ViewModel>>` en un subcomponente que recibe
`SavedStateHandle`; `DesktopNavHost(component, onExit)` con las rutas de `AppNavHost` salvo las de intro, incluidas
las de configuración desde el móvil. `onOpenTrailer` abre `https://www.youtube.com/watch?v=<clave>` en el navegador.

- [ ] **Step 1:** Pruebas que fallan: `tvDensity(1920,1080) == 2f`, `tvDensity(2560,1440) == 2.6666667f`,
  `every_hilt_view_model_is_registered` (busca `@HiltViewModel` en `feature/{home,details,settings}` y compara con el
  mapa), `home_without_network_shows_error` (OkHttp que falla → estado de error, sin excepción).
- [ ] **Step 2:** FAIL. **Step 3:** Añadir los `srcDir` de `core/ui` y `feature/{home,details,settings}`, excluir lo
  sustituido e implementar. `coil.*` envuelve Coil 3. Capacidades: H.264, HEVC, VP9 y AV1; HDR10, HLG y Dolby Vision
  admitidos, porque el motor los convierte. Ventana inicial 1280×720, mínima 960×540; recuerda tamaño y posición.
- [ ] **Step 4:** `test` → PASS. `bash ./gradlew -p desktop run`: se ve la guía inicial. El usuario introduce sus
  claves; después se comprueban con capturas Perfiles, Inicio, Series, Mi lista, Buscar, ficha, fuentes, Ajustes y la página para el móvil.
- [ ] **Step 5:** Commit `feat(mac): pantallas de Bambi en el Mac`.

### Task 6: Ratón y teclado

**Files:** Create `replace/TvFocus.kt`, `replace/CatalogCard.kt`, `input/InputMode.kt`, `input/BackDispatcher.kt`;
Modify `Main.kt`, `DesktopNavHost.kt`, `compat/Activity.kt`; Test `input/InputTest.kt`.

**Interfaces — Produces:** `object InputMode { var usingMouse: Boolean }`; `BackDispatcher.dispatch(): Boolean`, usado
por `BackHandler`; `val Any.repeatCount: Int` en los paquetes `ui.component` y `home`.

- [ ] **Step 1:** Pruebas de interfaz que fallan (`runComposeUiTest`): `hover_focuses_without_scrolling`,
  `arrow_key_focuses_and_scrolls`, `right_click_runs_long_click`, `escape_goes_back_once`,
  `typing_in_search_updates_query` («dune» sin pulsar antes el campo → `query == "dune"`),
  `typing_in_text_field_does_not_navigate` (flechas y Esc dentro de un campo no cambian de pantalla).
- [ ] **Step 2:** FAIL. **Step 3:** `tvClickable` añade: ratón encima → foco; botón derecho → `onLongClick`. Los
  `BringIntoViewSpec` devuelven 0 si `usingMouse`; se desactiva con cualquier flecha. Botón «‹» arriba a la izquierda
  fuera de `main`, `profiles` y `setup`. Atajos: Esc o ⌘[ volver, ⌘F buscar, ⌘, ajustes, ⌃⌘F pantalla completa.
- [ ] **Step 4:** PASS y repaso manual solo con ratón y solo con teclado. **Step 5:** Commit `feat(mac): ratón y teclado`.

### Task 7: Reglas de reproducción

**Files:** Create `player/PlayerSession.kt`, `player/SourceQueue.kt`, `player/SegmentRules.kt`; Test
`player/PlayerSessionTest.kt`, `player/SegmentRulesTest.kt`, `player/FakeEngine.kt`.

**Interfaces — Consumes:** `VideoEngine`, `SelectedContentHolder`, `ResolveStreamUseCase`, `WatchProgressRepository`,
`TraktRepository`, `SkipSegmentsRepository`, `TrackMemoryRepository`, `SettingsRepository`, `ProfileRepository`.
**Produces:** `PlayerSession(...): ViewModel` con `ui: StateFlow<PlayerUi>`, `start()`, `togglePause()`,
`seekBy(ms)`, `seekTo(ms)`, `selectTrack(...)`, `skipSegment()`, `playNextNow()`, `dismissNextUp()`, `cycleSpeed()`,
`cycleSleepTimer()`, `close()`; y `goNext`, `backToSources: SharedFlow<Unit>`.

Reglas copiadas de `PlayerViewModel` y `SourceFailoverController`: guardar cada 10 s; reanudar si `isResumable`;
máximo 8 fuentes por cola y 3 saltos por idioma; vídeo de error si dura < 4 min y la fuente dice ≥ 150 MB; tarjeta de
siguiente episodio con cuenta de 10 s, o en el último 1 % (mínimo 20 s) sin datos de créditos, y solo si dura > 5 min.

- [ ] **Step 1:** Pruebas que fallan con `FakeEngine` y tiempo virtual: `resumes_at_saved_position`,
  `from_start_ignores_saved_position`, `saves_every_ten_seconds`, `failed_source_tries_next`,
  `manual_pick_failure_returns_to_sources`, `missing_spanish_audio_switches_source`, `error_slate_switches_source`,
  `intro_is_auto_skipped_once`, `next_up_counts_down_and_advances`, `dismissed_next_up_does_not_advance`,
  `end_marks_watched_and_scrobbles_stop`, `remembered_audio_is_applied`,
  `drop_mid_playback_retries_once_at_same_position` (segundo fallo → `PlayerUi.Error`) y
  `close_saves_position_and_scrobbles_pause`.
- [ ] **Step 2:** FAIL. **Step 3:** Implementar. Al salir de la app, `Main` llama a `close()`, a `Context.flush()` y
  espera hasta 2 s el envío a Trakt.
- [ ] **Step 4:** PASS. **Step 5:** Commit `feat(mac): reglas de reproducción`.

### Task 8: Pantalla del reproductor

**Files:** Create `player/PlayerScreen.kt`, `player/PlayerControls.kt`, `player/TracksPanel.kt`, `player/KeepAwake.kt`;
Modify `DesktopNavHost.kt`; Test `player/PlayerScreenTest.kt`.

- [ ] **Step 1:** Pruebas de interfaz que fallan: `space_toggles_pause`, `arrows_seek_ten_seconds`,
  `click_on_bar_seeks` (clic al 50 % de 100 min → 50 min ± 1 %), `controls_hide_after_three_seconds`,
  `escape_leaves_fullscreen_then_player`, `error_shows_message_and_back`.
- [ ] **Step 2:** FAIL. **Step 3:** Barra con tiempo y arrastre, pausa, ±10 s, volumen, velocidad, formato de imagen,
  temporizador, pistas, siguiente episodio y pantalla completa. Doble clic o F: pantalla completa; ↑/↓: volumen;
  M: silencio. El cursor se oculta con los controles. `KeepAwake` mantiene vivo `caffeinate -d -w <pid>` solo mientras
  se reproduce.
- [ ] **Step 4:** PASS y prueba real con una película y dos episodios seguidos. **Step 5:** Commit `feat(mac): reproductor`.

### Task 9: Subtítulos externos

**Files:** Create `player/SubtitleSession.kt`, `player/SubtitlesPanel.kt`; Modify `engine/VideoEngine.kt`,
`engine/MpvEngine.kt`, `player/TracksPanel.kt`; Test `player/SubtitleSessionTest.kt`.

**Interfaces — Consumes:** `SubtitleRepository.search/download`, `VideoEngine.addSubtitle/setSubtitleDelay`.

- [ ] **Step 1:** Pruebas que fallan: `search_lists_results_for_language`, `download_adds_and_selects_track`,
  `failed_download_keeps_current_subtitle`, `offset_moves_in_250_ms_steps`, `new_source_resets_offset`,
  `appearance_settings_reach_engine` (tamaño, color, borde).
- [ ] **Step 2:** FAIL. **Step 3:** Implementar; `VideoEngine` gana `setSubtitleStyle(appearance: SubtitleAppearance)`.
- [ ] **Step 4:** PASS. **Step 5:** Commit `feat(mac): subtítulos externos`.

### Task 10: App instalable y comprobación completa

**Files:** Modify `desktop/build.gradle.kts`, `README.md` (una línea que enlaza a la guía); Create `docs/MAC.md`,
`desktop/packaging/icon.icns` (desde `core/ui/.../bambi_logo.png`), `.github/workflows/mac.yml` (solo compila y prueba).

- [ ] **Step 1:** Empaquetar con `bash ./gradlew -p desktop createDistributable`: `Bambi.app`, identificador
  `io.github.raulfdeztdo.bambi`, `-Xmx1g`. Sin `mpv` instalado, la app lo explica y muestra `brew install mpv`.
- [ ] **Step 2:** `docs/MAC.md`: requisitos, instalar, registrar la app de Trakt, atajos, límites y cómo traer mejoras
  (`git fetch upstream && git merge upstream/main && bash ./gradlew -p desktop test`).
- [ ] **Step 3:** Comprobar con `Bambi.app`: las claves siguen tras reabrir; una película dejada a medias en la tele
  aparece en el Mac y se reanuda en su minuto, y al revés; 30 min de vídeo 4K sin cortes ni subida continua de memoria.
- [ ] **Step 4:** `git diff upstream/main -- app core feature` vacío; si hay SDK de Android, `assembleDebug` compila.
- [ ] **Step 5:** Commit `feat(mac): app instalable y guía`.
