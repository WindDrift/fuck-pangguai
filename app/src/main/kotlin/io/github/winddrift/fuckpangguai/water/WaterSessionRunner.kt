package io.github.winddrift.fuckpangguai.water

import io.github.winddrift.fuckpangguai.diagnostics.DiagSink
import io.github.winddrift.fuckpangguai.diagnostics.NoopDiagSink
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagFlow
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagLevel
import io.github.winddrift.fuckpangguai.history.matchesKeys
import io.github.winddrift.fuckpangguai.history.matchesOrderId
import io.github.winddrift.fuckpangguai.history.matchesOrderNo
import io.github.winddrift.fuckpangguai.net.dto.BillOrderDto
import io.github.winddrift.fuckpangguai.net.dto.WaterSync
import io.github.winddrift.fuckpangguai.net.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

internal const val WATER_SESSION_TIMEOUT_MS = 180_000L
private const val AUTO_SETTLE_MS = 120_000L
private const val BILL_LOOKUP_TIMEOUT_MS = 5_000L
private const val BILL_RETRY_MS = 3_000L
private const val RECENT_BILL_RETRY_MS = 15_000L

internal fun sessionDeadlineReached(
    session: WaterSession,
    nowWall: Long,
    nowElapsed: Long,
    currentBootCount: Int,
): Boolean? = sessionAgeMillis(session, nowWall, nowElapsed, currentBootCount)
    ?.let { it >= WATER_SESSION_TIMEOUT_MS }

internal fun sessionAgeMillis(
    session: WaterSession,
    nowWall: Long,
    nowElapsed: Long,
    currentBootCount: Int,
): Long? {
    if (currentBootCount < 0 || session.bootCount < 0) return null
    if (currentBootCount == session.bootCount) {
        val age = nowElapsed - session.startedElapsedRealtime
        return age.takeIf { it >= 0L }
    }
    val age = nowWall - session.startedAt
    return age.takeIf { it >= 0L }
}

internal fun WaterSession.timedOut(now: Long): WaterSession = copy(
    phase = SessionPhase.PAY_UNKNOWN,
    error = if (endedAt > 0L || settleStartedAt > 0L) {
        "结算确认超时，请到原 App 核对账单"
    } else {
        "未确认设备结束，请到设备或原 App 核对"
    },
    updatedAt = now,
    settleEndedAt = settleEndedAt.takeIf { it > 0L } ?: now.takeIf { settleStartedAt > 0L } ?: 0L,
    releaseAfterTimeout = true,
)

