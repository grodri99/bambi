package bambi.desktop

import bambi.desktop.secrets.InMemorySecretStore
import bambi.desktop.secrets.KeychainBackend
import bambi.desktop.secrets.KeychainSecretStore
import bambi.desktop.secrets.SecretsResult
import com.shieldstream.tv.data.security.TokenStore
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class TokenStoreTest {
    @Test fun secret_survives_reopen() {
        val backing = InMemorySecretStore()
        TokenStore(backing).setSecret(TokenStore.RD_TOKEN, "abc")
        val reopened = TokenStore(backing)
        assertEquals("abc", reopened.token)
        reopened.token = null
        assertNull(TokenStore(backing).token)
    }

    @Test fun seedOnce_does_not_overwrite() {
        val backing = InMemorySecretStore()
        val s = TokenStore(backing)
        s.setSecret("k", "A")
        s.seedOnce("k", "B")
        assertEquals("A", s.getSecret("k"))
        s.seedOnce("n", "X")
        assertEquals("X", s.getSecret("n"))
        s.setSecret("n", null)
        s.seedOnce("n", "Y")
        assertNull(TokenStore(backing).getSecret("n"))
    }

    @Test fun denied_keychain_never_saves() {
        val backing = InMemorySecretStore(mapOf("rd_token" to "keep"), denied = true)
        val s = TokenStore(backing)
        assertFalse(s.available.value)
        s.setSecret("rd_token", "new")
        s.seedOnce("tmdb_key", "k")
        assertEquals(0, backing.saves)
        assertEquals("keep", backing.values["rd_token"])
    }

    @Test fun failed_save_is_reported_until_one_works() {
        val backend = object : bambi.desktop.secrets.SecretStore {
            var ok = false
            override fun load() = SecretsResult.Loaded(emptyMap())
            override fun save(values: Map<String, String>) = ok
        }
        val s = TokenStore(backend)
        s.setSecret("rd_token", "x")
        assertTrue(s.saveFailed.value)
        backend.ok = true
        s.setSecret("rd_token", "x")
        assertFalse(s.saveFailed.value)
    }

    private class FakeBackend(var status: Int, var data: ByteArray?) : KeychainBackend {
        var writes = 0
        override fun read(service: String, account: String) = status to data
        override fun write(service: String, account: String, data: ByteArray): Int { writes++; this.data = data; return 0 }
    }

    @Test fun keychain_item_not_found_is_empty_not_denied() {
        assertEquals(SecretsResult.Loaded(emptyMap()), KeychainSecretStore(FakeBackend(-25300, null)).load())
        assertEquals(SecretsResult.Denied, KeychainSecretStore(FakeBackend(-128, null)).load())
        assertEquals(SecretsResult.Denied, KeychainSecretStore(FakeBackend(0, "no json".toByteArray())).load())
        val b = FakeBackend(0, null)
        val store = KeychainSecretStore(b)
        assertTrue(store.save(mapOf("a" to "ñ\"1")))
        b.status = 0
        assertEquals(SecretsResult.Loaded(mapOf("a" to "ñ\"1")), store.load())
    }
}
