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

    private class FakeDevices(private val device: ResolvedDevice) :
        io.github.winddrift.fuckpangguai.scan.ScanDeviceSource {
        var lastKey: String? = null
        var lastValue: String? = null
        override suspend fun resolve(key: String, value: String): ResolvedDevice {
            lastKey = key
            lastValue = value
            return device
        }
        override suspend fun prefetchPlans(device: ResolvedDevice) = Unit
    }

    private class FakeTags(private val binding: io.github.winddrift.fuckpangguai.nfc.NfcTagBinding?) :
        io.github.winddrift.fuckpangguai.nfc.NfcTagSource {
        override suspend fun find(tagId: String) = binding
        override suspend fun bind(binding: io.github.winddrift.fuckpangguai.nfc.NfcTagBinding) = Unit
    }

    private class FakeConfig(private val record: ConfirmedDevice?) :
        io.github.winddrift.fuckpangguai.storage.DeviceConfigSource {
        override suspend fun find(goodsId: String) = record?.takeIf { it.goodsId == goodsId }
        override suspend fun save(device: ConfirmedDevice) = Unit
    }

    private fun controller(
        devices: FakeDevices,
        tags: FakeTags = FakeTags(null),
        config: FakeConfig = FakeConfig(confirmed),
    ) = HeadlessUnlockController(
        deviceRepository = devices,
        tagStore = tags,
        configStore = config,
        confirmFactory = { error("prepare 不应创建 ConfirmController") },
        startSession = { error("prepare 不应启动会话") },
    )

    private val device = ResolvedDevice(
        scan = ScanV2Bean(id = "g1"),
        detail = GoodsDetail(goodsId = "g1", name = "饮水机"),
        sourceKey = "SN",
        sourceValue = "sn1",
    )

    @Test
    fun `prepare resolves sn and looks up confirmed record`() = kotlinx.coroutines.test.runTest {
        val devices = FakeDevices(device)
        val prepared = controller(devices).prepare(payload(sn = "sn1"))
        assertEquals("SN", devices.lastKey)
        assertEquals("sn1", devices.lastValue)
        assertEquals(confirmed, prepared?.confirmed)
    }

    @Test
    fun `prepare resolves bound tag by sn`() = kotlinx.coroutines.test.runTest {
        val devices = FakeDevices(device)
        val binding = io.github.winddrift.fuckpangguai.nfc.NfcTagBinding(
            tagId = "t1", sn = "sn9", deviceName = "饮水机", goodsId = "g1", updatedAt = 0L,
        )
        val prepared = controller(devices, tags = FakeTags(binding)).prepare(payload(tagId = "t1"))
        assertEquals("SN", devices.lastKey)
        assertEquals("sn9", devices.lastValue)
        assertEquals(confirmed, prepared?.confirmed)
    }

    @Test
    fun `prepare returns null for unbound tag or empty payload`() = kotlinx.coroutines.test.runTest {
        assertNull(controller(FakeDevices(device)).prepare(payload(tagId = "t1")))
        assertNull(controller(FakeDevices(device)).prepare(payload()))
    }

    @Test
    fun `prepare keeps unconfirmed device with null record`() = kotlinx.coroutines.test.runTest {
        val prepared = controller(FakeDevices(device), config = FakeConfig(null)).prepare(payload(sn = "sn1"))
        assertEquals(device, prepared?.device)
        assertNull(prepared?.confirmed)
    }
}