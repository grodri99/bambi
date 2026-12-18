package bambi.desktop.player

/**
 * Evita que el Mac duerma la pantalla mientras se reproduce: mantiene un `caffeinate -d -w <pid>` vivo.
 * `-w` hace que caffeinate termine solo si Bambi muere; aquí solo se para el proceso que arrancó esta instancia.
 */
class KeepAwake(
    private val pid: Long = ProcessHandle.current().pid(),
    private val launch: (List<String>) -> AutoCloseable = { cmd ->
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        AutoCloseable { p.destroy() }
    },
) {
    private var running: AutoCloseable? = null

    @Synchronized fun set(playing: Boolean) {
        if (playing && running == null) {
            running = runCatching { launch(listOf("/usr/bin/caffeinate", "-d", "-w", pid.toString())) }.getOrNull()
        } else if (!playing) stop()
    }

    @Synchronized fun stop() {
        running?.let { runCatching { it.close() } }
        running = null
    }

    companion object { val shared = KeepAwake() }
}
