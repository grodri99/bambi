package com.shieldstream.tv.data.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BambiBackupTest {

    @Test
    fun `encrypted backup only opens with the right code`() {
        val plain = "{\"format\":1}".toByteArray()
        val sealed = BambiBackup.encrypt(plain, "482173")

        assertArrayEquals(plain, BambiBackup.decrypt(sealed, "482173"))
        assertTrue(runCatching { BambiBackup.decrypt(sealed, "482174") }.isFailure)
    }

    @Test
    fun `secrets, android internals and device caches stay out of the prefs copy`() {
        assertFalse(BambiBackup.isTransferable("secure_prefs"))
        assertFalse(BambiBackup.isTransferable("androidx.work.util.preferences"))
        assertFalse(BambiBackup.isTransferable("WebViewChromiumPrefs"))
        assertFalse(BambiBackup.isTransferable("featured"))
        assertTrue(BambiBackup.isTransferable("profiles"))
        assertTrue(BambiBackup.isTransferable("trakt_sync"))
    }
}
