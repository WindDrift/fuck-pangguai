package io.github.winddrift.fuckpangguai.water

import io.github.winddrift.fuckpangguai.net.ApiException
import io.github.winddrift.fuckpangguai.net.dto.AfterPay
import io.github.winddrift.fuckpangguai.net.dto.BillOrderDto
import io.github.winddrift.fuckpangguai.net.dto.GoodsDetail
import io.github.winddrift.fuckpangguai.net.dto.MsgSyncBean
import io.github.winddrift.fuckpangguai.net.dto.Unlock
import io.github.winddrift.fuckpangguai.net.dto.WaterSync
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WaterSessionRunnerTest {

    @Test
    fun `paid bill ends a restored session without ending the device or creating a charge`() = runTest {
        val water = FakeWater()
        val original = session()
        advanceTimeBy(110_000)
        val result = async {
            runner(original, water, bill = { key ->
                BillOrderDto(id = "paid-id", orderNo = key, orderStatus = 2)
            }).run()
        }
        advanceTimeBy(9_999)
        assertFalse(result.isCompleted)
        runCurrent()
        advanceTimeBy(1)
        runCurrent()

        val outcome = result.await()
        assertEquals(120_000L, testScheduler.currentTime)
        assertEquals(SessionPhase.PAID, outcome.phase)
        assertEquals("paid-id", outcome.payOrderId)
        assertFalse(outcome.releaseAfterTimeout)
        assertFalse(water.calls.any { it == "end" || it == "create" })
    }

    @Test
    fun `a hung sync cannot delay auto end or keep a restarted session active past three minutes`() = runTest {
        val water = FakeWater().apply { readDevice = { awaitCancellation() } }
        val original = session().copy(amount = "1.5", identify = "settlement")
        var persisted = Json.encodeToString(original)
        fun launchSession(initial: WaterSession) = async {
            runner(initial, water, bill = {
                water.calls += "bill"
                BillOrderDto(id = "another-id", orderNo = "another-order", orderStatus = 2)
            }, update = { persisted = Json.encodeToString(it) }).run()
        }
        val first = launchSession(original)
        advanceTimeBy(119_999)
        assertEquals(listOf("sync"), water.calls)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("sync", "bill", "bill", "end", "sync"), water.calls)
        advanceTimeBy(10_000)
        first.cancelAndJoin()
        val restored = Json.decodeFromString<WaterSession>(persisted)
        assertEquals(SessionPhase.ENDING, restored.phase)
        assertEquals(original.startedAt + 120_000L, restored.endRequestedAt)

        val second = launchSession(restored)
        advanceTimeBy(49_999)
        assertFalse(second.isCompleted)
        advanceTimeBy(1)
        runCurrent()
        val outcome = second.await()
        assertTrue(outcome.releaseAfterTimeout)
        assertEquals(SessionPhase.PAY_UNKNOWN, outcome.phase)
        assertEquals(original.orderNo, outcome.orderNo)
        assertEquals(original.accountId, outcome.accountId)
        assertEquals(original.startedAt, outcome.startedAt)
        assertEquals(0L, outcome.endedAt)
        assertEquals(1, water.calls.count { it == "end" })
        assertFalse(water.calls.contains("create"))
    }

    @Test
    fun `externally paid session with stale nonterminal device data releases at the deadline after restart`() = runTest {
        val water = FakeWater().apply { readDevice = { WaterSync(status = 2, workStatus = 2, amount = "1.5", identify = "settlement") } }
        val original = session()
        var persisted = original
        val first = async { runner(original, water, update = { persisted = it }).run() }
        advanceTimeBy(20_000)
        water.readDevice = { WaterSync() }
        advanceTimeBy(10_000)
        assertEquals(SessionPhase.USING, persisted.phase)
        first.cancelAndJoin()

        val restored = Json.decodeFromString<WaterSession>(Json.encodeToString(persisted))
        val outcome = runner(restored, water).run()

        assertEquals(180_000L, testScheduler.currentTime)
        assertTrue(outcome.releaseAfterTimeout)
        assertEquals(SessionPhase.PAY_UNKNOWN, outcome.phase)
        assertEquals("1.5", outcome.amount)
        assertEquals(0L, outcome.endedAt)
        assertFalse(water.calls.contains("create"))
    }

    @Test
    fun `device terminal without usage accepts an already paid unlock bill`() = runTest {
        val water = FakeWater().apply { readDevice = { WaterSync(status = 5) } }
        val initial = session(deviceCanEnd = false)
        val outcome = runner(initial, water, bill = { key ->
            if (key == initial.orderNo) BillOrderDto(orderNo = key, orderStatus = 2) else null
        }).run()

        assertEquals(SessionPhase.PAID, outcome.phase)
        assertEquals(initial.orderNo, outcome.payOrderNo)
        assertFalse(outcome.releaseAfterTimeout)
        assertFalse(water.calls.any { it == "end" || it == "create" })
    }

    @Test
    fun `device terminal without usage does not treat an unpaid unlock bill as settlement`() = runTest {
        val water = FakeWater().apply { readDevice = { WaterSync(status = 5) } }
        val initial = session(deviceCanEnd = false)
        val outcome = runner(initial, water, bill = { key ->
            if (key == initial.orderNo) BillOrderDto(orderNo = key, orderStatus = 0) else null
        }).run()

        assertTrue(outcome.releaseAfterTimeout)
        assertEquals(SessionPhase.PAY_UNKNOWN, outcome.phase)
        assertTrue(outcome.payOrderNo.isBlank())
        assertFalse(water.calls.any { it == "end" || it == "create" })
    }

    @Test
    fun `device terminal status with stale usage alone cannot create a charge`() = runTest {
        val water = FakeWater().apply { readDevice = { WaterSync(status = 3) } }
        val initial = session(deviceCanEnd = false).copy(amount = "1.5", identify = "settlement")
        val outcome = runner(initial, water).run()

        assertEquals(180_000L, testScheduler.currentTime)
        assertTrue(outcome.releaseAfterTimeout)
        assertEquals(SessionPhase.PAY_UNKNOWN, outcome.phase)
        assertFalse(water.calls.any { it == "end" || it == "create" })
    }

    @Test
    fun `a matching paid bill prevents a second charge even after a valid device terminal response`() = runTest {
        val water = FakeWater().apply { readDevice = { WaterSync(status = 5, amount = "1.5", identify = "settlement") } }
        val outcome = runner(session(), water, bill = { key -> BillOrderDto(orderNo = key, orderStatus = 3) }).run()

        assertEquals(SessionPhase.PAID, outcome.phase)
        assertEquals(listOf("sync"), water.calls)
    }

    @Test
    fun `a paid settlement in the recent bill list prevents creating another charge`() = runTest {
        val water = FakeWater().apply { readDevice = { WaterSync(status = 3, amount = "1.5", identify = "settlement") } }
        val outcome = runner(session(), water, recentBills = {
            listOf(
                BillOrderDto(orderNo = "unrelated", orderStatus = 2),
                BillOrderDto(id = "settlement", orderNo = "known-pay-order", orderStatus = 2),
            )
        }).run()

        assertEquals(SessionPhase.PAID, outcome.phase)
        assertEquals("known-pay-order", outcome.payOrderNo)
        assertEquals(listOf("sync"), water.calls)
    }

    @Test
    fun `fresh usage follows the normal settlement and payment path`() = runTest {
        val water = FakeWater().apply { readDevice = { WaterSync(status = 3, amount = "1.5", identify = "settlement") } }
        val outcome = runner(session(), water).run()

        assertFalse(outcome.releaseAfterTimeout)
        assertEquals(SessionPhase.PAID, outcome.phase)
        assertEquals(listOf("sync", "create", "pay"), water.calls)
        assertEquals("pay-order", outcome.payOrderNo)
    }

    @Test
    fun `manual end reconciles an already paid order even while device sync is hanging`() = runTest {
        val water = FakeWater().apply { readDevice = { awaitCancellation() } }
        val runner = runner(session(), water, bill = { key -> BillOrderDto(orderNo = key, orderStatus = 2) })
        val result = async { runner.run() }
        advanceTimeBy(25_000)
        runner.requestEnd()
        runCurrent()

        assertEquals(SessionPhase.PAID, result.await().phase)
        assertEquals(listOf("sync"), water.calls)
        assertEquals(25_000L, testScheduler.currentTime)
    }

    @Test
    fun `paid bill can arrive late even when the device never returns an end status`() = runTest {
        val water = FakeWater().apply { readDevice = { awaitCancellation() } }
        val outcome = runner(session(deviceCanEnd = false), water, bill = { key ->
            if (testScheduler.currentTime >= 124_000) BillOrderDto(orderNo = key, orderStatus = 2) else null
        }).run()

        assertEquals(SessionPhase.PAID, outcome.phase)
        assertEquals(126_000L, testScheduler.currentTime)
        assertFalse(water.calls.any { it == "end" || it == "create" })
    }

    @Test
    fun `a hung end request does not block checking whether the original order was paid`() = runTest {
        val water = FakeWater().apply { endDevice = { awaitCancellation() } }
        val outcome = runner(session(), water, bill = { key ->
            if (testScheduler.currentTime >= 123_000) BillOrderDto(orderNo = key, orderStatus = 2) else null
        }).run()

        assertEquals(SessionPhase.PAID, outcome.phase)
        assertEquals(123_000L, testScheduler.currentTime)
        assertEquals(1, water.calls.count { it == "end" })
        assertFalse(water.calls.contains("create"))
    }

    @Test
    fun `a slow unlock order lookup does not hide the paid settlement bill`() = runTest {
        val water = FakeWater()
        val initial = session().copy(identify = "settlement")
        val outcome = runner(initial, water, bill = { key ->
            if (key == initial.orderNo) awaitCancellation()
            BillOrderDto(orderNo = key, orderStatus = 2)
        }).run()

        assertEquals(SessionPhase.PAID, outcome.phase)
        assertEquals(125_000L, testScheduler.currentTime)
        assertFalse(water.calls.any { it == "end" || it == "create" })
    }

    @Test
    fun `bill lookup failure before creating a charge is not treated as unpaid`() = runTest {
        val water = FakeWater().apply { readDevice = { WaterSync(status = 3, amount = "1.5", identify = "settlement") } }
        val outcome = runner(session(), water, bill = { key ->
            if (testScheduler.currentTime < 4_000) throw ApiException(-1, "查询失败")
            BillOrderDto(orderNo = key, orderStatus = 2)
        }).run()

        assertEquals(SessionPhase.PAID, outcome.phase)
        assertEquals(6_000L, testScheduler.currentTime)
        assertFalse(water.calls.contains("create"))
    }

    @Test
    fun `a matching settlement bill is not recreated if still unpaid`() = runTest {
        val water = FakeWater().apply { readDevice = { WaterSync(status = 3, amount = "1.5", identify = "settlement") } }
        val outcome = runner(session(), water, bill = { key ->
            if (key == "settlement") BillOrderDto(orderNo = key, orderStatus = 0) else null
        }).run()

        assertTrue(outcome.releaseAfterTimeout)
        assertEquals("settlement", outcome.payOrderNo)
        assertEquals(listOf("sync"), water.calls)
    }

    @Test
    fun `restored payment query uses the same hard deadline and keeps the existing payment order`() = runTest {
        val water = FakeWater().apply { readPayment = { awaitCancellation() } }
        val initial = session().copy(
            phase = SessionPhase.SETTLING,
            settleAttempted = true,
            payOrderNo = "existing-pay-order",
            settleStartedAt = 1_700_000_070_000L,
        )
        advanceTimeBy(170_000)
        val outcome = runner(initial, water).run()

        assertEquals(180_000L, testScheduler.currentTime)
        assertTrue(outcome.releaseAfterTimeout)
        assertEquals(SessionPhase.PAY_UNKNOWN, outcome.phase)
        assertEquals(initial.payOrderNo, outcome.payOrderNo)
        assertEquals(listOf("pay"), water.calls)
    }

    @Test
    fun `a hung settlement creation is not sent again after restart`() = runTest {
        val water = FakeWater().apply {
            readDevice = { WaterSync(status = 3, amount = "1.5", identify = "settlement") }
            createPayment = { awaitCancellation() }
        }
        var persisted = session()
        val first = async { runner(persisted, water, update = { persisted = it }).run() }
        advanceTimeBy(100_000)
        first.cancelAndJoin()
        assertEquals(SessionPhase.SETTLING, persisted.phase)
        assertTrue(persisted.settleAttempted)
        assertEquals(listOf("sync", "create"), water.calls)

        val restored = Json.decodeFromString<WaterSession>(Json.encodeToString(persisted))
        val outcome = runner(restored, water).run()

        assertTrue(outcome.releaseAfterTimeout)
        assertEquals(180_000L, testScheduler.currentTime)
        assertEquals(listOf("sync", "create"), water.calls)
    }

    @Test
    fun `a restored payment can be confirmed by its bill while status query is hanging`() = runTest {
        val water = FakeWater().apply { readPayment = { awaitCancellation() } }
        val initial = session().copy(
            phase = SessionPhase.SETTLING,
            settleAttempted = true,
            payOrderNo = "existing-pay-order",
        )
        val outcome = runner(initial, water, bill = { key ->
            BillOrderDto(orderNo = key, orderStatus = 2)
        }).run()

        assertEquals(SessionPhase.PAID, outcome.phase)
        assertEquals(3_000L, testScheduler.currentTime)
        assertEquals(listOf("pay"), water.calls)
    }

    @Test
    fun `settlement order id alone can confirm the paid bill without payment requests`() = runTest {
        val water = FakeWater()
        val initial = session().copy(
            phase = SessionPhase.SETTLING,
            settleAttempted = true,
            payOrderId = "settlement-id",
        )
        var idLookups = 0
        val outcome = runner(
            initial,
            water,
            billById = { id ->
                idLookups++
                BillOrderDto(id = id, orderStatus = 2)
            },
        ).run()

        assertEquals(SessionPhase.PAID, outcome.phase)
        assertEquals(1, idLookups)
        assertTrue(water.calls.isEmpty())
    }

    @Test
    fun `wall clock changes cannot move same boot session deadline`() {
        val original = session()
        assertEquals(
            false,
            sessionDeadlineReached(original, original.startedAt + WATER_SESSION_TIMEOUT_MS + 10_000, 179_999, 1),
        )
        assertEquals(
            true,
            sessionDeadlineReached(original, original.startedAt - 86_400_000, 180_000, 1),
        )
    }

    @Test
    fun `restored session uses wall clock across boot and preserves unknown on negative age`() {
        val original = session()
        assertEquals(false, sessionDeadlineReached(original, original.startedAt + 179_999, 50, 2))
        assertEquals(true, sessionDeadlineReached(original, original.startedAt + 180_000, 50, 2))
        assertEquals(null, sessionDeadlineReached(original, original.startedAt - 1, 50, 2))
        assertEquals(null, sessionDeadlineReached(original.copy(bootCount = -1), original.startedAt + 200_000, 50, 2))
    }

    @Test
    fun `restoring a very old session only releases it locally`() = runTest {
        advanceTimeBy(1_217L * 60_000L)
        val water = FakeWater()
        val outcome = runner(session(), water).run()

        assertTrue(outcome.releaseAfterTimeout)
        assertEquals(SessionPhase.PAY_UNKNOWN, outcome.phase)
        assertTrue(water.calls.isEmpty())
    }

    private fun TestScope.runner(
        initial: WaterSession,
        water: FakeWater,
        bill: suspend (String) -> BillOrderDto? = { null },
        recentBills: suspend (Long) -> List<BillOrderDto> = { emptyList() },
        billById: suspend (String) -> BillOrderDto? = { null },
        update: suspend (WaterSession) -> Unit = {},
    ) = WaterSessionRunner(
        initial = initial,
        repository = water,
        loadBill = bill,
        loadRecentBills = recentBills,
        onUpdate = update,
        clock = { initial.startedAt + testScheduler.currentTime },
        elapsedRealtime = { testScheduler.currentTime },
        loadBillById = billById,
        bootCount = { 1 },
    )

    private fun session(deviceCanEnd: Boolean = true) = WaterSession(
        goodsId = "goods",
        skuId = "sku",
        deviceName = "水机",
        imei = "",
        orderNo = "unlock-order",
        msgId = "msg",
        supportAppUserFinish = deviceCanEnd,
        startedAt = 1_700_000_000_000L,
        startedElapsedRealtime = 0L,
        bootCount = 1,
        accountId = "account",
    )

    private class FakeWater : WaterDataSource {
        val calls = mutableListOf<String>()
        var readDevice: suspend () -> WaterSync = { WaterSync() }
        var endDevice: suspend () -> Unit = {}
        var createPayment: suspend () -> AfterPay = { AfterPay(orderNo = "pay-order") }
        var readPayment: suspend () -> Boolean = { true }

        override suspend fun waterSync(skuId: String): WaterSync {
            calls += "sync"
            return readDevice()
        }

        override suspend fun endWater(goodsId: String) {
            calls += "end"
            endDevice()
        }

        override suspend fun afterPayCreate(identify: String): AfterPay {
            calls += "create"
            return createPayment()
        }

        override suspend fun orderPayStatus(orderNo: String, payType: String): Boolean {
            calls += "pay"
            return readPayment()
        }

        override suspend fun unlock(
            detail: GoodsDetail,
            skuId: String,
            lat: String,
            lng: String,
            payType: String,
            iotBOrderNo: String,
            usePoints: Boolean,
        ): Unlock = error("unexpected unlock")

        override suspend fun msgSync(msgId: String): MsgSyncBean = error("unexpected unlock sync")
        override fun isDeviceReady(bean: MsgSyncBean): Boolean = error("unexpected ready check")
        override suspend fun queryDeviceStarted(orderNo: String): Boolean? = error("unexpected device start check")
    }
}
