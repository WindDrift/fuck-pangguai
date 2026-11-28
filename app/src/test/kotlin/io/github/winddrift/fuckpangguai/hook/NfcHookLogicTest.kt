package io.github.winddrift.fuckpangguai.hook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NfcHookLogicTest {

    private val ysjUrl =
        "https://render.alipay.com/p/s/ulink/ysj?s=dc&scheme=alipay%3A%2F%2Fnfc%2Fapp%3Fid%3D20002153%26t%3Dtag"

    @Test
    fun `ysj url matches takeover scope`() {
        assertTrue(NfcHookLogic.matchesTakeoverUri(ysjUrl))
        assertTrue(
            NfcHookLogic.matchesTakeoverUri(
                "https://render.alipay.com/p/s/ulink/ysj/extra?t=abc",
            ),
        )
    }

    @Test
    fun `host and scheme are case insensitive`() {
        assertTrue(
            NfcHookLogic.matchesTakeoverUri(
                "HTTPS://Render.Alipay.com/p/s/ulink/ysj?t=abc",
            ),
        )
    }

    @Test
    fun `other alipay links are rejected`() {
        assertFalse(NfcHookLogic.matchesTakeoverUri("https://render.alipay.com/p/s/other"))
        assertFalse(NfcHookLogic.matchesTakeoverUri("http://render.alipay.com/p/s/ulink/ysj"))
        assertFalse(NfcHookLogic.matchesTakeoverUri("https://example.com/p/s/ulink/ysj"))
        assertFalse(NfcHookLogic.matchesTakeoverUri("alipays://platformapi/startapp"))
        assertFalse(NfcHookLogic.matchesTakeoverUri(""))
        assertFalse(NfcHookLogic.matchesTakeoverUri("not a uri"))
    }

    @Test
    fun `missing mode defaults to takeover`() {
        assertTrue(NfcHookLogic.shouldTakeOver(null, listOf(ysjUrl), relayAvailable = true))
    }

    @Test
    fun `enabled modes take over`() {
        assertTrue(NfcHookLogic.shouldTakeOver("notify", listOf(ysjUrl), relayAvailable = true))
        assertTrue(NfcHookLogic.shouldTakeOver("direct", listOf(ysjUrl), relayAvailable = true))
    }

    @Test
    fun `off mode and unavailable relay fall back`() {
        assertFalse(NfcHookLogic.shouldTakeOver("off", listOf(ysjUrl), relayAvailable = true))
        assertFalse(NfcHookLogic.shouldTakeOver(null, listOf(ysjUrl), relayAvailable = false))
        assertFalse(NfcHookLogic.shouldTakeOver("notify", emptyList(), relayAvailable = true))
        assertFalse(
            NfcHookLogic.shouldTakeOver(
                "notify",
                listOf("https://render.alipay.com/p/s/other"),
                relayAvailable = true,
            ),
        )
    }
}
