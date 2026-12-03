package io.github.winddrift.fuckpangguai.confirm

import io.github.winddrift.fuckpangguai.device.ResolvedDevice
import io.github.winddrift.fuckpangguai.net.dto.GoodsDetail
import io.github.winddrift.fuckpangguai.net.dto.PayChannelRoute
import io.github.winddrift.fuckpangguai.net.dto.ScanV2Bean
import io.github.winddrift.fuckpangguai.net.dto.Sku
import io.github.winddrift.fuckpangguai.nfc.NfcPayload
import io.github.winddrift.fuckpangguai.storage.ConfirmedDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadlessUnlockTest {

    private val confirmed = ConfirmedDevice(
        goodsId = "g1",
        skuId = "s1",
        channelMethod = 1,
        deviceName = "饮水机",
        updatedAt = 0L,
    )

    private fun payload(sn: String? = null, nqt: String? = null, imei: String? = null, tagId: String? = null) =
        NfcPayload(
            rawUrl = "https://render.alipay.com/p/s/ulink/ysj",
            uid = null,
            tagId = tagId,
            alipayServiceId = null,
            sn = sn,
            nqt = nqt,
            imei = imei,
        )

    private fun ready(
        locationPhase: LocationPhase = LocationPhase.Ready,
        location: LocationSnapshot? = LocationSnapshot("30.000000", "120.000000"),
        dryRun: Boolean = false,
    ) = ConfirmReady(
        device = ResolvedDevice(
            scan = ScanV2Bean(id = "g1"),
            detail = GoodsDetail(goodsId = "g1", name = "饮水机"),
            sourceKey = "SN",
            sourceValue = "sn1",
        ),
        skus = listOf(Sku(skuId = "s1")),
        channels = listOf(PayChannelRoute(method = 1)),
        selectedSkuIndex = 0,
        selectedChannelIndex = 0,
        location = location,
        locationPhase = locationPhase,
        oneTap = false,
        dryRun = dryRun,
        confirmed = true,
    )

    @Test
    fun `direct key prefers sn then nqt then imei`() {
        assertEquals("SN" to "s", NfcUnlockGate.directKey(payload(sn = "s", nqt = "n", imei = "i")))
        assertEquals("NQT" to "n", NfcUnlockGate.directKey(payload(nqt = "n", imei = "i")))
        assertEquals("IMEI" to "i", NfcUnlockGate.directKey(payload(imei = "i")))
        assertNull(NfcUnlockGate.directKey(payload(tagId = "t")))
        assertNull(NfcUnlockGate.directKey(payload(sn = " ")))
    }

    @Test
    fun `unconfirmed device falls back`() {
        val decision = NfcUnlockGate.evaluate(ready(), confirmed = null)
        assertTrue(decision is GateDecision.Fallback)
    }

    @Test
    fun `dry run unlocks without location`() {
        val decision = NfcUnlockGate.evaluate(
            ready(locationPhase = LocationPhase.Fetching, location = null, dryRun = true),
            confirmed,
        )
        assertEquals(GateDecision.Unlock, decision)
    }

    @Test
    fun `failed location falls back and fetching waits`() {
        assertTrue(
            NfcUnlockGate.evaluate(ready(locationPhase = LocationPhase.Failed, location = null), confirmed)
                is GateDecision.Fallback,
        )
        assertEquals(
            GateDecision.WaitLocation,
            NfcUnlockGate.evaluate(ready(locationPhase = LocationPhase.Fetching, location = null), confirmed),
        )
        assertEquals(
            GateDecision.WaitLocation,
            NfcUnlockGate.evaluate(ready(location = null), confirmed),
        )
    }

    @Test
    fun `ready location unlocks`() {
        assertEquals(GateDecision.Unlock, NfcUnlockGate.evaluate(ready(), confirmed))
    }
}