internal class WaterSessionRunner(
    initial: WaterSession,
    private val repository: WaterDataSource,
    private val loadBill: suspend (String) -> BillOrderDto?,
    private val loadRecentBills: suspend (Long) -> List<BillOrderDto>,
    private val onUpdate: suspend (WaterSession) -> Unit,
    private val clock: () -> Long,
    private val elapsedRealtime: () -> Long,
    private val loadBillById: suspend (String) -> BillOrderDto? = { null },
    private val bootCount: () -> Int = { -1 },
    private val diagnostics: DiagSink = NoopDiagSink,
) {
    private var session = initial
    private val endRequests = Channel<Unit>(Channel.CONFLATED)
    private var manualEndRequested = false

    fun requestEnd() {
        endRequests.trySend(Unit)
    }

    suspend fun run(): WaterSession {
        val startElapsed = elapsedRealtime()
        val ageAtStart = sessionAgeMillis(session, clock(), startElapsed, bootCount())
            ?: return session.timedOut(clock()).copy(
                error = "无法确认接水会话时钟基准，请到原 App 核对账单",
            )
        fun remaining(limit: Long): Long = limit - ageAtStart - (elapsedRealtime() - startElapsed)

        return withTimeoutOrNull(remaining(WATER_SESSION_TIMEOUT_MS)) {
            if (session.phase == SessionPhase.SETTLING) {
                if (session.payOrderNo.isNotBlank() && session.settleAttempted) verifyPayment() else awaitBill()
            } else {
                // 两分钟只切换设备等待流程，不能取消已经开始的结算请求。
                val ready = withTimeoutOrNull(remaining(AUTO_SETTLE_MS)) { waitForDeviceEnd() }
                when {
                    session.phase == SessionPhase.SETTLING -> awaitBill()
                    ready == true && session.phase != SessionPhase.PAID -> settle()
                    ready == true -> Unit
                    ready == null -> autoSettle()
                }
            }
            session
        } ?: session.timedOut(clock())
    }

    private suspend fun autoSettle() {
        event(DiagLevel.Info, "auto_settlement_due")
        val bill = reconcileBill(checkRecent = true).bill
        if (acceptPaidBill(bill)) return
        if (bill != null) {
            waitForExistingBill(bill)
            return
        }
        val shouldSettle = coroutineScope {
            val reconciliation = async { awaitPaidBill(firstDelayMs = BILL_RETRY_MS) }
            val device = async {
                if (canEndDevice()) endDevice()
                waitForDeviceEnd(allowManualEnd = false)
            }
            try {
                select {
                    reconciliation.onAwait {
                        device.cancelAndJoin()
                        acceptPaidBill(it)
                        false
                    }
                    device.onAwait { it }
                }
            } finally {
                reconciliation.cancel()
            }
        }
        if (shouldSettle) settle()
    }

    private suspend fun waitForDeviceEnd(allowManualEnd: Boolean = true): Boolean {
        while (true) {
            if (allowManualEnd && canEndDevice() && (manualEndRequested || endRequests.tryReceive().isSuccess)) {
                val bill = reconcileBill(checkRecent = true).bill
                if (acceptPaidBill(bill)) return false
                if (bill != null) {
                    beginSettlement(session.copy(payOrderNo = bill.orderNo, payOrderId = bill.id))
                    return false
                }
                endDevice()
            }
            val sync = try {
                untilManualEnd(allowManualEnd) { repository.waterSync(session.skuId) } ?: continue
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (exception: Exception) {
                update(session.copy(error = exception.userMessage(), updatedAt = clock()))
                event(DiagLevel.Warn, "water_sync_fail")
                untilManualEnd(allowManualEnd) { delay(4_500) }
                continue
            }
            if (acceptSync(sync)) return true
            if (session.phase == SessionPhase.SETTLING || session.phase == SessionPhase.FAULT) return false
            untilManualEnd(allowManualEnd) { delay(1_500) }
        }
    }

    private fun canEndDevice(): Boolean = session.supportAppUserFinish &&
        session.phase == SessionPhase.USING && session.endRequestedAt == 0L && session.endedAt == 0L

    private suspend fun <T : Any> untilManualEnd(enabled: Boolean, block: suspend () -> T): T? {
        if (!enabled || !canEndDevice()) return block()
        return coroutineScope {
            val work = async { block() }
            try {
                select {
                    endRequests.onReceive {
                        manualEndRequested = true
                        null
                    }
                    work.onAwait { it }
                }
            } finally {
                work.cancel()
            }
        }
    }

    private suspend fun endDevice() {
        val now = clock()
        update(session.copy(phase = SessionPhase.ENDING, endRequestedAt = now, updatedAt = now))
        try {
            repository.endWater(session.goodsId)
            event(DiagLevel.Info, "end_water")
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (exception: Exception) {
            val message = exception.userMessage()
            update(session.copy(error = message, updatedAt = clock()))
            event(DiagLevel.Warn, "end_water", message)
        }
    }

    private suspend fun acceptSync(sync: WaterSync): Boolean {
        val identify = sync.identify.trim()
        if (session.identify.isNotBlank() && identify.isNotBlank() && identify != session.identify.trim()) return false
        val now = clock()
        val previousAmount = session.amount.toDoubleOrNull() ?: 0.0
        val amount = sync.amount.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
        val waterConfirmedAt = session.waterConfirmedAt.takeIf { it > 0L }
            ?: now.takeIf { sync.workStatus == 2 || (amount ?: 0.0) > 0.0 } ?: 0L
        val ended = sync.status == 3 || sync.status == 5
        val fault = sync.status == 6
        val endedAt = session.endedAt.takeIf { it > 0L } ?: now.takeIf { ended || fault } ?: 0L
        val phase = when {
            fault -> SessionPhase.FAULT
            ended -> SessionPhase.ENDING
            else -> session.phase
        }
        val usableAmount = amount != null && (amount > 0.0 || previousAmount <= 0.0)
        val firstEnd = endedAt > 0L && session.endedAt == 0L
        val firstWater = waterConfirmedAt > 0L && session.waterConfirmedAt == 0L
        update(session.copy(
            phase = phase,
            error = if (fault) "设备异常" else session.error,
            amount = if (usableAmount) sync.amount else session.amount,
            identify = identify.ifBlank { session.identify },
            waterConfirmedAt = waterConfirmedAt,
            endedAt = endedAt,
            syncCount = session.syncCount + 1,
            updatedAt = now,
        ))
        event(DiagLevel.Debug, "water_sync", fields = mapOf(
            "status" to sync.status.toString(),
            "workStatus" to sync.workStatus.toString(),
            "attempt" to session.syncCount.toString(),
        ))
        if (firstWater) event(DiagLevel.Info, "water_confirmed")
        if (firstEnd) event(if (fault) DiagLevel.Error else DiagLevel.Info, if (fault) "device_fault" else "device_end")

        // 设备终态可能先于用量同步到达；先核对原订单，避免旧用量触发重复结算。
        if (firstEnd && !fault && !(usableAmount && (amount == 0.0 || identify.isNotBlank()))) {
            val bill = reconcileBill(checkRecent = true).bill
            if (acceptPaidBill(bill)) return true
            if (bill != null) beginSettlement(session.copy(payOrderNo = bill.orderNo, payOrderId = bill.id))
        }

        return ended && usableAmount && (amount == 0.0 || identify.isNotBlank())
    }

    private suspend fun settle() {
        val decision = SettlementDecider.decide(session)
        var lookup = reconcileBill(checkRecent = true)
        if (decision != SettlementDecider.Decision.AlreadyAttempted && lookup.bill == null && !lookup.verifiedNoSettlementBill) {
            update(session.copy(error = "账单暂无法核对，正在重试", updatedAt = clock()))
            do {
                delay(BILL_RETRY_MS)
                lookup = reconcileBill(checkRecent = true)
            } while (lookup.bill == null && !lookup.verifiedNoSettlementBill)
        }
        val bill = lookup.bill
        if (acceptPaidBill(bill)) return
        if (bill != null) {
            waitForExistingBill(bill)
            return
        }
        when (decision) {
            SettlementDecider.Decision.NoCharge -> {
                val now = clock()
                session = session.copy(
                    phase = SessionPhase.FINISHED_NO_CHARGE,
                    error = "",
                    settleStartedAt = now,
                    settleEndedAt = now,
                    updatedAt = now,
                )
                event(DiagLevel.Info, "settle_no_charge")
            }
            SettlementDecider.Decision.AlreadyAttempted -> awaitBill()
            is SettlementDecider.Decision.CreateOrder -> {
                beginSettlement(session.copy(settleAttempted = true, error = ""))
                event(DiagLevel.Info, "settle_create_order")
                val order = try {
                    repository.afterPayCreate(decision.identify)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    event(DiagLevel.Warn, "pay_fail")
                    null
                }
                if (order == null) {
                    awaitBill()
                    return
                }
                update(session.copy(
                    payOrderNo = order.orderNo,
                    payOrderId = order.orderId,
                    payType = order.payType,
                    updatedAt = clock(),
                ))
                event(DiagLevel.Info, "after_pay_create")
                if (session.payOrderNo.isNotBlank()) verifyPayment() else awaitBill()
            }
        }
    }

    private suspend fun beginSettlement(updated: WaterSession) {
        val now = clock()
        update(updated.copy(
            phase = SessionPhase.SETTLING,
            settleStartedAt = updated.settleStartedAt.takeIf { it > 0L } ?: now,
            updatedAt = now,
        ))
    }

    private suspend fun verifyPayment() = coroutineScope {
        val payment = async {
            while (true) {
                session = session.copy(payPollAttempts = session.payPollAttempts + 1)
                try {
                    if (repository.orderPayStatus(session.payOrderNo, session.payType)) break
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    event(DiagLevel.Warn, "pay_query_fail")
                }
                delay(1_000)
            }
        }
        val reconciliation = async { awaitPaidBill(firstDelayMs = BILL_RETRY_MS) }
        try {
            select<Unit> {
                payment.onAwait { markPaid() }
                reconciliation.onAwait {
                    payment.cancelAndJoin()
                    acceptPaidBill(it)
                }
            }
        } finally {
            payment.cancel()
            reconciliation.cancel()
        }
    }

    private suspend fun waitForExistingBill(bill: BillOrderDto) {
        beginSettlement(session.copy(payOrderNo = bill.orderNo, payOrderId = bill.id))
        awaitBill()
    }

    private suspend fun awaitBill() {
        acceptPaidBill(awaitPaidBill())
    }

    private suspend fun awaitPaidBill(firstDelayMs: Long = 0L): BillOrderDto {
        delay(firstDelayMs)
        var nextRecentLookup = elapsedRealtime() + RECENT_BILL_RETRY_MS
        while (true) {
            val checkRecent = elapsedRealtime() >= nextRecentLookup
            val bill = reconcileBill(checkRecent).bill
            if (bill?.isPaid() == true) return bill
            if (checkRecent) nextRecentLookup = elapsedRealtime() + RECENT_BILL_RETRY_MS
            delay(BILL_RETRY_MS)
        }
    }

    private data class BillLookup(val bill: BillOrderDto?, val verifiedNoSettlementBill: Boolean)

    private suspend fun reconcileBill(checkRecent: Boolean = false): BillLookup {
        val settlementKeys = listOf(session.identify, session.payOrderNo, session.payOrderId).map(String::trim)
            .filter { it.isNotBlank() }.toSet()
        val orderNumbers = listOf(session.payOrderNo, session.orderNo, session.identify).map(String::trim)
            .filter { it.isNotBlank() }.distinct()
        val keys = orderNumbers
        var settlementBill: BillOrderDto? = null
        var everyKeyChecked = true
        if (session.payOrderId.isNotBlank()) {
            val byId = try {
                withTimeoutOrNull(BILL_LOOKUP_TIMEOUT_MS) { Result.success(loadBillById(session.payOrderId)) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }
            if (byId == null) {
                everyKeyChecked = false
            } else {
                val detail = byId.getOrThrow()
                if (detail != null) {
                    if (!detail.matchesOrderId(session.payOrderId)) {
                        everyKeyChecked = false
                    } else {
                        if (detail.isPaid()) return BillLookup(detail, verifiedNoSettlementBill = false)
                        if (detail.matchesKeys(settlementKeys)) settlementBill = detail
                    }
                }
            }
        }
        for (key in keys) {
            val result = try {
                withTimeoutOrNull(BILL_LOOKUP_TIMEOUT_MS) { Result.success(loadBill(key)) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }
            if (result == null) {
                everyKeyChecked = false
                continue
            }
            val matching = result.getOrThrow() ?: continue
            if (!matching.matchesOrderNo(key)) {
                everyKeyChecked = false
                continue
            }
            if (matching.isPaid()) return BillLookup(matching, verifiedNoSettlementBill = false)
            if (settlementBill == null && matching.matchesKeys(settlementKeys)) settlementBill = matching
        }
        if (checkRecent) {
            val recent = try {
                withTimeoutOrNull(BILL_LOOKUP_TIMEOUT_MS) { loadRecentBills(session.startedAt - 60_000L) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }
            if (recent == null) {
                everyKeyChecked = false
            } else {
                val candidateKeys = keys.toSet() + session.payOrderId.trim().takeIf { it.isNotBlank() }
                val matching = recent.filter { bill ->
                    (bill.orderNo.isNotBlank() && bill.orderNo in candidateKeys) ||
                        (bill.id.isNotBlank() && bill.id in candidateKeys)
                }
                matching.firstOrNull { it.isPaid() }?.let { return BillLookup(it, verifiedNoSettlementBill = false) }
                if (settlementBill == null) settlementBill = matching.firstOrNull { it.matchesKeys(settlementKeys) }
            }
        }
        return BillLookup(settlementBill, verifiedNoSettlementBill = everyKeyChecked && settlementBill == null)
    }

    private fun BillOrderDto.isPaid(): Boolean = orderStatus == 2 || orderStatus == 3

    private fun acceptPaidBill(bill: BillOrderDto?): Boolean {
        if (bill == null || !bill.isPaid()) return false
        session = session.copy(
            payOrderNo = bill.orderNo.ifBlank { session.payOrderNo },
            payOrderId = bill.id.ifBlank { session.payOrderId },
        )
        markPaid()
        return true
    }

    private fun markPaid() {
        val now = clock()
        session = session.copy(
            phase = SessionPhase.PAID,
            error = "",
            settleStartedAt = session.settleStartedAt.takeIf { it > 0L } ?: now,
            settleEndedAt = now,
            updatedAt = now,
        )
        event(DiagLevel.Info, "pay_result", fields = mapOf("paid" to "true"))
    }

    private suspend fun update(updated: WaterSession) {
        session = updated
        onUpdate(updated)
    }

    private fun event(level: DiagLevel, name: String, message: String = "", fields: Map<String, String> = emptyMap()) {
        diagnostics.event(level, DiagFlow.Water, name, message = message, traceId = session.traceId, fields = fields)
    }
}
