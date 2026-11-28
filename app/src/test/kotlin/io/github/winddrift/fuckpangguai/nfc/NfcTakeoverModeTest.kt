package io.github.winddrift.fuckpangguai.nfc

import org.junit.Assert.assertEquals
import org.junit.Test

class NfcTakeoverModeTest {

    @Test
    fun `missing value defaults to notify`() {
        assertEquals(NfcTakeoverMode.Notify, NfcTakeoverMode.fromStored(null))
        assertEquals(NfcTakeoverMode.Notify, NfcTakeoverMode.fromStored(""))
        assertEquals(NfcTakeoverMode.Notify, NfcTakeoverMode.fromStored("unknown"))
    }

    @Test
    fun `stored values round trip`() {
        NfcTakeoverMode.entries.forEach { mode ->
            assertEquals(mode, NfcTakeoverMode.fromStored(mode.stored))
        }
    }
}
