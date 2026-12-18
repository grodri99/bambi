package bambi.desktop.secrets

sealed interface SecretsResult {
    data class Loaded(val values: Map<String, String>) : SecretsResult

    /** El llavero existe pero no se pudo leer (permiso denegado u otro fallo): no hay que sobrescribir nada. */
    data object Denied : SecretsResult
}

interface SecretStore {
    fun load(): SecretsResult
    fun save(values: Map<String, String>): Boolean
}

/** Almacén en memoria para pruebas y ejecuciones que no deben tocar el llavero real. */
class InMemorySecretStore(initial: Map<String, String> = emptyMap(), private val denied: Boolean = false) : SecretStore {
    @Volatile var values: Map<String, String> = initial
        private set
    @Volatile var saves = 0
        private set

    override fun load(): SecretsResult = if (denied) SecretsResult.Denied else SecretsResult.Loaded(values)

    override fun save(values: Map<String, String>): Boolean {
        saves++
        this.values = values.toMap()
        return true
    }
}
