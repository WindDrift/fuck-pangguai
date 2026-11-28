package io.github.winddrift.fuckpangguai.nfc

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NfcPendingPolicyTest {

    @Test
    fun `pending without timestamp is expired`() {
        assertTrue(NfcPendingPolicy.isExpired(savedAt = 0L, now = 1_000L))
    }

    @Test
    fun `pending stays valid within ttl`() {
        val now = 1_000_000L
        assertFalse(NfcPendingPolicy.isExpired(savedAt = now - 59_999L, now = now))
        assertFalse(NfcPendingPolicy.isExpired(savedAt = now, now = now))
    }

    @Test
    fun `pending expires after ttl`() {
        val now = 1_000_000L
        assertFalse(NfcPendingPolicy.isExpired(savedAt = now - NfcPendingPolicy.TTL_MS, now = now))
        assertTrue(
            NfcPendingPolicy.isExpired(savedAt = now - NfcPendingPolicy.TTL_MS - 1L, now = now),
        )
    }
}
