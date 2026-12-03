package io.github.winddrift.fuckpangguai.confirm

import io.github.winddrift.fuckpangguai.device.ResolvedDevice
import io.github.winddrift.fuckpangguai.diagnostics.DiagSink
import io.github.winddrift.fuckpangguai.diagnostics.NoopDiagSink
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagFlow
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagLevel
import io.github.winddrift.fuckpangguai.net.userMessage
import io.github.winddrift.fuckpangguai.nfc.NfcPayload
import io.github.winddrift.fuckpangguai.nfc.NfcTagSource
import io.github.winddrift.fuckpangguai.scan.ScanDeviceSource
import io.github.winddrift.fuckpangguai.storage.ConfirmedDevice
import io.github.winddrift.fuckpangguai.storage.DeviceConfigSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

sealed interface HeadlessUnlockResult {
    data class Unlocked(val session: UnlockSession) : HeadlessUnlockResult
    data class DryRun(val info: DryRunInfo) : HeadlessUnlockResult

    /** 需要回到 App 内完成（绑定、确认、定位权限、待核对等）。 */
    data class Fallback(val reason: String) : HeadlessUnlockResult

    /** 解锁已尝试但失败，岛上展示失败终态。 */
    data class Failed(val message: String) : HeadlessUnlockResult
}

sealed interface GateDecision {
    data object Unlock : GateDecision
    data object WaitLocation : GateDecision
    data class Fallback(val reason: String) : GateDecision
}

object NfcUnlockGate {

    fun directKey(payload: NfcPayload): Pair<String, String>? = when {
        !payload.sn.isNullOrBlank() -> "SN" to payload.sn
        !payload.nqt.isNullOrBlank() -> "NQT" to payload.nqt
        !payload.imei.isNullOrBlank() -> "IMEI" to payload.imei
        else -> null
    }

    fun evaluate(ready: ConfirmReady, confirmed: ConfirmedDevice?): GateDecision = when {
        confirmed == null -> GateDecision.Fallback("设备未确认")
        ready.dryRun -> GateDecision.Unlock
        ready.locationPhase == LocationPhase.Failed -> GateDecision.Fallback("定位失败")
        ready.locationPhase != LocationPhase.Ready || ready.location == null -> GateDecision.WaitLocation
        else -> GateDecision.Unlock
    }
}

/**
 * 不打开 App 的解锁执行器：解析设备 → 复用 ConfirmController 状态机 → 接管接水会话。
 *
 * 只服务已确认设备；套餐与通道由 ConfirmController 按 confirmed_devices 记录自动选择。
 */
class HeadlessUnlockController(
    private val deviceRepository: ScanDeviceSource,
    private val tagStore: NfcTagSource,
    private val configStore: DeviceConfigSource,
    private val confirmFactory: () -> ConfirmController,
    private val startSession: (UnlockSession) -> Unit,
    private val diagnostics: DiagSink = NoopDiagSink,
) {

    data class Prepared(
        val device: ResolvedDevice,
        val confirmed: ConfirmedDevice?,
    )

    /** 解析设备并查确认记录；标签未绑定或无设备信息时返回 null。 */
    suspend fun prepare(payload: NfcPayload): Prepared? {
        val device = resolveDevice(payload) ?: return null
        return Prepared(device, configStore.find(device.scan.id))
    }

    suspend fun run(payload: NfcPayload): HeadlessUnlockResult {
        val prepared = try {
            prepare(payload)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            return HeadlessUnlockResult.Failed(throwable.userMessage())
        }
        if (prepared == null) {
            return HeadlessUnlockResult.Fallback("标签需要先绑定设备")
        }
        return runPrepared(prepared)
    }

    suspend fun runPrepared(prepared: Prepared): HeadlessUnlockResult {
        val device = prepared.device
        val confirmed = prepared.confirmed
        if (confirmed == null) {
            diagnostics.event(DiagLevel.Info, DiagFlow.Confirm, "headless_unconfirmed")
            return HeadlessUnlockResult.Fallback("设备未确认")
        }

        val controller = confirmFactory()
        controller.start(device)
        var unlockCalled = false
        val terminal = withTimeoutOrNull(OVERALL_TIMEOUT_MS) {
            controller.state.first { state ->
                when (state) {
                    is ConfirmState.Ready -> {
                        val decision = NfcUnlockGate.evaluate(state.value, confirmed)
                        if (decision is GateDecision.Unlock && !unlockCalled) {
                            unlockCalled = true
                            controller.unlock()
                        }
                        decision is GateDecision.Fallback
                    }

                    is ConfirmState.Unlocked,
                    is ConfirmState.DryRun,
                    is ConfirmState.Error,
                    is ConfirmState.Blocked,
                    is ConfirmState.PendingReconcile,
                    ConfirmState.NeedsLocationPermission,
                    -> true

                    ConfirmState.Loading, ConfirmState.Unlocking -> false
                }
            }
        }

        return when (terminal) {
            null -> {
                controller.abandon("无头解锁超时")
                HeadlessUnlockResult.Fallback("解锁超时")
            }

            is ConfirmState.Unlocked -> {
                startSession(terminal.session)
                diagnostics.event(
                    DiagLevel.Info,
                    DiagFlow.Confirm,
                    "headless_unlock_ok",
                    traceId = terminal.session.traceId,
                )
                HeadlessUnlockResult.Unlocked(terminal.session)
            }

            is ConfirmState.DryRun -> HeadlessUnlockResult.DryRun(terminal.info)

            is ConfirmState.Ready -> {
                controller.abandon("无头解锁回退")
                val decision = NfcUnlockGate.evaluate(terminal.value, confirmed)
                HeadlessUnlockResult.Fallback((decision as? GateDecision.Fallback)?.reason ?: "无法直接解锁")
            }

            ConfirmState.NeedsLocationPermission -> {
                controller.abandon("无头解锁缺定位权限")
                HeadlessUnlockResult.Fallback("需要定位权限")
            }

            is ConfirmState.PendingReconcile -> {
                controller.abandon("无头解锁待核对")
                HeadlessUnlockResult.Fallback(terminal.message)
            }

            is ConfirmState.Blocked -> {
                controller.abandon("无头解锁被阻止")
                HeadlessUnlockResult.Failed(terminal.message)
            }

            is ConfirmState.Error -> {
                controller.abandon("无头解锁失败")
                HeadlessUnlockResult.Failed(terminal.message)
            }

            ConfirmState.Loading, ConfirmState.Unlocking -> HeadlessUnlockResult.Fallback("解锁超时")
        }
    }

    private suspend fun resolveDevice(payload: NfcPayload): ResolvedDevice? {
        NfcUnlockGate.directKey(payload)?.let { (key, value) ->
            return deviceRepository.resolve(key, value)
        }
        val tagId = payload.tagId?.takeIf { it.isNotBlank() } ?: return null
        val binding = tagStore.find(tagId) ?: return null
        return deviceRepository.resolve("SN", binding.sn)
    }

    private companion object {
        const val OVERALL_TIMEOUT_MS = 45_000L
    }
}