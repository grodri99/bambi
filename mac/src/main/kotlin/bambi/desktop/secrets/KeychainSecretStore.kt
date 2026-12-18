package bambi.desktop.secrets

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Acceso de bajo nivel al llavero: devuelve el OSStatus y, al leer, los bytes. */
interface KeychainBackend {
    fun read(service: String, account: String): Pair<Int, ByteArray?>
    fun write(service: String, account: String, data: ByteArray): Int
}

/**
 * Todas las claves viajan en UN elemento (servicio "Bambi", cuenta "secrets") con un JSON.
 * "No encontrado" es un llavero vacío; cualquier otro fallo de lectura es Denied.
 */
class KeychainSecretStore(
    private val backend: KeychainBackend = JnaKeychain(),
    private val service: String = "Bambi",
    private val account: String = "secrets",
) : SecretStore {
    override fun load(): SecretsResult {
        val (status, data) = runCatching { backend.read(service, account) }.getOrElse { return SecretsResult.Denied }
        if (status == ERR_NOT_FOUND) return SecretsResult.Loaded(emptyMap())
        if (status != 0 || data == null) return SecretsResult.Denied
        return runCatching {
            SecretsResult.Loaded(Json.parseToJsonElement(data.decodeToString()).jsonObject.mapValues { it.value.jsonPrimitive.content })
        }.getOrDefault(SecretsResult.Denied)
    }

    override fun save(values: Map<String, String>): Boolean = runCatching {
        val json = JsonObject(values.mapValues { JsonPrimitive(it.value) }).toString()
        backend.write(service, account, json.encodeToByteArray()) == 0
    }.getOrDefault(false)

    private companion object {
        const val ERR_NOT_FOUND = -25300
    }
}

/** JNA sobre Security.framework (SecItem*). No se usa el comando `security`: expone las claves en la lista de procesos. */
class JnaKeychain : KeychainBackend {
    private interface CF : Library {
        fun CFStringCreateWithCString(alloc: Pointer?, s: String, encoding: Int): Pointer
        fun CFDataCreate(alloc: Pointer?, bytes: ByteArray, len: Long): Pointer
        fun CFDataGetLength(d: Pointer): Long
        fun CFDataGetBytePtr(d: Pointer): Pointer
        fun CFDictionaryCreate(alloc: Pointer?, keys: Pointer, values: Pointer, n: Long, kcb: Pointer?, vcb: Pointer?): Pointer
        fun CFRelease(p: Pointer)
    }

    private interface Sec : Library {
        fun SecItemCopyMatching(query: Pointer, result: PointerByReference): Int
        fun SecItemAdd(attrs: Pointer, result: Pointer?): Int
        fun SecItemUpdate(query: Pointer, attrs: Pointer): Int
    }

    private val cf by lazy { Native.load("CoreFoundation", CF::class.java) }
    private val sec by lazy { Native.load("Security", Sec::class.java) }
    private val cfLib by lazy { NativeLibrary.getInstance("CoreFoundation") }
    private val secLib by lazy { NativeLibrary.getInstance("Security") }

    private fun secConst(name: String): Pointer = secLib.getGlobalVariableAddress(name).getPointer(0)
    private fun cfConst(name: String): Pointer = cfLib.getGlobalVariableAddress(name).getPointer(0)
    private fun str(s: String) = cf.CFStringCreateWithCString(null, s, 0x08000100)

    private fun dict(entries: List<Pair<Pointer, Pointer>>): Pointer {
        val keys = Memory(8L * entries.size)
        val vals = Memory(8L * entries.size)
        entries.forEachIndexed { i, (k, v) -> keys.setPointer(8L * i, k); vals.setPointer(8L * i, v) }
        return cf.CFDictionaryCreate(
            null, keys, vals, entries.size.toLong(),
            cfLib.getGlobalVariableAddress("kCFTypeDictionaryKeyCallBacks"),
            cfLib.getGlobalVariableAddress("kCFTypeDictionaryValueCallBacks"),
        )
    }

    private fun baseQuery(service: String, account: String, release: MutableList<Pointer>): List<Pair<Pointer, Pointer>> {
        val s = str(service).also(release::add)
        val a = str(account).also(release::add)
        return listOf(
            secConst("kSecClass") to secConst("kSecClassGenericPassword"),
            secConst("kSecAttrService") to s,
            secConst("kSecAttrAccount") to a,
        )
    }

    override fun read(service: String, account: String): Pair<Int, ByteArray?> {
        val release = mutableListOf<Pointer>()
        try {
            val query = dict(
                baseQuery(service, account, release) + listOf(
                    secConst("kSecReturnData") to cfConst("kCFBooleanTrue"),
                    secConst("kSecMatchLimit") to secConst("kSecMatchLimitOne"),
                ),
            ).also(release::add)
            val out = PointerByReference()
            val status = sec.SecItemCopyMatching(query, out)
            if (status != 0) return status to null
            val data = out.value ?: return -1 to null
            try {
                val bytes = cf.CFDataGetBytePtr(data).getByteArray(0, cf.CFDataGetLength(data).toInt())
                return 0 to bytes
            } finally {
                cf.CFRelease(data)
            }
        } finally {
            release.forEach(cf::CFRelease)
        }
    }

    override fun write(service: String, account: String, data: ByteArray): Int {
        val release = mutableListOf<Pointer>()
        try {
            val base = baseQuery(service, account, release)
            val value = cf.CFDataCreate(null, data, data.size.toLong()).also(release::add)
            val dataEntry = secConst("kSecValueData") to value
            val update = sec.SecItemUpdate(dict(base).also(release::add), dict(listOf(dataEntry)).also(release::add))
            if (update != -25300) return update
            return sec.SecItemAdd(dict(base + dataEntry).also(release::add), null)
        } finally {
            release.forEach(cf::CFRelease)
        }
    }
}
