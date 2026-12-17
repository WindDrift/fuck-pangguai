package io.github.winddrift.fuckpangguai.water

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import io.github.winddrift.fuckpangguai.account.AccountStore
import io.github.winddrift.fuckpangguai.confirm.UnlockSession
import io.github.winddrift.fuckpangguai.diagnostics.DiagSink
import io.github.winddrift.fuckpangguai.diagnostics.NoopDiagSink
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagFlow
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagLevel
import io.github.winddrift.fuckpangguai.history.HistoryRepository
import io.github.winddrift.fuckpangguai.service.WaterSyncService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class WaterSessionManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val store: WaterSessionStore,
    private val historyRepository: HistoryRepository,
    private val accountStore: AccountStore,
    private val diagnostics: DiagSink = NoopDiagSink,
) {
    val session = store.session
    private val _timeoutNotice = MutableStateFlow<WaterSession?>(null)
    internal val timeoutNotice = _timeoutNotice.asStateFlow()
    private val timeoutLock = Mutex()

    private val recovery = scope.launch {
        val persisted = store.load() ?: return@launch
        if (!expireIfDue(persisted) && persisted.phase in SessionPhase.ACTIVE) recover(persisted)
    }

    fun onAppForeground() {
        scope.launch {
            recovery.join()
            val current = store.session.value ?: return@launch
            expireIfDue(current)
        }
    }

    private suspend fun expireIfDue(session: WaterSession): Boolean {
        if (session.releaseAfterTimeout) {
            releaseTimedOut(session)
        } else {
            val now = System.currentTimeMillis()
            if (session.phase !in SessionPhase.ACTIVE) return false
            val expired = sessionDeadlineReached(
                session = session,
                nowWall = now,
                nowElapsed = SystemClock.elapsedRealtime(),
                currentBootCount = currentBootCount(),
            )
            if (expired == null) {
                releaseTimedOut(session.timedOut(now).copy(
                    error = "无法确认接水会话时钟基准，请到原 App 核对账单",
                ), stopRunningService = true)
                return true
            }
            if (!expired) return false
            releaseTimedOut(session.timedOut(now), stopRunningService = true)
        }
        return true
    }

    private fun recover(persisted: WaterSession) {
        diagnostics.event(
            DiagLevel.Debug,
            DiagFlow.Water,
            "session_recover",
            traceId = persisted.traceId,
            fields = mapOf("phase" to persisted.phase),
        )
        WaterSyncService.start(context, persisted)
    }

    internal suspend fun releaseTimedOut(session: WaterSession, stopRunningService: Boolean = false) {
        timeoutLock.withLock {
            val current = store.session.value ?: return@withLock
            if (current.orderNo != session.orderNo || current.startedAt != session.startedAt ||
                (current.phase !in SessionPhase.ACTIVE && !current.releaseAfterTimeout)
            ) return@withLock

            val expired = when {
                current.releaseAfterTimeout -> current
                stopRunningService -> current.timedOut(session.updatedAt)
                else -> session
            }
            if (!current.releaseAfterTimeout) {
                if (stopRunningService) WaterSyncService.stop(context)
                store.save(expired)
            }
            _timeoutNotice.value = expired
            diagnostics.event(DiagLevel.Warn, DiagFlow.Water, "session_deadline_reached", traceId = expired.traceId)
            try {
                historyRepository.save(expired)
                store.clear(expired)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                diagnostics.event(DiagLevel.Error, DiagFlow.Water, "deadline_history_save_failed", traceId = expired.traceId)
            }
        }
    }

    internal fun onServiceTimeout(session: WaterSession) {
        scope.launch {
            releaseTimedOut(session.timedOut(System.currentTimeMillis()).copy(
                error = "前台接水服务已超时，请到原 App 核对设备和账单",
            ))
        }
    }

    private fun currentBootCount(): Int = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    }.getOrDefault(-1)

    internal fun acknowledgeTimeout(session: WaterSession) {
        _timeoutNotice.compareAndSet(session, null)
    }

    fun start(unlocked: UnlockSession) {
        scope.launch {
            recovery.join()
            val session = timeoutLock.withLock {
                val current = store.session.value
                if (current != null && current.phase in SessionPhase.ACTIVE) return@withLock null
                val created = unlocked.toWaterSession(accountStore.activeLocalId().orEmpty()).copy(
                    startedElapsedRealtime = SystemClock.elapsedRealtime(),
                    bootCount = currentBootCount(),
                )
                store.save(created)
                created
            } ?: return@launch
            diagnostics.event(
                DiagLevel.Info,
                DiagFlow.Water,
                "session_create",
                traceId = session.traceId,
                fields = mapOf(
                    "goodsId" to session.goodsId,
                    "skuId" to session.skuId,
                    "deviceName" to session.deviceName,
                    "supportAppUserFinish" to session.supportAppUserFinish.toString(),
                ),
            )
            WaterSyncService.start(context, session)
        }
    }

    /** 对账接管的会话与正常解锁创建的会话字段必须一致，因此共用同一份构造逻辑。 */
    private fun UnlockSession.toWaterSession(accountId: String): WaterSession = WaterSession(
        goodsId = device.scan.id,
        skuId = sku.skuId,
        deviceName = device.detail.name.ifBlank { "饮水机" },
        imei = device.detail.imei,
        orderNo = unlock.orderNo,
        msgId = unlock.msgId,
        supportAppUserFinish = device.detail.supportAppUserFinish,
        startedAt = System.currentTimeMillis(),
        accountId = accountId,
        traceId = traceId,
    )

    fun end() {
        val current = store.session.value ?: return
        if (current.phase != SessionPhase.USING || !current.supportAppUserFinish) return
        diagnostics.event(
            DiagLevel.Info,
            DiagFlow.Water,
            "end_request",
            traceId = current.traceId,
            fields = mapOf("goodsId" to current.goodsId),
        )
        WaterSyncService.end(context, current)
    }

    fun clear() {
        val current = store.session.value ?: return
        if (current.phase !in SessionPhase.TERMINAL) return
        diagnostics.event(
            DiagLevel.Debug,
            DiagFlow.Water,
            "session_clear",
            traceId = current.traceId,
            fields = mapOf("phase" to current.phase),
        )
        WaterSyncService.stop(context)
        scope.launch { store.clear(current) }
    }
}
